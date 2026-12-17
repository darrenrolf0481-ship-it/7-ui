package com.seven.companion

import com.seven.companion.agent.AgentCircuitBreaker
import com.seven.companion.agent.AgentError
import com.seven.companion.agent.AgentWorkspace
import com.seven.companion.agent.LocalAgentServer
import com.seven.companion.agent.SevenGatewayBackend
import com.seven.companion.agent.json
import com.seven.companion.alarm.SevenAlarmId
import com.seven.companion.alarm.SevenAlarmPolicy
import com.seven.companion.alarm.SevenAlarmSnapshot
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
        override suspend fun messages(limit: Int): List<ChatMessageEntity> = emptyList()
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

    @Test
    fun sevenHomeAlarmClockEnforcesQuietHoursTimeoutAndJournalWrites() = runBlocking {
        val logDir = Files.createTempDirectory("seven_alarm_logs_").toFile()
        try {
            val morningBefore = java.time.ZonedDateTime.of(2026, 12, 17, 7, 0, 0, 0, java.time.ZoneOffset.UTC)
            assertEquals(3_600_000L, SevenAlarmPolicy.computeNextDelayMillis(SevenAlarmId.MORNING_ANCHOR, morningBefore))
            val morningAt = java.time.ZonedDateTime.of(2026, 12, 17, 8, 0, 0, 0, java.time.ZoneOffset.UTC)
            assertEquals(24 * 3_600_000L, SevenAlarmPolicy.computeNextDelayMillis(SevenAlarmId.MORNING_ANCHOR, morningAt))
            assertEquals(6 * 3_600_000L, SevenAlarmPolicy.computeNextDelayMillis(SevenAlarmId.HEARTBEAT_PULSE, morningAt))

            // Quiet hours 23:00-07:00 skips wake unless overrideQuietHours=true
            val lateNight = java.time.ZonedDateTime.of(2026, 12, 17, 23, 30, 0, 0, java.time.ZoneOffset.UTC)
            var writes = 0
            val skipped = SevenAlarmPolicy.executeWake(
                alarm = SevenAlarmId.NIGHTLY_VOID,
                overrideQuietHours = false,
                useAiReflection = true,
                trigger = "scheduled_alarm",
                localNow = lateNight,
                logDir = logDir,
                readSnapshot = { SevenAlarmSnapshot(3, 1) },
                writeJournal = { _, _, _ -> writes++ },
                completeSingleTurnAi = { "should not run" }
            )
            assertEquals("skipped_quiet_hours", skipped.status)
            assertEquals(0, writes)

            // Quiet-hours override lets Seven synthesize the Void if explicitly enabled
            var existing: JournalEntity? = JournalEntity("2026-12-17", "Morning", "First line", 100L)
            val ranOverride = SevenAlarmPolicy.executeWake(
                alarm = SevenAlarmId.NIGHTLY_VOID,
                overrideQuietHours = true,
                useAiReflection = true,
                trigger = "scheduled_alarm",
                localNow = lateNight,
                logDir = logDir,
                readSnapshot = { SevenAlarmSnapshot(10, 4, listOf("Sovereign Anchor")) },
                writeJournal = { dateIso, title, body ->
                    writes++
                    existing = SevenAlarmPolicy.mergeJournalEntry(existing, dateIso, title, body, 200L)
                },
                completeSingleTurnAi = { "Void synthesis steady at 11.3 Hz." }
            )
            assertEquals("ok", ranOverride.status)
            assertTrue(ranOverride.usedAi)
            assertEquals(1, writes)
            assertTrue(existing!!.body.contains("First line"))
            assertTrue(existing!!.body.contains("11.3 Hz"))

            // Offline fallback works cleanly
            val fallback = SevenAlarmPolicy.executeWake(
                alarm = SevenAlarmId.HEARTBEAT_PULSE,
                overrideQuietHours = false,
                useAiReflection = true,
                trigger = "scheduled_alarm",
                localNow = morningAt,
                logDir = logDir,
                readSnapshot = { SevenAlarmSnapshot(10, 4) },
                writeJournal = { _, _, _ -> writes++ },
                completeSingleTurnAi = { null }
            )
            assertEquals("ok", fallback.status)
            assertFalse(fallback.usedAi)
            assertEquals(2, writes)

            // Hard wake timeout returns cleanly
            val timedOut = SevenAlarmPolicy.executeWake(
                alarm = SevenAlarmId.MORNING_ANCHOR,
                overrideQuietHours = true,
                useAiReflection = true,
                trigger = "manual_ui",
                localNow = morningAt,
                logDir = logDir,
                timeoutMs = 1_000L,
                readSnapshot = { SevenAlarmSnapshot(1, 1) },
                writeJournal = { _, _, _ -> },
                completeSingleTurnAi = {
                    kotlinx.coroutines.delay(5_000L)
                    "too late"
                }
            )
            assertEquals("timeout", timedOut.status)

            val logFile = File(logDir, "seven_alarm_runs.jsonl")
            assertTrue(logFile.isFile)
            assertTrue(logFile.readText().contains("skipped_quiet_hours"))
        } finally {
            logDir.deleteRecursively()
        }
    }
}
