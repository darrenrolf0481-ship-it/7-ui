package com.seven.companion

import com.seven.companion.network.ElevenLabsTtsClient
import com.seven.companion.network.HttpClientFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ElevenLabsTtsClientTest {

    @Test
    fun rejectsInvalidInputsAndNonLoopbackCleartext() = runBlocking {
        val client = ElevenLabsTtsClient(HttpClientFactory.createStandardClient(), "http://192.168.1.5:8080")
        assertTrue(client.listVoices("sk_test_key").isFailure)

        val validClient = ElevenLabsTtsClient(HttpClientFactory.createStandardClient())
        assertTrue(validClient.listVoices("   ").isFailure)
        assertTrue(validClient.synthesizeMp3("sk_test_key", "", "Hello").isFailure)
        assertTrue(validClient.synthesizeMp3("sk_test_key", "../etc/passwd", "Hello").isFailure)
        assertTrue(validClient.synthesizeMp3("sk_test_key", "voice/id", "Hello").isFailure)
        assertTrue(validClient.synthesizeMp3("sk_test_key", "validVoice_1", "   ").isFailure)
        assertTrue(ElevenLabsTtsClient.validateVoiceId("21m00Tcm4TlvDq8ikWAM").isSuccess)
    }

    @Test
    fun listsVoicesSynthesizesMp3AndRedactsErrors() = runBlocking {
        val sampleMp3 = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x00, 0x00, 0x00)
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val seenHeaders = mutableListOf<String>()
        var seenSynthPath = ""
        var seenSynthBody = ""
        val apiKey = "sk_super_secret_elevenlabs_123456"

        val serverThread = thread(isDaemon = true) {
            repeat(5) {
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    val reqLine = input.readLine() ?: return@use
                    var contentLen = 0
                    var authHeader = ""
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.lowercase().startsWith("xi-api-key:")) {
                            authHeader = h.substringAfter(':').trim()
                            seenHeaders.add(authHeader)
                        }
                        if (h.lowercase().startsWith("content-length:")) {
                            contentLen = h.substringAfter(':').trim().toIntOrNull() ?: 0
                        }
                    }
                    var bodyRead = ""
                    if (contentLen > 0) {
                        val chars = CharArray(contentLen)
                        var read = 0
                        while (read < contentLen) {
                            val n = input.read(chars, read, contentLen - read)
                            if (n == -1) break
                            read += n
                        }
                        bodyRead = String(chars, 0, read)
                    }
                    val out = sock.getOutputStream()
                    when {
                        reqLine.startsWith("GET /v1/voices") && authHeader == "scoped_key" -> {
                            val errBody = """{"detail":{"status":"missing_permissions","message":"Missing voices_read permission"}}"""
                            val bytes = errBody.toByteArray()
                            out.write("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                        reqLine.startsWith("GET /v1/voices") -> {
                            val body = """{"voices":[{"voice_id":"voice_alpha_1","name":"Rachel","category":"premade"},{"voice_id":"../bad","name":"Bad","category":"custom"}]}"""
                            val bytes = body.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                        reqLine.startsWith("POST /v1/text-to-speech/voice_alpha_1") -> {
                            seenSynthPath = reqLine.substringAfter(' ').substringBefore(' ')
                            seenSynthBody = bodyRead
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nContent-Length: ${sampleMp3.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(sampleMp3)
                        }
                        reqLine.startsWith("POST /v1/text-to-speech/voice_err") -> {
                            val errBody = """{"detail":{"message":"Invalid key $apiKey"}}"""
                            val bytes = errBody.toByteArray()
                            out.write("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                        reqLine.startsWith("POST /v1/text-to-speech/voice_json") -> {
                            val jsonBody = """{"detail":{"message":"Unexpected proxy payload"}}"""
                            val bytes = jsonBody.toByteArray()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(bytes)
                        }
                    }
                    out.flush()
                }
            }
        }

        try {
            val client = ElevenLabsTtsClient(
                httpClient = HttpClientFactory.createStandardClient(),
                rawBaseUrl = "http://127.0.0.1:$port"
            )

            val voices = client.listVoices(apiKey).getOrThrow()
            assertEquals(1, voices.size)
            assertEquals("voice_alpha_1", voices.first().voiceId)
            assertEquals("Rachel (premade)", voices.first().label)

            val audio = client.synthesizeMp3(apiKey, "voice_alpha_1", "Hello Seven", "eleven_flash_v2_5").getOrThrow()
            assertArrayEquals(sampleMp3, audio)
            assertEquals("/v1/text-to-speech/voice_alpha_1?output_format=mp3_44100_128", seenSynthPath)
            assertTrue(seenSynthBody.contains("Hello Seven"))
            assertTrue(seenSynthBody.contains("eleven_flash_v2_5"))

            val err = client.synthesizeMp3(apiKey, "voice_err", "Hello Seven")
            assertTrue(err.isFailure)
            val errMsg = err.exceptionOrNull()?.message.orEmpty()
            assertTrue(errMsg.contains("401"))
            assertTrue(errMsg.contains("[REDACTED]"))
            assertFalse(errMsg.contains(apiKey))

            val scopedErr = client.listVoices("scoped_key")
            assertTrue(scopedErr.isFailure)
            assertTrue(scopedErr.exceptionOrNull()?.message.orEmpty().contains("paste a Voice ID directly"))

            val nonAudio = client.synthesizeMp3(apiKey, "voice_json", "Hello Seven")
            assertTrue(nonAudio.isFailure)
            assertTrue(nonAudio.exceptionOrNull()?.message.orEmpty().contains("non-audio"))

            assertEquals(listOf(apiKey, apiKey, apiKey, "scoped_key", apiKey), seenHeaders)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }
}
