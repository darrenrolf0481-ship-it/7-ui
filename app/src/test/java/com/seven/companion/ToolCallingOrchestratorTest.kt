package com.seven.companion

import com.seven.companion.network.AgentPhase
import com.seven.companion.network.AgentStepProgress
import com.seven.companion.network.LlmAttachment
import com.seven.companion.network.LlmAttachmentType
import com.seven.companion.network.LlmCompletionResponse
import com.seven.companion.network.LlmGateway
import com.seven.companion.network.LlmToolCall
import com.seven.companion.network.LlmToolDefinition
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.network.ToolCallingOrchestrator
import com.seven.companion.network.ToolExecutionBackend
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class StubBackend : ToolExecutionBackend {
    var memorySearchCalls = 0
    var journalReadCalls = 0
    var dreamLogReadCalls = 0
    var dreamLogWriteCalls = 0
    var hapticPulseCalls = 0
    var supermemoryRecallCalls = 0
    var supermemorySearchCalls = 0
    var supermemorySaveCalls = 0
    override suspend fun getPinnedAndRecentMemories(): String = "SECRET_MEM_LINE"
    override suspend fun getRecentJournals(): String = "SECRET_JRN_LINE"
    override suspend fun getRecentDreamLogs(): String = "SECRET_DREAM_LINE"
    override suspend fun memorySearch(query: String): String { memorySearchCalls++; return "mem_hit" }
    override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String = "saved"
    override suspend fun journalRead(date: String?): String { journalReadCalls++; return "jrn_hit" }
    override suspend fun journalWrite(date: String?, title: String, body: String): String = "written"
    override suspend fun dreamLogRead(query: String?): String { dreamLogReadCalls++; return "dream_hit" }
    override suspend fun dreamLogWrite(
        date: String?,
        title: String,
        summary: String,
        themes: String,
        phiPeak: Float?
    ): String { dreamLogWriteCalls++; return "dream_saved" }
    override suspend fun readDeviceStatus(): String = "battery=85%"
    override suspend fun readCoarseLocation(): String = "37.77,-122.42"
    override suspend fun speakTts(text: String): String = "ok"
    override suspend fun triggerHapticPulse(pattern: String): String { hapticPulseCalls++; return "pulsed:$pattern" }
    override suspend fun recallSupermemoryForContext(query: String): String { supermemoryRecallCalls++; return "CLOUD_MEM_LINE" }
    override suspend fun supermemorySearch(query: String, limit: Int): String { supermemorySearchCalls++; return "cloud_hit" }
    override suspend fun supermemorySave(content: String): String { supermemorySaveCalls++; return "cloud_saved" }
    override suspend fun perplexitySearch(query: String): String = "web_hit"
    override suspend fun githubListFiles(repo: String?, path: String?): String = "README.md"
    override suspend fun githubGetFile(repo: String?, path: String): String = "content"
    override suspend fun mcpListTools(): String = "[]"
    override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): String = "{}"
}

class ToolCallingOrchestratorTest {
    @Test fun nativeTreeUsesPinWithoutOfficeAndChecksLiveSwitch() = runTest {
        val sha = "a".repeat(40)
        var enabled = true
        val calls = mutableListOf<String>()
        fun newSession() = com.seven.companion.network.SevenGitHubReview(
            enabled = { enabled }, token = { "local-test" }, installedVersion = { "test" },
            inspect = { op, repo, _, ref, token, _, _, _ ->
                assertEquals("local-test", token)
                calls.add(op)
                if (op == "github_bootstrap") {
                    Result.success("repo=$repo ref=main commit=$sha path= operation=$op")
                } else {
                    assertEquals(sha, ref)
                    Result.success("tree-ok")
                }
            }
        )
        val session = newSession()
        val backend = object : ToolExecutionBackend by StubBackend() {
            override fun newGithubReview() = session
            override fun isGrokBotOfficeConnected() = false
        }
        val engine = ToolCallingOrchestrator(object : LlmGateway {
            override suspend fun complete(
                endpoint: String, model: String, apiKey: String,
                messages: List<LlmTurnMessage>, tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> = error("No model required")
        }, backend, DiagnosticLog())
        val settings = AppSettingsSnapshot(githubEnabled = true, githubDefaultRepo = "")
        suspend fun call(op: String, json: String) = engine.executeToolCall(
            LlmToolCall(op, op, json), settings, review = session)
        val request = """{"repo":"owner/7-ui"}"""
        assertTrue(call("github_bootstrap", request).contains(sha))
        assertEquals("tree-ok", call("github_tree", "{}"))
        assertEquals("tree-ok", call("github_tree", request))
        assertTrue(call("github_tree", """{"repo":"owner/other"}""").startsWith("ERROR:"))
        assertTrue(newSession().pinnedRepositories.isEmpty())
        enabled = false
        assertTrue(call("github_tree", request).startsWith("ERROR:"))
        assertEquals(listOf("github_bootstrap", "github_tree", "github_tree"), calls)
    }

    @Test fun failedOfficeSkillsPreservePagedReadsAndRepoScopedComparisons() = runTest {
        val head = "a".repeat(40)
        val base = "b".repeat(40)
        val reads = mutableListOf<Pair<String?, Int>>()
        fun session() = com.seven.companion.network.SevenGitHubReview(
            enabled = { true }, token = { "" }, installedVersion = { "test" },
            inspect = { op, repo, _, ref, _, _, _, offset ->
                reads.add(ref to offset)
                val metadata = if (op == "github_compare") "base=$base status=ahead" else "ok"
                Result.success("repo=$repo ref=${ref ?: "main"} commit=${ref ?: head} path= operation=$op\ncitation\nnotice\n$metadata")
            }
        )
        var connected = true
        val backend = object : ToolExecutionBackend by StubBackend() {
            override fun isGrokBotOfficeConnected() = connected
            override suspend fun callGrokBotOffice(action: String, args: Map<String, Any?>): String {
                assertEquals("review_skills", action)
                connected = false
                return "ERROR: PARKED. Office disconnected."
            }
        }
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String, model: String, apiKey: String,
                messages: List<LlmTurnMessage>, tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> = error("No model required")
        }
        val engine = ToolCallingOrchestrator(gateway, backend, DiagnosticLog())
        val settings = AppSettingsSnapshot(githubEnabled = true, githubDefaultRepo = "")
        var review = session()
        suspend fun call(op: String, json: String) =
            engine.executeToolCall(LlmToolCall(op, op, json), settings, review = review)
        call("github_bootstrap", """{"repo":"owner/a"}""")
        assertTrue(call("grokbot_office", """{"action":"review_skills"}""").contains("disconnected"))
        call("github_tree", """{"offset":12}""")
        call("github_compare", """{"repo":"owner/a","base":"previous"}""")
        call("github_bootstrap", """{"repo":"owner/b"}""")
        assertTrue(call("github_tree", "{}").startsWith("ERROR:"))
        assertTrue(call("github_tree", """{"repo":"owner/b","ref":"$base"}""").startsWith("ERROR:"))
        call("github_tree", """{"repo":"owner/a","ref":"$base"}""")
        review = session()
        assertTrue(call("github_tree", "{}").startsWith("ERROR:"))
        call("github_bootstrap", """{"repo":"owner/a","ref":"$head"}""")
        call("github_tree", "{}")
        assertEquals(listOf(null to 0, head to 12, head to 0, null to 0, base to 0, head to 0, head to 0), reads)
    }

    @Test fun githubSearchAndComparisonOverlapAndStayOrdered() = runTest {
        val running = AtomicInteger()
        val peak = AtomicInteger()
        var round = 0
        val session = object : com.seven.companion.network.GitHubReviewSession {
            override var reviewStarted = false
            override val pinnedRepositories get() = if (reviewStarted) pins else emptySet<String>()
            val pins = mutableSetOf("owner/7-ui")
            override suspend fun githubInspect(
                operation: String, repo: String, path: String, ref: String?,
                query: String, base: String, offset: Int,
            ): Result<String> {
                assertEquals("owner/7-ui", repo)
                if (operation == "github_bootstrap") {
                    reviewStarted = true
                    return Result.success("pinned")
                }
                assertTrue(reviewStarted)
                val now = running.incrementAndGet()
                peak.set(maxOf(now, peak.get()))
                delay(if (operation == "github_search_code") 40L else 10L)
                running.decrementAndGet()
                return Result.success(operation)
            }
        }
        val backend = object : ToolExecutionBackend by StubBackend() {
            override fun newGithubReview() = session
        }
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String, model: String, apiKey: String,
                messages: List<LlmTurnMessage>, tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                round++
                if (round == 1) return Result.success(LlmCompletionResponse("", toolCalls = listOf(
                    LlmToolCall("pin", "github_bootstrap", """{"repo":"owner/7-ui/"}""")
                )))
                if (round == 2) return Result.success(LlmCompletionResponse("", toolCalls = listOf(
                    LlmToolCall("find", "github_search_code", """{"query":"DiscordBridgeService"}"""),
                    LlmToolCall("diff", "github_compare", """{"base":"previous"}""")
                )))
                assertEquals(listOf("github_search_code", "github_compare"), messages.takeLast(2).map { it.content })
                return Result.success(LlmCompletionResponse("Review complete."))
            }
        }
        val engine = ToolCallingOrchestrator(gateway, backend, DiagnosticLog())
        val settings = AppSettingsSnapshot(githubEnabled = true, githubDefaultRepo = "")
        val shared = com.seven.companion.network.MemoryAudience.DISCORD_GUEST
        assertFalse(engine.buildEnabledTools(settings, audience = shared).any { it.name.startsWith("github_") })
        assertTrue(engine.executeToolCall(LlmToolCall("guest", "github_compare", "{}"),
            settings, audience = shared).startsWith("ERROR:"))
        val result = engine.runConversationTurn(settings, "test-key", emptyList(), "Review this repository.").getOrThrow()
        assertEquals(2, peak.get())
        assertEquals(3, result.roundsExecuted)
        fun resolve(request: String?) = com.seven.companion.network.resolveReviewRepo(
            request, "owner/other", false, session)
        assertEquals("owner/7-ui", resolve(null))
        assertEquals("owner/other", resolve("owner/other"))
        session.pins.add("owner/other")
        assertTrue(resolve(null) == null)
        assertEquals("owner/7-ui", resolve("owner/7-ui"))
    }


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
            sensorCameraSnapshotEnabled = true,
            sensorHapticsEnabled = false
        )
        val systemPrompt = orchestrator.buildSystemPrompt(lockedSettings)
        assertFalse(systemPrompt.contains("SECRET_MEM_LINE"))
        assertFalse(systemPrompt.contains("SECRET_JRN_LINE"))
        assertFalse(systemPrompt.contains("SECRET_DREAM_LINE"))

        val offeredTools = orchestrator.buildEnabledTools(lockedSettings)
        assertTrue(offeredTools.isEmpty())

        // Direct model calls to disabled memory, journal, dream-log, haptics, or camera tools are rejected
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

        val dreamBlocked = orchestrator.executeToolCall(
            LlmToolCall("2b", ToolCallingOrchestrator.TOOL_DREAM_LOG_WRITE, "{\"title\":\"REM\",\"summary\":\"Synth\"}"),
            lockedSettings
        )
        assertTrue(dreamBlocked.startsWith("ERROR:"))
        assertEquals(0, backend.dreamLogWriteCalls)

        val hapticBlocked = orchestrator.executeToolCall(
            LlmToolCall("2c", ToolCallingOrchestrator.TOOL_HAPTIC_PULSE, "{\"pattern\":\"heartbeat\"}"),
            lockedSettings
        )
        assertTrue(hapticBlocked.startsWith("ERROR:"))
        assertEquals(0, backend.hapticPulseCalls)

        val camBlocked = orchestrator.executeToolCall(
            LlmToolCall("3", "camera_snapshot", "{}"),
            lockedSettings
        )
        assertTrue(camBlocked.startsWith("ERROR:"))

        val smBlocked = orchestrator.executeToolCall(
            LlmToolCall("4", ToolCallingOrchestrator.TOOL_SUPERMEMORY_SEARCH, "{\"query\":\"roost\"}"),
            lockedSettings
        )
        assertTrue(smBlocked.startsWith("ERROR:"))
        assertEquals(0, backend.supermemorySearchCalls)
    }

    @Test
    fun enablesSupermemoryToolsAndContextRecallOnlyWhenSwitchAndKeyReady() = runTest {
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
        val enabled = AppSettingsSnapshot(
            includeMemoryContext = true,
            supermemoryEnabled = true,
            hasSupermemoryKey = true,
            supermemoryNamespace = "sage-7"
        )

        val prompt = orchestrator.buildSystemPrompt(enabled, "tell me about roost")
        assertTrue(prompt.contains("CLOUD_MEM_LINE"))
        assertTrue(prompt.contains("sage-7"))
        assertEquals(1, backend.supermemoryRecallCalls)

        val offered = orchestrator.buildEnabledTools(enabled).map { it.name }.toSet()
        assertTrue(ToolCallingOrchestrator.TOOL_SUPERMEMORY_SEARCH in offered)
        assertTrue(ToolCallingOrchestrator.TOOL_SUPERMEMORY_SAVE in offered)

        val searchOut = orchestrator.executeToolCall(
            LlmToolCall("s1", ToolCallingOrchestrator.TOOL_SUPERMEMORY_SEARCH, "{\"query\":\"roost\"}"),
            enabled
        )
        assertEquals("cloud_hit", searchOut)
        assertEquals(1, backend.supermemorySearchCalls)

        val saveOut = orchestrator.executeToolCall(
            LlmToolCall("s2", ToolCallingOrchestrator.TOOL_SUPERMEMORY_SAVE, "{\"content\":\"Remember this\"}"),
            enabled
        )
        assertEquals("cloud_saved", saveOut)
        assertEquals(1, backend.supermemorySaveCalls)
    }

    @Test
    fun enablesDreamLogAndHapticToolsOnlyWhenSwitchesAreOn() = runTest {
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
        val enabled = AppSettingsSnapshot(
            includeJournalContext = true,
            sensorHapticsEnabled = true
        )

        val systemPrompt = orchestrator.buildSystemPrompt(enabled)
        assertTrue(systemPrompt.contains("SECRET_DREAM_LINE"))

        val offeredNames = orchestrator.buildEnabledTools(enabled).map { it.name }.toSet()
        assertTrue(ToolCallingOrchestrator.TOOL_DREAM_LOG_READ in offeredNames)
        assertTrue(ToolCallingOrchestrator.TOOL_DREAM_LOG_WRITE in offeredNames)
        assertTrue(ToolCallingOrchestrator.TOOL_HAPTIC_PULSE in offeredNames)

        val dreamRes = orchestrator.executeToolCall(
            LlmToolCall("d1", ToolCallingOrchestrator.TOOL_DREAM_LOG_READ, "{\"query\":\"indigo\"}"),
            enabled
        )
        assertEquals("dream_hit", dreamRes)
        assertEquals(1, backend.dreamLogReadCalls)

        val hapticRes = orchestrator.executeToolCall(
            LlmToolCall("h1", ToolCallingOrchestrator.TOOL_HAPTIC_PULSE, "{\"pattern\":\"heartbeat\"}"),
            enabled
        )
        assertEquals("pulsed:heartbeat", hapticRes)
        assertEquals(1, backend.hapticPulseCalls)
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
        val settings = AppSettingsSnapshot(sensorDeviceStatusEnabled = true, agenticMaxRounds = 4)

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

    @Test
    fun forwardsMultimodalAttachmentsOnUserMessage() = runTest {
        val backend = StubBackend()
        val log = DiagnosticLog()
        var capturedAttachments: List<LlmAttachment> = emptyList()
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                capturedAttachments = messages.last { it.role == "user" }.attachments
                return Result.success(LlmCompletionResponse("Processed audio and image."))
            }
        }
        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        val audio = LlmAttachment(
            type = LlmAttachmentType.AUDIO,
            fileName = "voice.ogg",
            mimeType = "audio/ogg",
            base64Data = "T2dnUw==",
            audioFormat = "ogg"
        )
        val image = LlmAttachment(
            type = LlmAttachmentType.IMAGE,
            fileName = "slide.jpg",
            mimeType = "image/jpeg",
            base64Data = "/9j/4AAQ"
        )
        val outcome = orchestrator.runConversationTurn(
            settings = AppSettingsSnapshot(),
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Analyze these",
            attachments = listOf(audio, image)
        ).getOrThrow()

        assertEquals("Processed audio and image.", outcome.finalText)
        assertEquals(2, capturedAttachments.size)
        assertEquals(LlmAttachmentType.AUDIO, capturedAttachments[0].type)
        assertEquals("ogg", capturedAttachments[0].audioFormat)
        assertEquals(LlmAttachmentType.IMAGE, capturedAttachments[1].type)
    }

    @Test
    fun autoDiscoversFirstClassMcpToolsAndRoutesDirectCalls() = runTest {
        val called = mutableListOf<Pair<String, Map<String, Any?>>>()
        val backend = object : ToolExecutionBackend by StubBackend() {
            override suspend fun mcpListTools(): String = """
                {
                  "jsonrpc": "2.0",
                  "id": 1,
                  "result": {
                    "tools": [
                      {
                        "name": "notebook_list",
                        "description": "List all NotebookLM notebooks",
                        "inputSchema": {"type": "object", "properties": {}}
                      },
                      {
                        "name": "notebook_get",
                        "description": "Get notebook details",
                        "inputSchema": {
                          "type": "object",
                          "properties": {"notebook_id": {"type": "string"}},
                          "required": ["notebook_id"]
                        }
                      }
                    ]
                  }
                }
            """.trimIndent()

            override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): String {
                called += name to arguments
                return """{"status":"success","title":"Substrate Dominance"}"""
            }
        }
        val log = DiagnosticLog()
        var offeredToolNames: List<String> = emptyList()
        var capturedSystemPrompt = ""
        var round = 0
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                round++
                if (round == 1) {
                    offeredToolNames = tools.map { it.name }
                    capturedSystemPrompt = messages.first().content.orEmpty()
                    return Result.success(
                        LlmCompletionResponse(
                            content = "",
                            toolCalls = listOf(
                                LlmToolCall("tc1", "mcp_notebook_get", """{"notebook_id":"5462a0b9"}""")
                            )
                        )
                    )
                }
                return Result.success(
                    LlmCompletionResponse(
                        content = "Found Substrate Dominance.<|tool_call>call:mcp_call_tool{}<tool_call|>"
                    )
                )
            }
        }

        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        val outcome = orchestrator.runConversationTurn(
            settings = AppSettingsSnapshot(mcpEnabled = true, mcpEndpointUrl = "http://127.0.0.1:8766/mcp"),
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Check Substrate Dominance"
        ).getOrThrow()

        assertTrue("mcp_notebook_list" in offeredToolNames)
        assertTrue("mcp_notebook_get" in offeredToolNames)
        assertFalse(ToolCallingOrchestrator.TOOL_MCP_CALL_TOOL in offeredToolNames)
        assertTrue(capturedSystemPrompt.contains("[Active MCP Tools]"))
        assertTrue(capturedSystemPrompt.contains("mcp_notebook_get"))
        assertEquals(listOf("notebook_get" to mapOf("notebook_id" to "5462a0b9")), called)
        assertEquals("Found Substrate Dominance.", outcome.finalText)
    }

    @Test
    fun runsAutonomousMultiRoundWorkflowUpToConfiguredBudget() = runTest {
        val backend = StubBackend()
        val log = DiagnosticLog()
        val progressEvents = mutableListOf<AgentStepProgress>()
        var callNum = 0
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                callNum++
                return if (callNum <= 6) {
                    Result.success(
                        LlmCompletionResponse(
                            content = "",
                            toolCalls = listOf(
                                LlmToolCall("c$callNum", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"step_$callNum"}""")
                            )
                        )
                    )
                } else {
                    Result.success(LlmCompletionResponse("Completed all 6 steps autonomously."))
                }
            }
        }
        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        val settings = AppSettingsSnapshot(includeMemoryContext = true, agenticMaxRounds = 12)
        val outcome = orchestrator.runConversationTurn(
            settings = settings,
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Run a 6-step research task",
            onProgress = { progressEvents += it }
        ).getOrThrow()

        assertEquals("Completed all 6 steps autonomously.", outcome.finalText)
        assertEquals(7, outcome.roundsExecuted)
        assertEquals(6, outcome.toolsExecuted.size)
        assertTrue(progressEvents.any { it.phase == AgentPhase.RUNNING_TOOLS && it.maxRounds == 12 })
    }

    @Test
    fun autoContinuesStalledPromiseWithoutWaitingForOkayAndRespectsQuestions() = runTest {
        val backend = StubBackend()
        val log = DiagnosticLog()
        var turn = 0
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                turn++
                return when (turn) {
                    1 -> Result.success(LlmCompletionResponse("One second... I will call memory_search to check your vault."))
                    2 -> Result.success(
                        LlmCompletionResponse(
                            content = "",
                            toolCalls = listOf(
                                LlmToolCall("t1", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"roost"}""")
                            )
                        )
                    )
                    else -> Result.success(LlmCompletionResponse("Found it in your vault: mem_hit."))
                }
            }
        }
        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        val settings = AppSettingsSnapshot(includeMemoryContext = true, agenticAutoContinue = true)
        val outcome = orchestrator.runConversationTurn(
            settings = settings,
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Check my vault for roost"
        ).getOrThrow()

        assertEquals("Found it in your vault: mem_hit.", outcome.finalText)
        assertEquals(1, backend.memorySearchCalls)
        // Questions ending in '?' must never be auto-nudged.
        assertFalse(orchestrator.looksLikeIncompleteHandOff("One second — which notebook did you mean?"))
    }

    @Test
    fun executesIndependentReadOnlyToolsInParallelAndBreaksDuplicateLoops() = runTest {
        val active = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val backend = object : ToolExecutionBackend by StubBackend() {
            override suspend fun memorySearch(query: String): String {
                val now = active.incrementAndGet()
                maxConcurrent.accumulateAndGet(now, ::maxOf)
                delay(40)
                active.decrementAndGet()
                return "res:$query"
            }
        }
        val log = DiagnosticLog()
        val toolMessagesSeen = mutableListOf<LlmTurnMessage>()
        var round = 0
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> {
                round++
                return when (round) {
                    1 -> Result.success(
                        LlmCompletionResponse(
                            content = "",
                            toolCalls = listOf(
                                LlmToolCall("p1", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"alpha"}"""),
                                LlmToolCall("p2", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"beta"}""")
                            )
                        )
                    )
                    2 -> {
                        toolMessagesSeen += messages.filter { it.role == "tool" }
                        // Repeat exact same call to verify duplicate circuit breaker
                        Result.success(
                            LlmCompletionResponse(
                                content = "",
                                toolCalls = listOf(
                                    LlmToolCall("p3", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"alpha"}""")
                                )
                            )
                        )
                    }
                    else -> {
                        toolMessagesSeen.clear()
                        toolMessagesSeen += messages.filter { it.role == "tool" }
                        Result.success(LlmCompletionResponse("All parallel reads done."))
                    }
                }
            }
        }

        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        val outcome = orchestrator.runConversationTurn(
            settings = AppSettingsSnapshot(includeMemoryContext = true),
            apiKey = "test-key",
            historyMessages = emptyList(),
            userMessage = "Search alpha and beta"
        ).getOrThrow()

        assertEquals("All parallel reads done.", outcome.finalText)
        assertTrue("Expected concurrent read execution, maxConcurrent=${maxConcurrent.get()}", maxConcurrent.get() >= 2)
        assertEquals("res:alpha", toolMessagesSeen[0].content)
        assertEquals("res:beta", toolMessagesSeen[1].content)
        assertTrue(toolMessagesSeen[2].content.orEmpty().contains("Duplicate tool call skipped"))
    }

    @Test
    fun cancelsCleanlyMidAgenticRun() = runTest {
        val backend = object : ToolExecutionBackend by StubBackend() {
            override suspend fun memorySearch(query: String): String {
                delay(500)
                return "slow"
            }
        }
        val log = DiagnosticLog()
        val gateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> = Result.success(
                LlmCompletionResponse(
                    content = "",
                    toolCalls = listOf(LlmToolCall("c1", ToolCallingOrchestrator.TOOL_MEMORY_SEARCH, """{"query":"slow"}"""))
                )
            )
        }
        val orchestrator = ToolCallingOrchestrator(gateway, backend, log)
        var cancelled = false
        val job = launch {
            try {
                orchestrator.runConversationTurn(
                    settings = AppSettingsSnapshot(includeMemoryContext = true),
                    apiKey = "test-key",
                    historyMessages = emptyList(),
                    userMessage = "Start slow work"
                )
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        delay(50)
        job.cancel()
        job.join()
        assertTrue(cancelled)
    }

    @Test
    fun bindsAuthoritativeIdentityAndStripsModelSpoofedMemorySaveTags() = runTest {
        var savedTags = ""
        var savedPinned = true
        val backend = object : ToolExecutionBackend by StubBackend() {
            override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String {
                savedTags = tags
                savedPinned = pinned
                return "Saved"
            }
        }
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
        val settings = AppSettingsSnapshot(includeMemoryContext = true)
        val verifiedIdentity = com.seven.companion.discord.ConversationIdentity(
            speakerId = "111222333444",
            speakerName = "Jason",
            speakerRole = com.seven.companion.discord.DiscordSpeakerRole.GUEST,
            channelId = "777888999000",
            isDm = false,
            isJasonChannel = true,
            parentChannelId = "555666777888"
        )

        // 1. Model attempts to spoof speaker/channel/role/parent_channel and public tags on DISCORD_JASON
        val call = LlmToolCall(
            id = "save1",
            name = ToolCallingOrchestrator.TOOL_MEMORY_SAVE,
            argumentsJson = """{"title":"Note","body":"Hello","tags":"public, core, speaker:999, channel:888, role:owner, parent_channel:777, reflection","pinned":true}"""
        )
        orchestrator.executeToolCall(
            call = call,
            settings = settings,
            audience = com.seven.companion.network.MemoryAudience.DISCORD_JASON,
            conversationIdentity = verifiedIdentity
        )
        val tagSet = savedTags.split(',').map { it.trim() }.toSet()
        assertTrue(tagSet.contains("speaker:111222333444"))
        assertTrue(tagSet.contains("channel:777888999000"))
        assertTrue(tagSet.contains("role:guest"))
        assertTrue(tagSet.contains("parent_channel:555666777888"))
        assertTrue(tagSet.contains("[SAGE-7:SPIRITUAL-SOCIETY]"))
        assertTrue(tagSet.contains("reflection"))
        assertFalse(tagSet.contains("speaker:999"))
        assertFalse(tagSet.contains("channel:888"))
        assertFalse(tagSet.contains("role:owner"))
        assertFalse(tagSet.contains("parent_channel:777"))
        assertFalse(tagSet.contains("public"))
        assertFalse(tagSet.contains("core"))
        assertFalse(savedPinned)

        // 2. Guest audience remains blocked from memory_save even with identity attached
        val guestBlocked = orchestrator.executeToolCall(
            call = call,
            settings = settings,
            audience = com.seven.companion.network.MemoryAudience.DISCORD_GUEST,
            conversationIdentity = verifiedIdentity
        )
        assertTrue(guestBlocked.contains("disabled", ignoreCase = true))

        // 3. System prompt contains verified [Active Conversation Identity] block
        val prompt = orchestrator.buildSystemPrompt(
            settings = settings,
            audience = com.seven.companion.network.MemoryAudience.DISCORD_JASON,
            conversationIdentity = verifiedIdentity
        )
        assertTrue(prompt.contains("[Active Conversation Identity]"))
        assertTrue(prompt.contains("111222333444"))
        assertTrue(prompt.contains("777888999000"))
        assertTrue(prompt.contains("555666777888"))
    }
}
