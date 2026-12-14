package com.seven.companion

import com.seven.companion.network.HttpClientFactory
import com.seven.companion.network.PiperTtsClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class PiperTtsClientTest {

    @Test
    fun rejectsCleartextNonLoopbackEndpointsAndFormatsVoiceLabels() = runBlocking {
        val client = PiperTtsClient(HttpClientFactory.createStandardClient())
        assertTrue(client.checkHealth("http://192.168.1.5:5000").isFailure)
        assertTrue(client.checkHealth("http://localhost:5000").isFailure)
        assertTrue(client.synthesizeWav("http://127.0.0.1:5000", "   ").isFailure)

        assertEquals("Lessac (medium · en_US)", PiperTtsClient.formatVoiceLabel("en_US-lessac-medium"))
        assertEquals("custom_voice", PiperTtsClient.formatVoiceLabel("custom_voice"))
    }

    @Test
    fun communicatesWithLoopbackPiperServerContract() = runBlocking {
        val sampleWav = ByteArray(64).apply {
            "RIFF".toByteArray().copyInto(this, 0)
            "WAVE".toByteArray().copyInto(this, 8)
        }
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = thread(isDaemon = true) {
            repeat(3) {
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    val reqLine = input.readLine() ?: return@use
                    var contentLen = 0
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.lowercase().startsWith("content-length:")) {
                            contentLen = h.substringAfter(':').trim().toIntOrNull() ?: 0
                        }
                    }
                    if (contentLen > 0) {
                        val chars = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val n = input.read(chars, read, contentLen - read)
                            if (n == -1) break
                            read += n
                        }
                    }
                    val out = sock.getOutputStream()
                    when {
                        reqLine.startsWith("GET /health") -> {
                            val body = """{"status":"ok","engine":"piper-android","active_voice":"en_US-lessac-medium","installed_voices":1}"""
                            val bytes = body.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                        reqLine.startsWith("GET /voices") -> {
                            val body = """[{"voice_key":"en_US-lessac-medium","name":"lessac","language":"en_US","quality":"medium"}]"""
                            val bytes = body.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                        reqLine.startsWith("POST /tts") -> {
                            val header = ByteArrayOutputStream().apply {
                                write("HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nContent-Length: ${sampleWav.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            }.toByteArray()
                            out.write(header)
                            out.write(sampleWav)
                        }
                    }
                    out.flush()
                }
            }
        }

        try {
            val client = PiperTtsClient(HttpClientFactory.createStandardClient())
            val baseUrl = "http://127.0.0.1:$port"

            val health = client.checkHealth(baseUrl).getOrThrow()
            assertEquals("piper-android", health.engine)
            assertEquals("en_US-lessac-medium", health.activeVoice)
            assertEquals(1, health.installedVoices)

            val voices = client.listVoices(baseUrl).getOrThrow()
            assertEquals(1, voices.size)
            assertEquals("en_US-lessac-medium", voices.first().voiceKey)

            val wav = client.synthesizeWav(baseUrl, "Hello Seven", "en_US-lessac-medium", 1.0f).getOrThrow()
            assertEquals(sampleWav.size, wav.size)
            assertEquals("RIFF", String(wav, 0, 4))
            assertEquals("WAVE", String(wav, 8, 4))
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }
}
