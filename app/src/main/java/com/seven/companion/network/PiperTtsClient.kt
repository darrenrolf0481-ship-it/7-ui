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

data class PiperVoiceOption(
    val voiceKey: String,
    val label: String
)

data class PiperHealthStatus(
    val engine: String,
    val installedVoices: Int,
    val activeVoice: String
)

/**
 * REST client for a local or HTTPS Piper Neural TTS server (default `http://127.0.0.1:5000`).
 *
 * Security & resource invariants:
 * - Strictly enforces `https://` or `http://127.0.0.1` via [EndpointValidator].
 * - Uses the app's redirect-disabled, non-logging [OkHttpClient].
 * - Caps WAV response payloads at [MAX_WAV_BYTES] to prevent unbounded memory allocation.
 */
class PiperTtsClient(
    private val httpClient: OkHttpClient
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val listType = Types.newParameterizedType(List::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val listAdapter = moshi.adapter<List<Any?>>(listType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun checkHealth(rawBaseUrl: String): Result<PiperHealthStatus> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl(rawBaseUrl).getOrElse { return@withContext Result.failure(it) }
        try {
            val healthReq = Request.Builder()
                .url("$baseUrl/health")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(healthReq).execute().use { res ->
                if (res.isSuccessful) {
                    val body = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "Piper health").orEmpty()
                    val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull()
                    val engine = parsed?.stringOf("engine", "service", "name")
                        ?.ifBlank { "piper" } ?: "piper"
                    val installedVoices = parsed?.intOf(
                        "installed_voices",
                        "installedVoices",
                        "voices_count",
                        "voice_count"
                    ) ?: (parsed?.get("voices") as? Collection<*>)?.size
                        ?: (parsed?.get("voices") as? Map<*, *>)?.size
                        ?: 0
                    val activeVoice = parsed?.stringOf(
                        "active_voice",
                        "activeVoice",
                        "default_voice",
                        "defaultVoice",
                        "voice"
                    ).orEmpty()
                    return@withContext Result.success(
                        PiperHealthStatus(
                            engine = engine,
                            installedVoices = installedVoices.coerceAtLeast(0),
                            activeVoice = activeVoice
                        )
                    )
                }
                if (res.code != 404 && res.code != 405) {
                    return@withContext Result.failure(
                        IllegalStateException("Piper health HTTP ${res.code}")
                    )
                }
            }

            // Fallback for standard `python3 -m piper.http_server`, which exposes GET /voices
            val voices = fetchVoicesInternal(baseUrl).getOrElse { return@withContext Result.failure(it) }
            Result.success(
                PiperHealthStatus(
                    engine = "piper",
                    installedVoices = voices.size,
                    activeVoice = voices.firstOrNull()?.voiceKey.orEmpty()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listVoices(rawBaseUrl: String): Result<List<PiperVoiceOption>> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl(rawBaseUrl).getOrElse { return@withContext Result.failure(it) }
        fetchVoicesInternal(baseUrl)
    }

    suspend fun synthesizeWav(
        rawBaseUrl: String,
        text: String,
        voiceKey: String? = null,
        lengthScale: Float = 1.0f
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        val baseUrl = resolveBaseUrl(rawBaseUrl).getOrElse { return@withContext Result.failure(it) }
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("TTS text cannot be empty."))
        }

        val clampedScale = lengthScale.coerceIn(0.5f, 2.0f)
        val payload = buildMap<String, Any> {
            put("text", cleanText)
            put("length_scale", clampedScale)
            if (!voiceKey.isNullOrBlank()) {
                put("voice", voiceKey.trim())
            }
        }
        val payloadJson = mapAdapter.toJson(payload)

        try {
            // Try custom REST wrapper `/tts` first; fall back to standard Piper HTTP server root `/`
            val candidateUrls = listOf("$baseUrl/tts", "$baseUrl/")
            var lastHttpCode = -1
            for ((index, url) in candidateUrls.withIndex()) {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "audio/wav, application/octet-stream")
                    .post(payloadJson.toRequestBody(jsonMediaType))
                    .build()

                httpClient.newCall(req).execute().use { res ->
                    if (res.isSuccessful) {
                        val stream = res.body?.byteStream()
                            ?: return@withContext Result.failure(IllegalStateException("Piper returned an empty response."))
                        val bytes = readBoundedWav(stream)
                        if (bytes.isEmpty()) {
                            return@withContext Result.failure(IllegalStateException("Piper returned empty audio."))
                        }
                        return@withContext Result.success(bytes)
                    }
                    lastHttpCode = res.code
                    val canFallback = index == 0 && (res.code == 404 || res.code == 405)
                    if (!canFallback) {
                        return@withContext Result.failure(IllegalStateException("Piper TTS HTTP ${res.code}"))
                    }
                }
            }
            Result.failure(IllegalStateException("Piper TTS HTTP $lastHttpCode"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchVoicesInternal(baseUrl: String): Result<List<PiperVoiceOption>> {
        return try {
            val req = Request.Builder()
                .url("$baseUrl/voices")
                .header("Accept", "application/json")
                .get()
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return Result.failure(IllegalStateException("Piper voices HTTP ${res.code}"))
                }
                val raw = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "Piper voices").orEmpty().trim()
                if (raw.isEmpty()) return Result.success(emptyList())
                Result.success(parseVoicesJson(raw))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseVoicesJson(raw: String): List<PiperVoiceOption> {
        val options = linkedMapOf<String, PiperVoiceOption>()

        fun addVoice(key: String?, explicitLabel: String? = null) {
            val cleanKey = key?.trim().orEmpty()
            if (cleanKey.isEmpty()) return
            val label = explicitLabel?.trim()?.takeIf { it.isNotEmpty() } ?: formatVoiceLabel(cleanKey)
            options.putIfAbsent(cleanKey, PiperVoiceOption(voiceKey = cleanKey, label = label))
        }

        fun consumeCollection(items: List<*>) {
            for (item in items) {
                when (item) {
                    is String -> addVoice(item)
                    is Map<*, *> -> {
                        val key = item.stringOf("voiceKey", "voice_key", "key", "id", "voice", "name")
                        val label = item.stringOf("label", "display_name", "displayName", "name")
                        addVoice(key, label)
                    }
                }
            }
        }

        if (raw.startsWith("[")) {
            val arr = runCatching { listAdapter.fromJson(raw) }.getOrNull().orEmpty()
            consumeCollection(arr)
            return options.values.toList()
        }

        val obj = runCatching { mapAdapter.fromJson(raw) }.getOrNull() ?: return emptyList()
        val nestedVoices = obj["voices"]
        when (nestedVoices) {
            is List<*> -> consumeCollection(nestedVoices)
            is Map<*, *> -> {
                for ((k, v) in nestedVoices) {
                    val key = k?.toString()
                    val label = (v as? Map<*, *>)?.stringOf("label", "display_name", "name")
                    addVoice(key, label)
                }
            }
            else -> {
                // Standard `piper.http_server` returns `{ "<voice_key>": { ...metadata... }, ... }`
                for ((k, v) in obj) {
                    val meta = v as? Map<*, *>
                    val label = meta?.stringOf("label", "display_name", "name")
                    addVoice(k, label)
                }
            }
        }
        return options.values.toList()
    }

    private fun resolveBaseUrl(rawBaseUrl: String): Result<String> {
        return when (val v = EndpointValidator.validateEndpointUrl(rawBaseUrl)) {
            is ValidationResult.Valid -> Result.success(v.normalized.trimEnd('/'))
            is ValidationResult.Invalid -> Result.failure(IllegalArgumentException(v.reason))
        }
    }

    private fun readBoundedWav(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > MAX_WAV_BYTES) {
                throw IllegalStateException("Piper audio response exceeded maximum size (10 MB).")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun Map<*, *>.stringOf(vararg keys: String): String? {
        for (k in keys) {
            val value = this[k]?.toString()?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    private fun Map<*, *>.intOf(vararg keys: String): Int? {
        for (k in keys) {
            val raw = this[k] ?: continue
            when (raw) {
                is Number -> return raw.toInt()
                is String -> raw.trim().toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    companion object {
        const val MAX_WAV_BYTES: Long = 10L * 1024L * 1024L

        fun formatVoiceLabel(voiceKey: String): String {
            val parts = voiceKey.trim().split('-').filter { it.isNotEmpty() }
            if (parts.size >= 3) {
                val locale = parts[0]
                val speaker = parts.subList(1, parts.lastIndex).joinToString(" ")
                    .replace('_', ' ')
                    .replaceFirstChar { it.uppercase() }
                val quality = parts.last()
                return "$speaker ($quality · $locale)"
            }
            return voiceKey.trim()
        }
    }
}
