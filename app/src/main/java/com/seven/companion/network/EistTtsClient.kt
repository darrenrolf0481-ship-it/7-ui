package com.seven.companion.network

import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class EistAudioResult(
    val bytes: ByteArray,
    val format: String,
    val contentType: String
)

/**
 * OpenAI-compatible TTS client for the Éist Speech API (`POST https://speech.eist.app/v1/audio/speech`).
 *
 * API compliance & security invariants:
 * - Strictly enforces `https://` or `http://127.0.0.1` via [EndpointValidator].
 * - Omits `speed` from the JSON payload (Éist refuses any speed != 1 with HTTP 400 `invalid_request`).
 * - Uses long read/call timeouts (6 min / 10 min) for queued synthesis while preserving
 *   redirect-disabled, non-logging OkHttp configuration.
 * - Splits text exceeding 4,096 chars or 240 sentences at sentence boundaries sequentially.
 * - Parses OpenAI-shaped error bodies, honors `Retry-After` on transient 429/503, and stops
 *   immediately on `daily_limit_reached` with reset/fit details.
 * - Never logs or leaks the Bearer API key in exceptions.
 * - Caps downloaded audio bytes at [MAX_AUDIO_BYTES].
 */
class EistTtsClient(
    httpClient: OkHttpClient
) {
    private val eistHttpClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(6, TimeUnit.MINUTES)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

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
        @Suppress("UNUSED_PARAMETER") speed: Float = 1.0f,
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
        val requestedFormat = responseFormat.trim().lowercase().takeIf { it in ALLOWED_FORMATS } ?: DEFAULT_FORMAT
        val chunks = splitInputChunks(cleanText)
        // Only MP3 frames can be safely concatenated across multi-chunk synthesis.
        val safeFormat = if (chunks.size > 1 && requestedFormat != "mp3") "mp3" else requestedFormat

        val combined = ByteArrayOutputStream()
        var lastContentType = if (safeFormat == "mp3") "audio/mpeg" else "application/octet-stream"

        for ((index, chunkText) in chunks.withIndex()) {
            val pieceResult = synthesizeSingleChunk(
                speechUrl = speechUrl,
                cleanKey = cleanKey,
                text = chunkText,
                model = safeModel,
                voice = safeVoice,
                format = safeFormat,
                remainingBytes = (MAX_AUDIO_BYTES - combined.size()).coerceAtLeast(1)
            )
            if (pieceResult.isFailure) {
                // If earlier MP3 chunks already succeeded, return the finished audio rather than dropping them.
                if (index > 0 && combined.size() > 0) {
                    return@withContext Result.success(
                        EistAudioResult(
                            bytes = combined.toByteArray(),
                            format = safeFormat,
                            contentType = lastContentType
                        )
                    )
                }
                return@withContext Result.failure(pieceResult.exceptionOrNull()!!)
            }
            val piece = pieceResult.getOrThrow()
            combined.write(piece.bytes)
            if (piece.contentType.isNotBlank()) lastContentType = piece.contentType
        }

        val allBytes = combined.toByteArray()
        if (allBytes.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Éist returned empty audio."))
        }
        Result.success(EistAudioResult(bytes = allBytes, format = safeFormat, contentType = lastContentType))
    }

    private suspend fun synthesizeSingleChunk(
        speechUrl: String,
        cleanKey: String,
        text: String,
        model: String,
        voice: String,
        format: String,
        remainingBytes: Int
    ): Result<EistAudioResult> {
        // Deliberately omit `speed`: Éist refuses any value other than 1 with HTTP 400.
        // Biometric speech-rate modulation is applied locally during MediaPlayer playback.
        val payload = linkedMapOf<String, Any>(
            "model" to model,
            "voice" to voice,
            "input" to text,
            "response_format" to format
        )
        val bodyJson = mapAdapter.toJson(payload)

        var attempts = 0
        while (attempts < 2) {
            attempts++
            try {
                val req = Request.Builder()
                    .url(speechUrl)
                    .header("Authorization", "Bearer $cleanKey")
                    .header("Content-Type", "application/json")
                    .header("Accept", "audio/mpeg, audio/wav, audio/ogg, application/octet-stream")
                    .post(bodyJson.toRequestBody(jsonMediaType))
                    .build()

                eistHttpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val code = res.code
                        val rawError = runCatching { res.body?.string()?.take(2048).orEmpty() }.getOrDefault("")
                        val parsedErr = parseErrorDetail(code, rawError, cleanKey)
                        val isDailyLimit = parsedErr.code.equals("daily_limit_reached", ignoreCase = true)
                        if ((code == 429 || code == 503) && !isDailyLimit && attempts == 1) {
                            val retryAfterSec = res.header("Retry-After")?.trim()?.toLongOrNull()
                            if (retryAfterSec != null && retryAfterSec in 1L..MAX_RETRY_AFTER_SECONDS) {
                                delay(retryAfterSec * 1_000L)
                                return@use
                            }
                        }
                        return Result.failure(IllegalStateException(parsedErr.userMessage))
                    }
                    val stream = res.body?.byteStream()
                        ?: return Result.failure(IllegalStateException("Éist returned an empty body."))
                    val bytes = readBoundedAudio(stream, remainingBytes)
                    if (bytes.isEmpty()) {
                        return Result.failure(IllegalStateException("Éist returned empty audio."))
                    }
                    val ct = res.header("Content-Type").orEmpty()
                    return Result.success(EistAudioResult(bytes = bytes, format = format, contentType = ct))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val safeReason = e.message?.take(200)?.replace(cleanKey, "[REDACTED]") ?: "Éist request failed."
                return Result.failure(IllegalStateException(safeReason))
            }
        }
        return Result.failure(IllegalStateException("Éist TTS request failed after retry."))
    }

    internal data class ParsedEistError(
        val code: String,
        val userMessage: String
    )

    internal fun parseErrorDetail(
        httpCode: Int,
        rawBody: String,
        secretToRedact: String = ""
    ): ParsedEistError {
        val redacted = if (secretToRedact.isNotBlank()) rawBody.replace(secretToRedact, "[REDACTED]") else rawBody
        val parsedMap = runCatching {
            if (redacted.isBlank()) null else mapAdapter.fromJson(redacted)
        }.getOrNull()
        @Suppress("UNCHECKED_CAST")
        val errObj = parsedMap?.get("error") as? Map<String, Any?>
        val errCode = errObj?.get("code")?.toString()?.trim().orEmpty()
        val errMsg = errObj?.get("message")?.toString()?.trim().orEmpty()
        val resetsAtMs = (errObj?.get("resets_at_ms") as? Number)?.toLong()
            ?: (parsedMap?.get("resets_at_ms") as? Number)?.toLong()
        val fitS = (errObj?.get("fit_s") as? Number)?.toDouble()
            ?: (parsedMap?.get("fit_s") as? Number)?.toDouble()

        val message = when {
            errCode.equals("daily_limit_reached", ignoreCase = true) -> {
                val resetPart = resetsAtMs?.let { ms ->
                    val formatted = DateTimeFormatter.ofPattern("HH:mm z")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(ms))
                    " Resets at $formatted."
                }.orEmpty()
                val fitPart = fitS?.let { sec ->
                    " Remaining fit: ${sec.toInt()}s."
                }.orEmpty()
                "Éist daily limit reached.$resetPart$fitPart".trim()
            }
            httpCode == 401 || httpCode == 403 || errCode.equals("invalid_api_key", ignoreCase = true) -> {
                "Éist authentication failed (HTTP $httpCode). Check your API key."
            }
            errMsg.isNotBlank() -> {
                val tag = if (errCode.isNotBlank()) " [$errCode]" else ""
                "Éist HTTP $httpCode$tag: ${errMsg.take(180)}"
            }
            httpCode == 429 -> "Éist rate limit reached (HTTP 429)."
            else -> "Éist TTS HTTP $httpCode."
        }
        return ParsedEistError(
            code = errCode,
            userMessage = if (secretToRedact.isNotBlank()) message.replace(secretToRedact, "[REDACTED]") else message
        )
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

    private fun readBoundedAudio(input: InputStream, maxBytes: Int = MAX_AUDIO_BYTES): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException("Éist audio exceeded ${MAX_AUDIO_BYTES / (1024 * 1024)} MiB limit.")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://speech.eist.app/v1"
        const val DEFAULT_MODEL = "eist-1"
        const val DEFAULT_VOICE = "af_heart"
        const val DEFAULT_FORMAT = "mp3"
        const val MAX_INPUT_CHARS = 4_096
        const val MAX_INPUT_SENTENCES = 240
        const val MAX_RETRY_AFTER_SECONDS = 15L
        const val MAX_AUDIO_BYTES = 12 * 1024 * 1024
        val STANDARD_VOICES = listOf(
            "af_heart",
            "af_nova",
            "af_bella",
            "af_sarah",
            "af_sky",
            "bf_emma",
            "am_michael",
            "bm_george"
        )
        val ALLOWED_FORMATS = setOf("mp3", "wav", "opus", "pcm")

        private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?])\\s+")

        /**
         * Splits text at sentence boundaries so each request stays within Éist's
         * 4,096-character and 240-sentence per-request limits.
         */
        fun splitInputChunks(
            text: String,
            maxChars: Int = MAX_INPUT_CHARS,
            maxSentences: Int = MAX_INPUT_SENTENCES
        ): List<String> {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return emptyList()
            val sentences = trimmed.split(SENTENCE_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
            if (trimmed.length <= maxChars && sentences.size <= maxSentences) {
                return listOf(trimmed)
            }
            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            var sentenceCount = 0

            fun flushCurrent() {
                if (current.isNotEmpty()) {
                    chunks += current.toString().trim()
                    current.setLength(0)
                    sentenceCount = 0
                }
            }

            for (rawSentence in sentences) {
                if (rawSentence.length > maxChars) {
                    flushCurrent()
                    var pos = 0
                    while (pos < rawSentence.length) {
                        val end = (pos + maxChars).coerceAtMost(rawSentence.length)
                        val cut = if (end < rawSentence.length) {
                            rawSentence.lastIndexOf(' ', end).takeIf { it > pos + maxChars / 2 } ?: end
                        } else {
                            end
                        }
                        chunks += rawSentence.substring(pos, cut).trim()
                        pos = cut
                    }
                    continue
                }
                val sepLen = if (current.isEmpty()) 0 else 1
                if (current.isNotEmpty() && (current.length + sepLen + rawSentence.length > maxChars || sentenceCount >= maxSentences)) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(rawSentence)
                sentenceCount++
            }
            flushCurrent()
            return chunks.filter { it.isNotEmpty() }
        }
    }
}
