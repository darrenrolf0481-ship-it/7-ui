package com.seven.companion.data

import com.seven.companion.agent.AgentError
import com.seven.companion.agent.AgentWorkspace
import com.seven.companion.agent.SevenGatewayBackend
import com.seven.companion.agent.TokenScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MemoryAuditTest {

    @Test
    fun computeCoversEveryLabelUnknownCrossedFlagsAndAllowlist() {
        val secretUnknownLabel = "TOP_SECRET_LABEL_XYZ"
        val allowlistedId = "mem-legacy-allow-1"
        val quarantinedAllowlistedId = "mem-legacy-allow-quar"

        val fixtures = listOf(
            MemoryAuditProjection("mem-1", Provenance.VERIFIED.name, isQuarantined = false, pinned = false),
            MemoryAuditProjection("mem-2", Provenance.VERIFIED.name, isQuarantined = true, pinned = true),
            MemoryAuditProjection("mem-3", Provenance.PRESENTED_UNVERIFIED.name, isQuarantined = false, pinned = true),
            MemoryAuditProjection("mem-4", Provenance.TRANSCRIPT.name, isQuarantined = false, pinned = false),
            MemoryAuditProjection("mem-5", Provenance.LORE.name, isQuarantined = false, pinned = false),
            MemoryAuditProjection(allowlistedId, Provenance.LEGACY_UNREVIEWED.name, isQuarantined = false, pinned = true),
            MemoryAuditProjection(quarantinedAllowlistedId, Provenance.LEGACY_UNREVIEWED.name, isQuarantined = true, pinned = false),
            MemoryAuditProjection("mem-6", Provenance.LEGACY_UNREVIEWED.name, isQuarantined = false, pinned = false),
            MemoryAuditProjection("mem-7", secretUnknownLabel, isQuarantined = false, pinned = true),
            MemoryAuditProjection("mem-8", null, isQuarantined = false, pinned = false)
        )
        val snapshotBefore = fixtures.toList()
        val allowlist = setOf(allowlistedId, quarantinedAllowlistedId)

        val report = MemoryAuditRunner.compute(
            rows = fixtures,
            legacyCoreAllowlist = allowlist,
            nowEpochMs = 1_767_225_600_000L
        )

        assertEquals(snapshotBefore, fixtures)
        assertEquals(10, report.totalRows)
        assertEquals(2, report.quarantinedTotal)
        assertEquals(4, report.pinnedTotal)

        assertEquals(2, report.eligibleByCurrentPolicy)
        assertEquals(1, report.eligibleByLegacyAllowlist)
        assertEquals(3, report.eligibleTotal)
        assertEquals(7, report.excludedTotal)
        assertEquals(3, report.pinnedButExcluded)
        assertEquals(2, report.legacyAllowlistSize)

        assertEquals(6, report.categories.size)
        val byCat = report.categories.associateBy { it.category }
        assertEquals(2, byCat[MemoryAuditCategory.VERIFIED]?.total)
        assertEquals(1, byCat[MemoryAuditCategory.VERIFIED]?.quarantined)
        assertEquals(1, byCat[MemoryAuditCategory.VERIFIED]?.pinned)
        assertEquals(1, byCat[MemoryAuditCategory.PRESENTED_UNVERIFIED]?.total)
        assertEquals(1, byCat[MemoryAuditCategory.TRANSCRIPT]?.total)
        assertEquals(1, byCat[MemoryAuditCategory.LORE]?.total)
        assertEquals(3, byCat[MemoryAuditCategory.LEGACY_UNREVIEWED]?.total)
        assertEquals(2, byCat[MemoryAuditCategory.UNKNOWN]?.total)

        val wire = report.toAggregateJsonMap().toString()
        assertFalse(wire.contains(secretUnknownLabel))
        assertFalse(wire.contains(allowlistedId))
        assertFalse(wire.contains(quarantinedAllowlistedId))
        assertFalse(wire.contains("mem-1"))
        assertTrue(wire.contains("2026-01-01 00:00 UTC"))
        assertTrue(report.outOfScopeStores.contains("dream_logs"))
        assertTrue(report.outOfScopeStores.contains("journals"))
        assertTrue(report.outOfScopeStores.contains("supermemory"))
    }

    @Test
    fun computeHandlesEmptyStorageWithAllCategoriesZero() {
        val report = MemoryAuditRunner.compute(emptyList(), legacyCoreAllowlist = emptySet(), nowEpochMs = 0L)
        assertEquals(0, report.totalRows)
        assertEquals(0, report.quarantinedTotal)
        assertEquals(0, report.pinnedTotal)
        assertEquals(0, report.eligibleByCurrentPolicy)
        assertEquals(0, report.eligibleByLegacyAllowlist)
        assertEquals(0, report.excludedTotal)
        assertEquals(0, report.pinnedButExcluded)
        assertEquals(6, report.categories.size)
        assertTrue(report.categories.all { it.total == 0 && it.quarantined == 0 && it.pinned == 0 })
    }

    @Test
    fun runMapsFailuresToSafeUnavailableWithoutSubstitutingZero() = runTest {
        val leakedSql = "SELECT * FROM memories WHERE body='private'"
        val state = MemoryAuditRunner.run(
            readRows = { throw IllegalStateException(leakedSql) },
            clock = { 1_767_225_600_000L }
        )
        assertTrue(state is MemoryAuditState.Unavailable)
        val unavailable = state as MemoryAuditState.Unavailable
        assertEquals("database_unavailable", unavailable.safeReason)
        assertFalse(unavailable.safeReason.contains(leakedSql))

        val secState = MemoryAuditRunner.run(readRows = { throw SecurityException("denied-path") })
        assertEquals("access_denied", (secState as MemoryAuditState.Unavailable).safeReason)

        val genState = MemoryAuditRunner.run(readRows = { throw RuntimeException("boom") })
        assertEquals("database_read_failed", (genState as MemoryAuditState.Unavailable).safeReason)
    }

    @Test
    fun gatewayMemoryAuditReturnsCountsOnlyAndBlocksOnFailure() = runTest {
        val okBackend = object : SevenGatewayBackend {
            override fun isSending() = false
            override suspend fun messages(limit: Int): List<ChatMessageEntity> = emptyList()
            override fun memories(): List<MemoryEntity> = emptyList()
            override fun journals(): List<JournalEntity> = emptyList()
            override suspend fun memoryAudit(): MemoryAuditState = MemoryAuditState.Ready(
                MemoryAuditRunner.compute(
                    rows = listOf(MemoryAuditProjection("secret-id", "MYSTERY_RAW", isQuarantined = false, pinned = true)),
                    nowEpochMs = 1_767_225_600_000L
                )
            )
            override fun cancelActiveChat() {}
            override suspend fun sendChat(prompt: String): Result<String> = Result.success("ok")
        }
        val workspace = AgentWorkspace(okBackend)
        val result = workspace.dispatch(mapOf("name" to "memory_audit"), TokenScope.READ_CHAT)
        val serialized = result.toString()
        assertEquals(1, result["totalRows"])
        assertEquals(false, result["eligibleEqualsRecalled"])
        assertFalse(serialized.contains("secret-id"))
        assertFalse(serialized.contains("MYSTERY_RAW"))

        val failBackend = object : SevenGatewayBackend {
            override fun isSending() = false
            override suspend fun messages(limit: Int): List<ChatMessageEntity> = emptyList()
            override fun memories(): List<MemoryEntity> = emptyList()
            override fun journals(): List<JournalEntity> = emptyList()
            override suspend fun memoryAudit(): MemoryAuditState =
                MemoryAuditState.Unavailable("database_read_failed", 1_767_225_600_000L)
            override fun cancelActiveChat() {}
            override suspend fun sendChat(prompt: String): Result<String> = Result.success("ok")
        }
        val failWorkspace = AgentWorkspace(failBackend)
        try {
            failWorkspace.dispatch(mapOf("name" to "memory_audit"), TokenScope.READ_CHAT)
            fail("Expected AgentError when audit is unavailable")
        } catch (err: AgentError) {
            assertEquals("audit_unavailable", err.code)
            assertEquals(503, err.httpStatus)
            assertTrue(err.message.contains("Audit unavailable"))
        }
    }
}
