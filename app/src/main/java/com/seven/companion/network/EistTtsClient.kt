package com.seven.companion.network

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

data class EistAudioResult(
    val bytes: ByteArray,
    val format: String,
    val contentType: String
)

/**
 * OpenAI-compatible TTS client for the Éist Speech API (`POST https://speech.eist.app/v1/audio/speech`).
 *
 * Security & resource invariants:
 * - Strictly enforces `https://` or `http://127.0.0.1` via [EndpointValidator].
 * - Uses the app's redirect-disabled, non-logging [OkHttpClient].
 * - Never logs or leaks the Bearer API key in exceptions.
 * - Caps downloaded audio bytes at [MAX_AUDIO_BYTES].
 */
class EistTtsClient(
    private val httpClient: OkHttpClient
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun synthesizeSpeech(
        rawBaseUrl: String,
        apiKey: String,
        text: String,
        model: String = DEFAULT_MODEL,
        voice: String = DEFAULT_VOICE,
        speed: Float = 1.0f,
        responseFormat: String = DEFAULT_FORMAT
    ): Result<EistAudioResult> = withContext(Dispatchers.IO) {
        val speechUrl = resolveSpeechEndpoint(rawBaseUrl).getOrElse {
            return@withContext Result.failure(it)
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Éist API key is missing."))
        }
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("TTS text cannot be empty."))
        }

        val safeModel = model.trim().ifEmpty { DEFAULT_MODEL }
        val safeVoice = voice.trim().ifEmpty { DEFAULT_VOICE }
        val safeFormat = responseFormat.trim().lowercase().takeIf { it in ALLOWED_FORMATS } ?: DEFAULT_FORMAT
        val clampedSpeed = speed.coerceIn(0.25f, 4.0f)

        val payload = linkedMapOf<String, Any>(
            "model" to safeModel,
            "voice" to safeVoice,
            "input" to cleanText,
            "response_format" to safeFormat,
            "speed" to (kotlin.math.round(clampedSpeed * 100f) / 100.0)
        )
        val bodyJson = mapAdapter.toJson(payload)

        try {
            val req = Request.Builder()
                .url(speechUrl)
                .header("Authorization", "Bearer $cleanKey")
                .header("Content-Type", "application/json")
                .header("Accept", "audio/mpeg, audio/wav, audio/ogg, application/octet-stream")
                .post(bodyJson.toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val code = res.code
                    val msg = when (code) {
                        401, 403 -> "Éist authentication failed (HTTP $code). Check your API key."
                        429 -> "Éist rate limit reached (HTTP 429)."
                        else -> "Éist TTS HTTP $code."
                    }
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val stream = res.body?.byteStream()
                    ?: return@withContext Result.failure(IllegalStateException("Éist returned an empty body."))
                val bytes = readBoundedAudio(stream)
                if (bytes.isEmpty()) {
                    return@withContext Result.failure(IllegalStateException("Éist returned empty audio."))
                }
                val ct = res.header("Content-Type").orEmpty()
                Result.success(EistAudioResult(bytes = bytes, format = safeFormat, contentType = ct))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val safeReason = e.message?.take(160)?.replace(cleanKey, "[REDACTED]") ?: "Éist request failed."
            Result.failure(IllegalStateException(safeReason))
        }
    }

    internal fun resolveSpeechEndpoint(rawBaseUrl: String): Result<String> {
        val candidate = rawBaseUrl.trim().ifEmpty { DEFAULT_BASE_URL }
        val validated = when (val v = EndpointValidator.validateEndpointUrl(candidate)) {
            is ValidationResult.Valid -> v.normalized.trimEnd('/')
            is ValidationResult.Invalid -> return Result.failure(IllegalArgumentException(v.reason))
        }
        val speechUrl = when {
            validated.endsWith("/audio/speech", ignoreCase = true) -> validated
            validated.endsWith("/v1", ignoreCase = true) -> "$validated/audio/speech"
            else -> "$validated/v1/audio/speech"
        }
        return Result.success(speechUrl)
    }

    private fun readBoundedAudio(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > MAX_AUDIO_BYTES) {
                throw IllegalStateException("Éist audio exceeded ${MAX_AUDIO_BYTES / (1024 * 1024)} MiB limit.")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://speech.eist.app/v1"
        const val DEFAULT_MODEL = "eist-1"
        const val DEFAULT_VOICE = "nova"
        const val DEFAULT_FORMAT = "mp3"
        const val MAX_AUDIO_BYTES = 6 * 1024 * 1024
        val STANDARD_VOICES = listOf("alloy", "echo", "fable", "onyx", "nova", "shimmer")
        val ALLOWED_FORMATS = setOf("mp3", "wav", "opus", "pcm")
    }
}
