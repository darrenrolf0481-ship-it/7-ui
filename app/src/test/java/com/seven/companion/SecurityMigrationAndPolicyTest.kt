package com.seven.companion

import com.seven.companion.alarm.SevenResonanceBufferStore
import com.seven.companion.data.AuditArchiveWriter
import com.seven.companion.data.EligibilityDecision
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.Provenance
import com.seven.companion.data.SecurityContextPolicy
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SecurityMigrationAndPolicyTest {

    @Test
    fun newMemoryEntityDefaultsToPresentedUnverifiedAndNotQuarantined() {
        val m = MemoryEntity(
            id = "m-new",
            title = "New note",
            body = "hello",
            tags = "test",
            pinned = false,
            createdAt = 1L,
            updatedAt = 2L
        )
        assertEquals(Provenance.PRESENTED_UNVERIFIED.name, m.provenance)
        assertFalse(m.isQuarantined)
    }

    @Test
    fun quarantineAndProvenanceGatesWorkAsSpecified() {
        assertEquals(
            EligibilityDecision.Exclude("QUARANTINED"),
            SecurityContextPolicy.evaluateEligibility("m-1", Provenance.VERIFIED.name, isQuarantined = true)
        )
        assertEquals(
            EligibilityDecision.Exclude("PROVENANCE_BLOCKED"),
            SecurityContextPolicy.evaluateEligibility("m-2", Provenance.PRESENTED_UNVERIFIED.name, isQuarantined = false)
        )
        assertEquals(
            EligibilityDecision.Exclude("PROVENANCE_BLOCKED"),
            SecurityContextPolicy.evaluateEligibility("m-3", Provenance.LORE.name, isQuarantined = false)
        )
        assertEquals(
            EligibilityDecision.Exclude("PROVENANCE_BLOCKED"),
            SecurityContextPolicy.evaluateEligibility("m-4", Provenance.LEGACY_UNREVIEWED.name, isQuarantined = false)
        )
        assertEquals(
            EligibilityDecision.IncludeAsLabeledTranscript,
            SecurityContextPolicy.evaluateEligibility("m-5", Provenance.TRANSCRIPT.name, isQuarantined = false)
        )
        assertTrue(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST.isEmpty())
    }

    @Test
    fun dynamicLegacyCoreAllowlistAppliesAndResetsSafely() {
        try {
            val parsed = SecurityContextPolicy.parseAllowlistCsv(" mem-legacy-1, mem-legacy-2\nmem-legacy-1 ; ")
            assertEquals(setOf("mem-legacy-1", "mem-legacy-2"), parsed)

            SecurityContextPolicy.setLegacyCoreAllowlist(parsed)
            assertEquals(
                EligibilityDecision.IncludeAsFact(allowlistOverride = true),
                SecurityContextPolicy.evaluateEligibility("mem-legacy-1", Provenance.LEGACY_UNREVIEWED.name, isQuarantined = false)
            )
            // Quarantined rows remain excluded even if allowlisted
            assertEquals(
                EligibilityDecision.Exclude("QUARANTINED"),
                SecurityContextPolicy.evaluateEligibility("mem-legacy-1", Provenance.LEGACY_UNREVIEWED.name, isQuarantined = true)
            )
            // Presented/lore rows are never bypassed by the legacy allowlist
            assertEquals(
                EligibilityDecision.Exclude("PROVENANCE_BLOCKED"),
                SecurityContextPolicy.evaluateEligibility("mem-legacy-1", Provenance.PRESENTED_UNVERIFIED.name, isQuarantined = false)
            )
        } finally {
            SecurityContextPolicy.setLegacyCoreAllowlist(emptySet())
        }
        assertTrue(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST.isEmpty())
    }

    @Test
    fun truncationMarkerIncludesIdOriginalAndShownCounts() {
        val body = "x".repeat(520)
        val result = SecurityContextPolicy.formatWithTruncationMarker(
            id = "mem-7",
            body = body,
            maxChars = SecurityContextPolicy.MAX_MEMORY_PROMPT_CHARS,
            allowFullBody = false
        )
        assertTrue(result.truncated)
        assertEquals(520, result.originalChars)
        assertEquals(400, result.shownChars)
        assertTrue(result.text.contains("[TRUNCATED id=mem-7 original=520 chars shown=400 chars"))
    }

    @Test
    fun diagnosticLogBlocksEvictionWhenArchiveFails() {
        val tempDir = Files.createTempDirectory("seven-diag-test").toFile()
        try {
            val failingWriter = object : AuditArchiveWriter {
                override fun writeCompressedJsonl(dir: File, fileName: String, lines: List<String>): Boolean = false
            }
            val log = DiagnosticLog(maxEntries = 2, archiveDir = tempDir, archiveWriter = failingWriter)
            log.record(DiagnosticAction.APP_INIT, true, 1L)
            log.record(DiagnosticAction.LLM_REQUEST, true, 2L)
            log.record(DiagnosticAction.LLM_RESPONSE, true, 3L)

            assertEquals(3, log.entries.value.size)
            assertEquals(1L, log.archiveFailures)
            assertEquals(0L, log.evictedCount)
            assertTrue(log.archiveWarningFlag)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun resonanceBufferBlocksEvictionWhenArchiveFails() {
        val tempDir = Files.createTempDirectory("seven-buf-test").toFile()
        try {
            val bufFile = File(tempDir, "resonance.jsonl")
            val failingWriter = object : AuditArchiveWriter {
                override fun writeCompressedJsonl(dir: File, fileName: String, lines: List<String>): Boolean = false
            }
            val store = SevenResonanceBufferStore(bufFile, archiveDir = File(tempDir, "audit"), archiveWriter = failingWriter)
            repeat(SevenResonanceBufferStore.MAX_ITEMS + 2) { idx ->
                store.add("note-$idx", nowMs = 1000L + idx)
            }
            assertEquals(SevenResonanceBufferStore.MAX_ITEMS + 2, store.list().size)
            assertTrue(store.archiveFailures >= 1L)
            assertEquals(0L, store.evictedCount)
            assertTrue(store.archiveWarningFlag)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
