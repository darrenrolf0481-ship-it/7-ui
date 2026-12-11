package com.seven.companion

import com.seven.companion.network.LlmCompletionResponse
import com.seven.companion.network.LlmGateway
import com.seven.companion.network.LlmToolCall
import com.seven.companion.network.LlmToolDefinition
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.network.ToolCallingOrchestrator
import com.seven.companion.network.ToolExecutionBackend
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticLog
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubBackend : ToolExecutionBackend {
    var memorySearchCalls = 0
    var journalReadCalls = 0
    override suspend fun getPinnedAndRecentMemories(): String = "SECRET_MEM_LINE"
    override suspend fun getRecentJournals(): String = "SECRET_JRN_LINE"
    override suspend fun memorySearch(query: String): String { memorySearchCalls++; return "mem_hit" }
    override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String = "saved"
    override suspend fun journalRead(date: String?): String { journalReadCalls++; return "jrn_hit" }
    override suspend fun journalWrite(date: String?, title: String, body: String): String = "written"
    override suspend fun readDeviceStatus(): String = "battery=85%"
    override suspend fun readCoarseLocation(): String = "37.77,-122.42"
    override suspend fun speakTts(text: String): String = "ok"
    override suspend fun perplexitySearch(query: String): String = "web_hit"
    override suspend fun githubListFiles(repo: String?, path: String?): String = "README.md"
    override suspend fun githubGetFile(repo: String?, path: String): String = "content"
    override suspend fun mcpListTools(): String = "[]"
    override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): String = "{}"
}

class ToolCallingOrchestratorTest {

    @Test
    fun enforcesStrictMemoryAndJournalOffGatesAndNeverOffersCamera() = runTest {
        val backend = StubBackend()
        val log = DiagnosticLog()
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> = Result.success(LlmCompletionResponse("ok"))
        }

        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)

        // All switches OFF except camera ON — camera must STILL never appear as a model tool
        val lockedSettings = AppSettingsSnapshot(
            includeMemoryContext = false,
            includeJournalContext = false,
            sensorCameraSnapshotEnabled = true
        )
        val systemPrompt = orchestrator.buildSystemPrompt(lockedSettings)
        assertFalse(systemPrompt.contains("SECRET_MEM_LINE"))
        assertFalse(systemPrompt.contains("SECRET_JRN_LINE"))

        val offeredTools = orchestrator.buildEnabledTools(lockedSettings)
        assertTrue(offeredTools.isEmpty())

        // Direct model calls to disabled memory, journal, or camera tools are rejected
        val memBlocked = orchestrator.executeToolCall(
            LlmToolCall("1", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, "{\"query\":\"x\"}"),
            lockedSettings
        )
        assertTrue(memBlocked.startsWith("ERROR:"))
        assertEquals(0, backend.memorySearchCalls)

        val jrnBlocked = orchestrator.executeToolCall(
            LlmToolCall("2", ToolCallingOrchestrator.TOOL_JOURNAL_READ, "{}"),
            lockedSettings
        )
        assertTrue(jrnBlocked.startsWith("ERROR:"))
        assertEquals(0, backend.journalReadCalls)

        val camBlocked = orchestrator.executeToolCall(
            LlmToolCall("3", "camera_snapshot", "{}"),
            lockedSettings
        )
        assertTrue(camBlocked.startsWith("ERROR:"))
    }

    @Test
    fun capsToolCallsAtFourRoundsAndOmitsToolsOnFifthRound() = runTest {
        val backend = StubBackend()
        val log = DiagnosticLog()
        val observedToolCounts = mutableListOf<Int>()

        val endlessToolGateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                observedToolCounts += tools.size
                return if (tools.isNotEmpty()) {
                    Result.success(
                        LlmCompletionResponse(
                            content = "",
                            toolCalls = listOf(
                                LlmToolCall(
                                    id = "call_${observedToolCounts.size}",
                                    name = ToolCallingOrchestrator.TOOL_DEVICE_STATUS,
                                    argumentsJson = "{}"
                                )
                            )
                        )
                    )
                } else {
                    Result.success(LlmCompletionResponse(content = "Forced final reply on round 5."))
                }
            }
        }

        val orchestrator = ToolCallingOrchestrator(endlessToolGateway, backend, log)
        val settings = AppSettingsSnapshot(sensorDeviceStatusEnabled = true)

        val result = orchestrator.runConversationTurn(
            settings = settings,
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Check status repeatedly"
        ).getOrThrow()

        assertEquals(5, result.roundsExecuted)
        assertEquals("Forced final reply on round 5.", result.finalText)
        assertEquals(listOf(1, 1, 1, 1, 0), observedToolCounts)
        assertEquals(4, result.toolsExecuted.size)
    }
}
