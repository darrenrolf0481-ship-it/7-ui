package com.seven.companion.network

import com.seven.companion.security.DiagnosticRedactor
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.InputStream

data class ElevenLabsVoiceOption(
    val voiceId: String,
    val name: String,
    val category: String = ""
) {
    val label: String
        get() = if (category.isNotBlank()) "$name ($category)" else name
}

/**
 * REST client for ElevenLabs Text-to-Speech API (`https://api.elevenlabs.io`).
 *
 * Security & resource invariants:
 * - Strictly validates base URL via [EndpointValidator] (https:// or http://127.0.0.1 for tests).
 * - Validates voice IDs against [VOICE_ID_REGEX] to prevent path injection.
 * - Uses the app's redirect-disabled, non-logging [OkHttpClient].
 * - Redacts secrets from any surfaced error message via [DiagnosticRedactor].
 * - Caps audio response payloads at [MAX_AUDIO_BYTES] to prevent unbounded memory allocation.
 */
class ElevenLabsTtsClient(
    private val httpClient: OkHttpClient,
    private val rawBaseUrl: String = DEFAULT_BASE_URL
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun listVoices(apiKey: String): Result<List<ElevenLabsVoiceOption>> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl(rawBaseUrl).getOrElse { return@withContext Result.failure(it) }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ElevenLabs API key is required."))
        }

        try {
            val req = Request.Builder()
                .url("$baseUrl/v1/voices")
                .header("xi-api-key", cleanKey)
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(req).execute().use { res ->
                val body = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "ElevenLabs voices").orEmpty()
                if (!res.isSuccessful) {
                    val detail = extractErrorMessage(body, cleanKey)
                    val hint = if (detail.contains("voices_read", ignoreCase = true)) {
                        " (Your key can still speak if you paste a Voice ID directly.)"
                    } else {
                        ""
                    }
                    return@withContext Result.failure(
                        IllegalStateException(
                            if (detail.isNotBlank()) "ElevenLabs HTTP ${res.code}: $detail$hint"
                            else "ElevenLabs voices HTTP ${res.code}"
                        )
                    )
                }
                Result.success(parseVoicesJson(body))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(sanitizeMessage(e.message, cleanKey, "ElevenLabs connection failed."), e))
        }
    }

    suspend fun synthesizeMp3(
        apiKey: String,
        voiceId: String,
        text: String,
        modelId: String = DEFAULT_MODEL_ID
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl(rawBaseUrl).getOrElse { return@withContext Result.failure(it) }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("ElevenLabs API key is required."))
        }
        val cleanVoiceId = validateVoiceId(voiceId).getOrElse {
            return@withContext Result.failure(it)
        }
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("TTS text cannot be empty."))
        }
        val cleanModel = modelId.trim().ifEmpty { DEFAULT_MODEL_ID }

        val payloadJson = mapAdapter.toJson(
            mapOf(
                "text" to cleanText,
                "model_id" to cleanModel
            )
        )

        try {
            val req = Request.Builder()
                .url("$baseUrl/v1/text-to-speech/$cleanVoiceId?output_format=$DEFAULT_OUTPUT_FORMAT")
                .header("xi-api-key", cleanKey)
                .header("Accept", "audio/mpeg")
                .post(payloadJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    val contentType = res.header("Content-Type")?.lowercase().orEmpty()
                    if (contentType.contains("json") || contentType.contains("text/")) {
                        val unexpected = runCatching {
                            res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "ElevenLabs response").orEmpty()
                        }.getOrDefault("")
                        val detail = extractErrorMessage(unexpected, cleanKey)
                        return@withContext Result.failure(
                            IllegalStateException(
                                if (detail.isNotBlank()) "ElevenLabs returned non-audio response: $detail"
                                else "ElevenLabs returned unexpected content type: $contentType"
                            )
                        )
                    }
                    val stream = res.body?.byteStream()
                        ?: return@withContext Result.failure(IllegalStateException("ElevenLabs returned an empty response."))
                    val bytes = readBoundedAudio(stream)
                    if (bytes.isEmpty()) {
                        return@withContext Result.failure(IllegalStateException("ElevenLabs returned empty audio."))
                    }
                    return@withContext Result.success(bytes)
                }

                val errBody = runCatching {
                    res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "ElevenLabs error").orEmpty()
                }.getOrDefault("")
                val detail = extractErrorMessage(errBody, cleanKey)
                Result.failure(
                    IllegalStateException(
                        if (detail.isNotBlank()) "ElevenLabs TTS HTTP ${res.code}: $detail"
                        else "ElevenLabs TTS HTTP ${res.code}"
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(sanitizeMessage(e.message, cleanKey, "ElevenLabs TTS failed."), e))
        }
    }

    private fun parseVoicesJson(raw: String): List<ElevenLabsVoiceOption> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val obj = runCatching { mapAdapter.fromJson(trimmed) }.getOrNull() ?: return emptyList()
        val voices = obj["voices"] as? List<*> ?: return emptyList()
        val result = mutableListOf<ElevenLabsVoiceOption>()
        for (item in voices) {
            val map = item as? Map<*, *> ?: continue
            val id = map["voice_id"]?.toString()?.trim().orEmpty()
            if (id.isEmpty() || !VOICE_ID_REGEX.matches(id)) continue
            val name = map["name"]?.toString()?.trim().orEmpty().ifEmpty { id }
            val category = map["category"]?.toString()?.trim().orEmpty()
            result.add(ElevenLabsVoiceOption(voiceId = id, name = name, category = category))
        }
        return result
    }

    private fun extractErrorMessage(body: String, apiKey: String): String {
        if (body.isBlank()) return ""
        val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull()
        val detail = parsed?.get("detail")
        val rawMsg = when (detail) {
            is String -> detail
            is Map<*, *> -> detail["message"]?.toString() ?: detail["status"]?.toString()
            else -> parsed?.get("message")?.toString()
        }.orEmpty()
        return sanitizeMessage(rawMsg, apiKey, "").take(180)
    }

    private fun sanitizeMessage(raw: String?, apiKey: String, fallback: String): String {
        var msg = raw?.trim().orEmpty()
        if (msg.isEmpty()) return fallback
        if (apiKey.isNotEmpty() && msg.contains(apiKey)) {
            msg = msg.replace(apiKey, "[REDACTED]")
        }
        return DiagnosticRedactor.redactSecrets(msg)
    }

    private fun resolveBaseUrl(url: String): Result<String> {
        return when (val v = EndpointValidator.validateEndpointUrl(url)) {
            is ValidationResult.Valid -> Result.success(v.normalized.trimEnd('/'))
            is ValidationResult.Invalid -> Result.failure(IllegalArgumentException(v.reason))
        }
    }

    private fun readBoundedAudio(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > MAX_AUDIO_BYTES) {
                throw IllegalStateException("ElevenLabs audio response exceeded maximum size (10 MB).")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.elevenlabs.io"
        const val DEFAULT_MODEL_ID = "eleven_multilingual_v2"
        const val DEFAULT_OUTPUT_FORMAT = "mp3_44100_128"
        const val MAX_AUDIO_BYTES: Long = 10L * 1024L * 1024L

        val VOICE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

        val PRESET_MODELS: List<Pair<String, String>> = listOf(
            "Multilingual v2" to "eleven_multilingual_v2",
            "Flash v2.5" to "eleven_flash_v2_5",
            "Turbo v2.5" to "eleven_turbo_v2_5"
        )

        fun validateVoiceId(raw: String): Result<String> {
            val clean = raw.trim()
            if (clean.isEmpty()) {
                return Result.failure(IllegalArgumentException("ElevenLabs Voice ID is required."))
            }
            if (!VOICE_ID_REGEX.matches(clean)) {
                return Result.failure(
                    IllegalArgumentException("Invalid ElevenLabs Voice ID (letters, digits, '_' or '-', max 64 chars).")
                )
            }
            return Result.success(clean)
        }
    }
}
