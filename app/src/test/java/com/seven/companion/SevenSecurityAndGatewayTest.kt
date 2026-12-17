package com.seven.companion

import com.seven.companion.agent.AgentCircuitBreaker
import com.seven.companion.agent.AgentError
import com.seven.companion.agent.AgentWorkspace
import com.seven.companion.agent.LocalAgentServer
import com.seven.companion.agent.SevenGatewayBackend
import com.seven.companion.agent.json
import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.MemoryEntity
import com.seven.companion.security.EndpointValidator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SevenSecurityAndGatewayTest {

    private class FakeBackend : SevenGatewayBackend {
        override fun isSending(): Boolean = false
        override fun messages(): List<ChatMessageEntity> = emptyList()
        override fun memories(): List<MemoryEntity> = emptyList()
        override fun journals(): List<JournalEntity> = emptyList()
        override fun cancelActiveChat() = Unit
        override suspend fun sendChat(prompt: String): Result<String> = Result.success("Seven reply to: $prompt")
    }

    private fun resolveTool(name: String): File {
        val candidates = listOf(File("../tools/$name"), File("tools/$name"))
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate tools/$name from ${File(".").absolutePath}")
    }

    @Test
    fun endpointValidatorRejectsNonStandardPrivateIpLiterals() {
        assertTrue(EndpointValidator.isPrivateOrLocalHost("::ffff:127.0.0.1"))
        assertTrue(EndpointValidator.isPrivateOrLocalHost("::ffff:169.254.169.254"))
        assertTrue(EndpointValidator.isPrivateOrLocalHost("2130706433"))
        assertTrue(EndpointValidator.isPrivateOrLocalHost("0x7f000001"))
        assertTrue(EndpointValidator.isPrivateOrLocalHost("0177.0.0.1"))
        assertFalse(EndpointValidator.isPrivateOrLocalHost("example.com"))
    }

    @Test
    fun circuitBreakerStopsRunawayBurstAndFailures() {
        var now = 1000L
        val breaker = AgentCircuitBreaker(maxTurns = 10, burstLimit = 2, burstWindowSec = 15, failureLimit = 2, clockMs = { now })
        breaker.acquireTurn()
        breaker.acquireTurn()
        try {
            breaker.acquireTurn()
            fail("Expected burst trip")
        } catch (e: AgentError) {
            assertEquals("circuit_breaker_tripped", e.code)
            assertEquals(429, e.httpStatus)
        }
    }

    @Test
    fun localAgentServerScopesHard401AndMcpCliEndToEnd() = runBlocking {
        val incidentDir = Files.createTempDirectory("seven_gw_incidents_").toFile()
        try {
            val port = LocalAgentServer(incidentDir = incidentDir).use { server ->
                val ws = AgentWorkspace(
                    backend = FakeBackend(),
                    onRevokeChatToken = { reason -> server.revokeChatToken(reason) },
                    ttlRemainingProvider = { server.ttlRemainingSeconds() },
                    lastIncidentLogProvider = { server.lastIncidentLog.value }
                )
                server.start(ws::dispatch)
                val script = resolveTool("check_gateway.py")
                val proc = ProcessBuilder("python3", script.absolutePath)
                    .redirectErrorStream(true)
                    .apply {
                        environment()["SEVEN_PORT"] = server.port.toString()
                        environment()["SEVEN_TOKEN"] = server.adminToken
                        environment()["SEVEN_CHAT_TOKEN"] = server.chatToken
                    }
                    .start()
                if (!proc.waitFor(45, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                    fail("check_gateway.py timed out")
                }
                assertEquals(proc.inputStream.bufferedReader().readText(), 0, proc.exitValue())
                server.port
            }
            assertTrue(runCatching { Socket("127.0.0.1", port).close() }.isFailure)
        } finally {
            incidentDir.deleteRecursively()
        }
    }

    @Test
    fun localAgentServerDeadManTtlAutoExpiresAndDumpsSanitizedLog() = runBlocking {
        val incidentDir = Files.createTempDirectory("seven_ttl_incidents_").toFile()
        val latch = CountDownLatch(1)
        var logPath = ""
        val server = LocalAgentServer(
            ttlSeconds = 2,
            incidentDir = incidentDir,
            onAutoShutdown = { _, path ->
                logPath = path
                latch.countDown()
            }
        )
        try {
            val adminHex = server.adminToken
            val chatHex = server.chatToken
            server.start { _, _ -> json("ok" to true) }
            assertTrue("Expected TTL auto-shutdown", latch.await(6, TimeUnit.SECONDS))
            assertTrue(server.sessionExpired)
            assertTrue(File(logPath).isFile)
            val txt = File(logPath).readText()
            assertTrue(txt.contains("ttl_expired"))
            assertFalse(txt.contains(adminHex))
            assertFalse(txt.contains(chatHex))
        } finally {
            server.close()
            incidentDir.deleteRecursively()
        }
    }
}
