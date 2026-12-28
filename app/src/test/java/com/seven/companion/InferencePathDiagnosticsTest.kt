package com.seven.companion

import com.seven.companion.bio.SevenBrain
import com.seven.companion.data.EligibilityDecision
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.Provenance
import com.seven.companion.data.SecurityContextPolicy
import com.seven.companion.security.InferencePathDiagnostics
import com.seven.companion.security.InferenceTraceRecord
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InferencePathDiagnosticsTest {

    @Before
    fun setUp() {
        InferencePathDiagnostics.clear()
        InferencePathDiagnostics.enabled = false
    }

    @Test
    fun diagnosticsAreOptInAndDefaultOff() {
        assertFalse(InferencePathDiagnostics.enabled)
        InferencePathDiagnostics.record(sampleTrace(source = "native_ui", start = 10L, end = 20L, prompt = 25L))
        assertTrue(InferencePathDiagnostics.snapshot().isEmpty())

        InferencePathDiagnostics.enabled = true
        InferencePathDiagnostics.record(sampleTrace(source = "discord", start = 10L, end = 20L, prompt = 25L))
        assertEquals(1, InferencePathDiagnostics.snapshot().size)
        assertTrue(InferencePathDiagnostics.snapshot().first().stimulusPrecededPrompt)
    }

    @Test
    fun estimateTokensRoundsUpSafely() {
        assertEquals(0, InferencePathDiagnostics.estimateTokens(0))
        assertEquals(0, InferencePathDiagnostics.estimateTokens(-10))
        assertEquals(1, InferencePathDiagnostics.estimateTokens(1))
        assertEquals(25, InferencePathDiagnostics.estimateTokens(100))
    }

    @Test
    fun stimulusPrecedesPromptOrderingRecordedUnderConcurrency() = runBlocking {
        val brain = SevenBrain(scope = this)
        InferencePathDiagnostics.enabled = true
        try {
            val results = coroutineScope {
                listOf("chat", "discord", "chat", "discord").mapIndexed { idx, src ->
                    async {
                        val start = System.currentTimeMillis()
                        val resp = brain.perceiveChatMessage(
                            text = "hello from $src #$idx",
                            hasMedia = false,
                            source = src
                        )
                        val end = System.currentTimeMillis()
                        val promptAt = System.currentTimeMillis()
                        InferencePathDiagnostics.record(
                            sampleTrace(
                                source = if (src == "discord") "discord" else "native_ui",
                                start = start,
                                end = end,
                                prompt = promptAt
                            )
                        )
                        resp
                    }
                }.awaitAll()
            }
            assertEquals(4, results.size)
            val traces = InferencePathDiagnostics.snapshot()
            assertEquals(4, traces.size)
            assertTrue(traces.all { it.stimulusPrecededPrompt })
            assertEquals(2, traces.count { it.source == "native_ui" })
            assertEquals(2, traces.count { it.source == "discord" })
        } finally {
            InferencePathDiagnostics.enabled = false
            InferencePathDiagnostics.clear()
        }
    }

    @Test
    fun scheduledTaskEligibilityFiltersQuarantinedAndUnverifiedRows() {
        val memories = listOf(
            MemoryEntity("m1", "Verified", "ok", "core", true, 1L, 1L, Provenance.VERIFIED.name, false),
            MemoryEntity("m2", "Quarantined", "bad", "core", true, 1L, 1L, Provenance.VERIFIED.name, true),
            MemoryEntity("m3", "Unverified", "meh", "note", false, 1L, 1L, Provenance.PRESENTED_UNVERIFIED.name, false)
        )
        val eligibleMemories = memories.filter {
            SecurityContextPolicy.evaluateEligibility(it.id, it.provenance, it.isQuarantined) !is EligibilityDecision.Exclude
        }
        assertEquals(listOf("m1"), eligibleMemories.map { it.id })

        val journals = listOf(
            JournalEntity("2026-12-27", "Verified", "ok", 1L, Provenance.VERIFIED.name, false),
            JournalEntity("2026-12-28", "Quarantined", "bad", 1L, Provenance.VERIFIED.name, true)
        )
        val eligibleJournals = journals.filter {
            SecurityContextPolicy.evaluateEligibility(it.date, it.provenance, it.isQuarantined) !is EligibilityDecision.Exclude
        }
        assertEquals(listOf("2026-12-27"), eligibleJournals.map { it.date })
    }

    @Test
    fun unavailableDiagnosticValuesReportUnknownNotZeroOrFalse() {
        val unavailable = InferenceTraceRecord(
            source = "native_ui",
            audience = "OWNER_PRIVATE",
            stimulusStartMs = 100L,
            stimulusEndMs = 110L,
            promptBuildMs = 120L
        )
        val summary = unavailable.formatSummaryLine()
        assertTrue(summary.contains("model=UNKNOWN"))
        assertTrue(summary.contains("fb=UNKNOWN"))
        assertTrue(summary.contains("mem=UNKNOWN"))

        val json = unavailable.toSanitizedJsonLine()
        assertTrue(json.contains("\"resolvedModel\":\"UNKNOWN\""))
        assertTrue(json.contains("\"fallbackUsed\":\"UNKNOWN\""))
        assertTrue(json.contains("\"memoryStats\":\"UNKNOWN\""))
    }

    @Test
    fun exportSanitizedJsonlContainsRealCountsWhenAvailable() {
        InferencePathDiagnostics.enabled = true
        InferencePathDiagnostics.record(
            sampleTrace(source = "discord", start = 10L, end = 20L, prompt = 25L).copy(
                memoryStatsAvailable = true,
                fallbackUsed = true
            )
        )
        val exported = InferencePathDiagnostics.exportSanitizedJsonl()
        assertTrue(exported.contains("\"fallbackUsed\":true"))
        assertTrue(exported.contains("\"eligible\":5"))
        assertTrue(exported.contains("\"excluded\":2"))
        assertTrue(exported.contains("\"selected\":4"))
        assertTrue(exported.contains("\"truncated\":1"))
        assertTrue(exported.contains("\"identityCore\":2"))
        InferencePathDiagnostics.enabled = false
        InferencePathDiagnostics.clear()
    }

    private fun sampleTrace(source: String, start: Long, end: Long, prompt: Long) = InferenceTraceRecord(
        source = source,
        audience = if (source == "discord") "DISCORD_JASON" else "OWNER_PRIVATE",
        stimulusStartMs = start,
        stimulusEndMs = end,
        promptBuildMs = prompt,
        resolvedModel = "test-model",
        fallbackUsed = false,
        memoryStatsAvailable = true,
        memoryEligibleCount = 5,
        memoryExcludedCount = 2,
        memorySelectedCount = 4,
        memoryTruncatedCount = 1,
        identityCoreCount = 2,
        sectionOrder = listOf("bio", "memories"),
        sectionSizes = mapOf("bio" to 120, "memories" to 400),
        estimatedPromptTokens = 130,
        strippedThinkingTags = source == "discord",
        strippedAvatarDirective = false
    )
}
