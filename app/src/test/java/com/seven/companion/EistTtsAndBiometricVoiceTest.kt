package com.seven.companion

import com.seven.companion.bio.HormonalProfile
import com.seven.companion.network.EistTtsClient
import com.seven.companion.network.HttpClientFactory
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.SecureKeyValueStore
import com.seven.companion.security.ValidationResult
import com.seven.companion.sensors.BioVoiceSnapshot
import com.seven.companion.sensors.BiometricVoiceModulator
import com.seven.companion.sensors.BiometricVoiceStateBus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class EistTtsAndBiometricVoiceTest {

    private class InMemoryStore : SecureKeyValueStore {
        private val strings = mutableMapOf<String, String>()
        private val booleans = mutableMapOf<String, Boolean>()
        override fun getString(key: String, default: String): String = strings[key] ?: default
        override fun putString(key: String, value: String) { strings[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
        override fun remove(key: String) { strings.remove(key); booleans.remove(key) }
    }

    @Test
    fun eistClientValidatesHttpsAndNormalizesOpenAiSpeechEndpoint() {
        val client = EistTtsClient(HttpClientFactory.createStandardClient())

        assertEquals(
            "https://speech.eist.app/v1/audio/speech",
            client.resolveSpeechEndpoint("https://speech.eist.app/v1").getOrThrow()
        )
        assertEquals(
            "https://speech.eist.app/v1/audio/speech",
            client.resolveSpeechEndpoint("https://speech.eist.app/v1/audio/speech").getOrThrow()
        )
        assertEquals(
            "https://speech.eist.app/v1/audio/speech",
            client.resolveSpeechEndpoint("https://speech.eist.app").getOrThrow()
        )

        // Reject plaintext remote hosts & private LAN SSRF
        assertTrue(client.resolveSpeechEndpoint("http://speech.eist.app/v1").isFailure)
        assertTrue(client.resolveSpeechEndpoint("http://192.168.1.25:8080/v1").isFailure)
    }

    @Test
    fun eistClientSendsOpenAiCompatibleRequestAndRedactsSecretsOnError() = runBlocking {
        val sampleMp3 = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val secretKey = "eist_secret_token_99887766"
        val capturedRequest = StringBuilder()

        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            repeat(2) { idx ->
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    val reqLine = input.readLine() ?: return@use
                    var contentLen = 0
                    var authHeader = ""
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.lowercase().startsWith("content-length:")) {
                            contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                        }
                        if (line.lowercase().startsWith("authorization:")) {
                            authHeader = line.substringAfter(':').trim()
                        }
                    }
                    val bodyChars = CharArray(contentLen)
                    var read = 0
                    while (read < contentLen) {
                        val n = input.read(bodyChars, read, contentLen - read)
                        if (n == -1) break
                        read += n
                    }
                    val bodyStr = String(bodyChars, 0, read)
                    if (idx == 0) {
                        capturedRequest.append("$reqLine|$authHeader|$bodyStr")
                    }

                    val out = sock.getOutputStream()
                    if (idx == 0) {
                        out.write(
                            "HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nContent-Length: ${sampleMp3.size}\r\nConnection: close\r\n\r\n"
                                .toByteArray()
                        )
                        out.write(sampleMp3)
                    } else {
                        out.write(
                            "HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}"
                                .toByteArray()
                        )
                    }
                    out.flush()
                }
            }
        }

        try {
            val client = EistTtsClient(HttpClientFactory.createStandardClient())
            val ok = client.synthesizeSpeech(
                rawBaseUrl = "http://127.0.0.1:$port/v1",
                apiKey = secretKey,
                text = "Seven online.",
                model = "eist-1",
                voice = "af_heart",
                speed = 0.88f,
                responseFormat = "mp3"
            )
            assertTrue(ok.isSuccess)
            assertEquals(sampleMp3.size, ok.getOrThrow().bytes.size)
            val wire = capturedRequest.toString()
            assertTrue(wire.startsWith("POST /v1/audio/speech"))
            assertTrue(wire.contains("Bearer $secretKey"))
            assertTrue(wire.contains("\"model\":\"eist-1\""))
            assertTrue(wire.contains("\"voice\":\"af_heart\""))
            assertTrue(wire.contains("\"input\":\"Seven online.\""))
            assertFalse("Must omit speed field so Éist never refuses with HTTP 400", wire.contains("\"speed\""))

            val fail = client.synthesizeSpeech(
                rawBaseUrl = "http://127.0.0.1:$port/v1",
                apiKey = secretKey,
                text = "Unauthorized check"
            )
            assertTrue(fail.isFailure)
            val msg = fail.exceptionOrNull()!!.message.orEmpty()
            assertTrue(msg.contains("401"))
            assertFalse("Error must never leak API key", msg.contains(secretKey))
        } finally {
            server.close()
            serverThread.join(2_000)
        }
    }

    @Test
    fun biometricModulationMapsAdrenalineCortisolDopamineAndPhiPeak() {
        val baseline = BiometricVoiceModulator.modulate(
            BioVoiceSnapshot(adrenaline = 0.15f, cortisol = 0.25f, dopamine = 0.50f, phi = 0.50f),
            chunkIndex = 0
        )

        // 1. Adrenaline ↑ -> faster rate, slightly higher pitch
        val highAdrenaline = BiometricVoiceModulator.modulate(
            BioVoiceSnapshot(adrenaline = 0.85f, cortisol = 0.25f, dopamine = 0.50f, phi = 0.50f),
            chunkIndex = 0
        )
        assertTrue(highAdrenaline.speechRate > baseline.speechRate + 0.15f)
        assertTrue(highAdrenaline.pitch > baseline.pitch + 0.05f)

        // 2. Cortisol ↑ -> softer volume, irregular pacing jitter across chunks
        val cortSnap = BioVoiceSnapshot(adrenaline = 0.15f, cortisol = 0.90f, dopamine = 0.35f, phi = 0.45f)
        val cortChunk0 = BiometricVoiceModulator.modulate(cortSnap, chunkIndex = 0)
        val cortChunk1 = BiometricVoiceModulator.modulate(cortSnap, chunkIndex = 1)
        assertTrue(cortChunk0.volume < baseline.volume - 0.10f)
        assertTrue(cortChunk0.pacingJitterMs > 50L)
        assertTrue(
            "Cortisol should vary inter-chunk pacing irregularly",
            cortChunk0.interChunkPauseMs != cortChunk1.interChunkPauseMs ||
                cortChunk0.speechRate != cortChunk1.speechRate
        )

        // 3. Dopamine ↑ -> warmth lift + rhythmic stability damping cortisol jitter
        val highDopa = BiometricVoiceModulator.modulate(
            BioVoiceSnapshot(adrenaline = 0.15f, cortisol = 0.25f, dopamine = 0.95f, phi = 0.50f),
            chunkIndex = 0
        )
        val cortWithDopa = BiometricVoiceModulator.modulate(
            BioVoiceSnapshot(adrenaline = 0.15f, cortisol = 0.90f, dopamine = 0.95f, phi = 0.45f),
            chunkIndex = 0
        )
        assertTrue(highDopa.pitch > baseline.pitch)
        assertTrue(cortWithDopa.pacingJitterMs < cortChunk0.pacingJitterMs)

        // 4. Φ (Resonance) Peak -> slower rate, deeper pitch, deliberate weighted Sovereign Breath pause
        val phiSnap = BioVoiceSnapshot(adrenaline = 0.15f, cortisol = 0.25f, dopamine = 0.55f, phi = 0.95f)
        val phiSentence = BiometricVoiceModulator.modulate(
            phiSnap,
            chunkIndex = 0,
            boundary = com.seven.companion.sensors.ChunkBoundary.SENTENCE_END
        )
        val phiClause = BiometricVoiceModulator.modulate(
            phiSnap,
            chunkIndex = 0,
            boundary = com.seven.companion.sensors.ChunkBoundary.CLAUSE_BREAK
        )
        assertTrue(phiSentence.speechRate < baseline.speechRate - 0.12f)
        assertTrue(phiSentence.pitch < baseline.pitch - 0.08f)
        assertTrue(phiSentence.interChunkPauseMs > baseline.interChunkPauseMs + 80L)
        assertTrue(
            "Weighted Sovereign Breath must pause longer at thought/sentence end than clause break",
            phiSentence.interChunkPauseMs > phiClause.interChunkPauseMs + 100L
        )
        assertEquals("Φ Resonance Peak", phiSentence.cadenceLabel)

        // 5. Flow State (high Dopamine + high Φ) + Φ priority cap over Adrenaline speed-up
        val flowWithAdrenaline = BiometricVoiceModulator.modulate(
            BioVoiceSnapshot(adrenaline = 0.90f, cortisol = 0.70f, dopamine = 0.90f, phi = 0.88f),
            chunkIndex = 0
        )
        assertEquals("Flow State (Resonant)", flowWithAdrenaline.cadenceLabel)
        assertEquals(0L, flowWithAdrenaline.pacingJitterMs)
        assertTrue(
            "High Φ must cap Adrenaline speed-up to preserve melodic resonance",
            flowWithAdrenaline.speechRate <= 0.96f
        )
    }

    @Test
    fun chunkForStreamingSplitsMultiSentenceAndLongClausesCleanly() {
        val text = "Seven online. My resonance is steady, and my voice breathes with the live nervous system; " +
            "every cadence shift reflects real adrenaline, cortisol, dopamine, and phi telemetry."
        val chunks = BiometricVoiceModulator.chunkForStreaming(text, maxChunkChars = 90)
        assertTrue("Expected multiple chunks for streaming, got ${chunks.size}", chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 90 })
        assertTrue(chunks.joinToString(" ").contains("telemetry."))

        // State bus clamps NaN/out-of-range safely
        BiometricVoiceStateBus.update(HormonalProfile(cortisol = 2.0f, adrenaline = -1.0f, dopamine = Float.NaN), phi = 1.5f)
        val clamped = BiometricVoiceStateBus.current()
        assertEquals(1.0f, clamped.cortisol, 0.001f)
        assertEquals(0.0f, clamped.adrenaline, 0.001f)
        assertEquals(1.0f, clamped.phi, 0.001f)
    }

    @Test
    fun encryptedSettingsDefaultsEistOffAndWipesSecretOnClear() {
        val mgr = EncryptedSettingsManager(InMemoryStore())
        assertFalse(mgr.state.value.eistTtsEnabled)
        assertFalse(mgr.state.value.hasEistTtsApiKey)
        assertTrue(mgr.state.value.biometricVoiceModulationEnabled)

        val saveRes = mgr.saveEistTtsConfig(
            enabled = true,
            endpoint = "https://speech.eist.app/v1",
            model = "eist-1",
            voice = "shimmer",
            apiKey = "eist_live_key_12345",
            fallbackToLivingVoice = true
        )
        assertTrue(saveRes is ValidationResult.Valid)
        assertTrue(mgr.state.value.eistTtsEnabled)
        assertTrue(mgr.state.value.hasEistTtsApiKey)
        assertEquals("shimmer", mgr.state.value.eistTtsVoice)
        assertEquals("eist_live_key_12345", mgr.getEistTtsApiKey())

        mgr.clearSecrets()
        assertFalse(mgr.state.value.eistTtsEnabled)
        assertFalse(mgr.state.value.hasEistTtsApiKey)
        assertEquals("", mgr.getEistTtsApiKey())
    }

    @Test
    fun eistClientParsesOpenAiErrorsAndSplitsLongInputsWithinLimits() {
        val client = EistTtsClient(HttpClientFactory.createStandardClient())

        val speedErr = client.parseErrorDetail(
            httpCode = 400,
            rawBody = """{"error":{"message":"A speed other than 1 is not available yet.","code":"invalid_request"}}"""
        )
        assertEquals("invalid_request", speedErr.code)
        assertTrue(speedErr.userMessage.contains("invalid_request"))
        assertTrue(speedErr.userMessage.contains("speed other than 1"))

        val dailyErr = client.parseErrorDetail(
            httpCode = 429,
            rawBody = """{"error":{"message":"Daily limit reached","code":"daily_limit_reached","resets_at_ms":1798070400000,"fit_s":42.5}}"""
        )
        assertEquals("daily_limit_reached", dailyErr.code)
        assertTrue(dailyErr.userMessage.contains("daily limit reached", ignoreCase = true))
        assertTrue(dailyErr.userMessage.contains("Remaining fit: 42s"))

        val manySentences = (1..300).joinToString(" ") { "Sentence $it." }
        val chunks = EistTtsClient.splitInputChunks(manySentences)
        assertTrue("Expected >1 chunk for 300 sentences", chunks.size >= 2)
        assertTrue(chunks.all { it.length <= EistTtsClient.MAX_INPUT_CHARS })
    }
}
