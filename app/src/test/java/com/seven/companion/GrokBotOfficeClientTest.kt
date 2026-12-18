package com.seven.companion

import com.seven.companion.agent.AgentJson
import com.seven.companion.agent.GrokBotOfficeClient
import com.seven.companion.agent.GrokBotOfficeParser
import com.seven.companion.agent.GrokBotOfficeSession
import com.seven.companion.network.LlmCompletionResponse
import com.seven.companion.network.LlmGateway
import com.seven.companion.network.LlmToolCall
import com.seven.companion.network.LlmToolDefinition
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.network.ToolCallingOrchestrator
import com.seven.companion.network.ToolExecutionBackend
import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class GrokBotOfficeClientTest {

    private class FakeGrokBotServer(
        private val tamperServerProof: Boolean = false,
        private val handler: (String, Map<String, Any?>) -> Map<String, Any?>
    ) : Closeable {
        private val random = SecureRandom()
        val keyBytes = ByteArray(32).also(random::nextBytes)
        val tokenHex = keyBytes.joinToString("") { "%02x".format(it) }
        private val serverSocket = ServerSocket(0, 8, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        val port = serverSocket.localPort
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        init {
            scope.launch {
                while (!serverSocket.isClosed) {
                    val sock = try {
                        serverSocket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch {
                        sock.use { s ->
                            try {
                                val input = DataInputStream(s.getInputStream())
                                val output = DataOutputStream(s.getOutputStream())
                                val clientNonce = ByteArray(32).also(input::readFully)
                                val serverNonce = ByteArray(32).also(random::nextBytes)
                                val challenge = clientNonce + serverNonce
                                val proof = hmac("server", challenge).also {
                                    if (tamperServerProof) it[0] = (it[0].toInt() xor 0xFF).toByte()
                                }
                                output.write(serverNonce + proof)
                                output.flush()
                                val clientAnswer = ByteArray(32).also(input::readFully)
                                if (!MessageDigest.isEqual(clientAnswer, hmac("client", challenge))) return@use
                                val size = input.readInt()
                                val reqBytes = ByteArray(size).also(input::readFully)
                                val req = AgentJson.parseObject(reqBytes.toString(Charsets.UTF_8))
                                val name = req["name"]?.toString().orEmpty()
                                @Suppress("UNCHECKED_CAST")
                                val args = req["arguments"] as? Map<String, Any?> ?: emptyMap()
                                val result = handler(name, args)
                                val body = AgentJson.encode(mapOf("ok" to true, "result" to result))
                                output.write(body.toByteArray(Charsets.UTF_8))
                                output.flush()
                            } catch (_: Exception) {
                                // Closed or rejected by client
                            }
                        }
                    }
                }
            }
        }

        private fun hmac(role: String, challenge: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(keyBytes, "HmacSHA256"))
                update(role.toByteArray(Charsets.UTF_8))
                doFinal(challenge)
            }

        override fun close() {
            scope.cancel()
            runCatching { serverSocket.close() }
        }
    }

    private val sampleHex = "b".repeat(64)

    @Test
    fun parserAcceptsSevenOfficeUriAndBlocksMamaOrSsrf() {
        val ok = GrokBotOfficeParser.parse(
            "grokbot-office://seven_office@127.0.0.1:42100?token=$sampleHex",
            expectedLane = "seven_office"
        )
        assertTrue(ok.isSuccess)
        assertEquals(42100, ok.getOrThrow().port)

        val wrongLane = GrokBotOfficeParser.parse(
            "grokbot-office://mama_office@127.0.0.1:42100?token=$sampleHex",
            expectedLane = "seven_office"
        )
        assertTrue(wrongLane.isFailure)
        assertTrue(wrongLane.exceptionOrNull()!!.message!!.contains("Wrong Office lane"))

        val ssrf = GrokBotOfficeParser.parse(
            "grokbot-office://seven_office@10.0.0.5:42100?token=$sampleHex",
            expectedLane = "seven_office"
        )
        assertTrue(ssrf.isFailure)
        assertTrue(ssrf.exceptionOrNull()!!.message!!.contains("non-loopback"))
    }

    @Test
    fun connectRejectsAdminOrMamaLaneAndWipesKey() = runBlocking {
        FakeGrokBotServer { _, _ ->
            mapOf("lane" to "admin", "workspace" to "local", "draftOnly" to false)
        }.use { server ->
            val session = GrokBotOfficeSession(
                expectedLane = "seven_office",
                expectedWorkspace = "seven-office",
                displayName = "Seven Office",
                client = GrokBotOfficeClient()
            )
            val res = session.connectAndVerify("export GROKBOT_PORT=${server.port} GROKBOT_TOKEN=${server.tokenHex}")
            assertTrue(res.isFailure)
            assertFalse(session.isConnected)
            assertTrue(res.exceptionOrNull()!!.message!!.contains("Lane mismatch"))
        }
    }

    @Test
    fun liveAskAndEpisodicFlushWorkEndToEnd() = runBlocking {
        val statusPolls = AtomicInteger(0)
        val flushCount = AtomicInteger(0)
        FakeGrokBotServer { name, _ ->
            when (name) {
                "status" -> {
                    val n = statusPolls.incrementAndGet()
                    mapOf(
                        "lane" to "seven_office",
                        "workspace" to "seven-office",
                        "draftOnly" to true,
                        "provider" to "OMNIROUTER",
                        "threadId" to "t-seven-9",
                        "turnId" to 3L,
                        "turnStatus" to if (n >= 3) "completed" else "running",
                        "replyId" to "r-9",
                        "streamingText" to if (n >= 3) "Synthesis ready." else "Synthesizing...",
                        "budget" to mapOf("turnsUsed" to 1, "maxTurns" to 8, "tripped" to false, "tripReason" to "")
                    )
                }
                "send" -> mapOf(
                    "lane" to "seven_office",
                    "workspace" to "seven-office",
                    "draftOnly" to true,
                    "threadId" to "t-seven-9",
                    "turnId" to 3L,
                    "turnStatus" to "running"
                )
                "messages" -> mapOf(
                    "total" to 2,
                    "messages" to listOf(
                        mapOf("id" to "u-9", "role" to "USER", "content" to "Map architecture"),
                        mapOf("id" to "r-9", "role" to "ASSISTANT", "content" to "Symbolic map drafted.")
                    )
                )
                "flush_session" -> {
                    flushCount.incrementAndGet()
                    mapOf("flushedThreads" to 1, "activeSkillsCleared" to true)
                }
                else -> emptyMap()
            }
        }.use { server ->
            val session = GrokBotOfficeSession(
                expectedLane = "seven_office",
                expectedWorkspace = "seven-office",
                displayName = "Seven Office",
                client = GrokBotOfficeClient(),
                pollIntervalMs = 10L,
                maxAskPolls = 10
            )

            assertTrue(
                session.connectAndVerify("grokbot-office://seven_office@127.0.0.1:${server.port}?token=${server.tokenHex}").isSuccess
            )
            assertTrue(session.isConnected)
            assertTrue(session.executeToolAction("set_provider", emptyMap()).isFailure)

            val askRes = session.executeToolAction("ask", mapOf("prompt" to "Map architecture"))
            assertTrue(askRes.isSuccess)
            assertTrue(askRes.getOrThrow().contains("Symbolic map drafted."))
            assertFalse(askRes.getOrThrow().contains(server.tokenHex))

            assertTrue(session.flushAndDisconnect().isSuccess)
            assertEquals(1, flushCount.get())
            assertFalse(session.isConnected)
        }
    }

    @Test
    fun orchestratorGatesToolAndSystemPromptOnOfficeConnection() = runBlocking {
        var connected = false
        val diag = DiagnosticLog()
        val backend = object : ToolExecutionBackend {
            override suspend fun getPinnedAndRecentMemories() = ""
            override suspend fun getRecentJournals() = ""
            override suspend fun getRecentDreamLogs() = ""
            override suspend fun memorySearch(query: String) = ""
            override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean) = ""
            override suspend fun journalRead(date: String?) = ""
            override suspend fun journalWrite(date: String?, title: String, body: String) = ""
            override suspend fun dreamLogRead(query: String?) = ""
            override suspend fun dreamLogWrite(date: String?, title: String, summary: String, themes: String, phiPeak: Float?) = ""
            override suspend fun readDeviceStatus() = ""
            override suspend fun readCoarseLocation() = ""
            override suspend fun speakTts(text: String) = ""
            override suspend fun triggerHapticPulse(pattern: String) = ""
            override suspend fun perplexitySearch(query: String) = ""
            override suspend fun githubListFiles(repo: String?, path: String?) = ""
            override suspend fun githubGetFile(repo: String?, path: String) = ""
            override suspend fun mcpListTools() = "[]"
            override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>) = ""
            override fun isGrokBotOfficeConnected(): Boolean = connected
            override suspend fun callGrokBotOffice(action: String, args: Map<String, Any?>): String = "SEVEN_OFFICE:$action"
        }
        val dummyGateway = object : LlmGateway {
            override suspend fun complete(
                endpoint: String,
                model: String,
                apiKey: String,
                messages: List<LlmTurnMessage>,
                tools: List<LlmToolDefinition>
            ): Result<LlmCompletionResponse> = Result.success(LlmCompletionResponse("ok"))
        }

        val orchestrator = ToolCallingOrchestrator(dummyGateway, backend, diag)
        val settings = AppSettingsSnapshot()

        // Disconnected: not in enabled tools, blocked if called, not in system prompt
        assertFalse(orchestrator.buildEnabledTools(settings).any { it.name == ToolCallingOrchestrator.TOOL_GROKBOT_OFFICE })
        val blockedOut = orchestrator.executeToolCall(
            LlmToolCall("c1", ToolCallingOrchestrator.TOOL_GROKBOT_OFFICE, """{"action":"status"}"""),
            settings
        )
        assertTrue(blockedOut.startsWith("ERROR:"))
        assertFalse(orchestrator.buildSystemPrompt(settings).contains("[GrokBot Office Connected]"))

        // Connected: exposed, executes, appears in system prompt
        connected = true
        assertTrue(orchestrator.buildEnabledTools(settings).any { it.name == ToolCallingOrchestrator.TOOL_GROKBOT_OFFICE })
        assertTrue(orchestrator.buildSystemPrompt(settings).contains("[GrokBot Office Connected]"))
        val okOut = orchestrator.executeToolCall(
            LlmToolCall("c2", ToolCallingOrchestrator.TOOL_GROKBOT_OFFICE, """{"action":"status"}"""),
            settings
        )
        assertEquals("SEVEN_OFFICE:status", okOut)
        assertTrue(diag.entries.value.any { it.action == DiagnosticAction.TOOL_GROKBOT_OFFICE && it.ok })
    }
}
