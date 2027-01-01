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
import java.io.IOException
import java.net.URI

/**
 * Normalizes OpenAI-compatible and OmniRoute base/endpoint URLs into concrete
 * `/chat/completions` and `/models` URLs while preserving the app's strict
 * [EndpointValidator] rules (`https://` or `http://127.0.0.1` loopback only).
 */
object OpenAiEndpointResolver {

    val OMNIROUTE_ROUTING_PRESETS: List<String> = listOf(
        "auto",
        "auto/fast",
        "auto/cheap"
    )

    private const val CHAT_COMPLETIONS_SUFFIX = "/chat/completions"
    private const val MODELS_SUFFIX = "/models"
    private const val V1_SUFFIX = "/v1"

    fun normalizeChatCompletionsUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val rawPath = uri.rawPath?.trimEnd('/').orEmpty()
        val normalizedPath = when {
            rawPath.endsWith(CHAT_COMPLETIONS_SUFFIX, ignoreCase = true) -> rawPath
            rawPath.endsWith(V1_SUFFIX, ignoreCase = true) -> "$rawPath$CHAT_COMPLETIONS_SUFFIX"
            rawPath.isEmpty() -> "$V1_SUFFIX$CHAT_COMPLETIONS_SUFFIX"
            else -> "$rawPath$V1_SUFFIX$CHAT_COMPLETIONS_SUFFIX"
        }
        return rebuildUrl(uri, normalizedPath)
    }

    fun deriveModelsUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
        val rawPath = uri.rawPath?.trimEnd('/').orEmpty()
        val modelsPath = when {
            rawPath.endsWith(MODELS_SUFFIX, ignoreCase = true) -> rawPath
            rawPath.endsWith(CHAT_COMPLETIONS_SUFFIX, ignoreCase = true) ->
                rawPath.dropLast(CHAT_COMPLETIONS_SUFFIX.length) + MODELS_SUFFIX
            rawPath.endsWith(V1_SUFFIX, ignoreCase = true) -> "$rawPath$MODELS_SUFFIX"
            rawPath.isEmpty() -> "$V1_SUFFIX$MODELS_SUFFIX"
            else -> "$rawPath$V1_SUFFIX$MODELS_SUFFIX"
        }
        return rebuildUrl(uri, modelsPath)
    }

    fun isLoopbackHttpEndpoint(endpoint: String): Boolean = try {
        val uri = URI(endpoint.trim())
        uri.scheme?.equals("http", ignoreCase = true) == true && uri.host == "127.0.0.1"
    } catch (_: Exception) {
        false
    }

    fun displayHost(endpoint: String): String = try {
        val uri = URI(endpoint.trim())
        val host = uri.host ?: return endpoint.trim()
        if (uri.port != -1) "$host:${uri.port}" else host
    } catch (_: Exception) {
        endpoint.trim()
    }

    private fun rebuildUrl(uri: URI, path: String): String {
        val scheme = uri.scheme ?: return uri.toString()
        val authority = uri.rawAuthority ?: return uri.toString()
        val queryPart = uri.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
        return "$scheme://$authority$path$queryPart"
    }
}

data class OmniRouteModelsResult(
    val models: List<String>,
    val modelsUrl: String,
    val httpCode: Int
)

data class EndpointConnectivityResult(
    val endpointUrl: String,
    val requestedModel: String,
    val resolvedModel: String?,
    val httpCode: Int,
    val latencyMs: Long
)

/**
 * Lightweight client for testing connectivity and discovering active models/combos
 * from OmniRoute (`GET http://127.0.0.1:20128/v1/models` or `https://.../v1/models`)
 * and any other OpenAI-compatible `/v1/models` endpoint.
 *
 * - Strictly validates the target URL via [EndpointValidator] before sending any request.
 * - Sends `Authorization: Bearer <key>` only when an API key is provided (supports keyless local OmniRoute).
 * - Bounds response reading to [MAX_API_RESPONSE_BYTES] and never logs keys or bodies.
 */
class OmniRouteClient(
    private val httpClient: OkHttpClient
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    suspend fun listModels(
        endpointOrBaseUrl: String,
        apiKey: String
    ): Result<OmniRouteModelsResult> = withContext(Dispatchers.IO) {
        val modelsUrl = OpenAiEndpointResolver.deriveModelsUrl(endpointOrBaseUrl)
        val valid = EndpointValidator.validateEndpointUrl(modelsUrl)
        if (valid !is ValidationResult.Valid) {
            val reason = (valid as ValidationResult.Invalid).reason
            return@withContext Result.failure(IllegalArgumentException(reason))
        }

        val reqBuilder = Request.Builder()
            .url(valid.normalized)
            .header("Accept", "application/json")
            .get()

        val trimmedKey = apiKey.trim()
        if (trimmedKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $trimmedKey")
        }

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val message = when (response.code) {
                        401, 403 -> "Authentication failed (HTTP ${response.code}). Check the API key."
                        404 -> "Models endpoint not found (HTTP 404) at ${valid.normalized}."
                        else -> "Models endpoint returned HTTP ${response.code}."
                    }
                    return@withContext Result.failure(LlmHttpException(response.code, message))
                }
                val raw = response.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "OmniRoute").orEmpty()
                val parsed = parseModelIds(raw)
                if (parsed.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Connected, but no models were returned by /models.")
                    )
                }
                Result.success(
                    OmniRouteModelsResult(
                        models = parsed,
                        modelsUrl = valid.normalized,
                        httpCode = response.code
                    )
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val wrapped = if (e is IOException || e is IllegalStateException) {
                e
            } else {
                IOException("Failed to reach models endpoint: ${e.message ?: e.javaClass.simpleName}", e)
            }
            Result.failure(wrapped)
        }
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Verifies end-to-end OpenAI-compatible chat-completions connectivity (URL, TLS, auth, and model).
     * Sends a minimal `POST /chat/completions` probe with `max_tokens = 8` and retries once without
     * `max_tokens` if the endpoint rejects that parameter (e.g. reasoning models).
     */
    suspend fun verifyConnectivity(
        endpointOrBaseUrl: String,
        model: String,
        apiKey: String
    ): Result<EndpointConnectivityResult> = withContext(Dispatchers.IO) {
        val chatUrl = OpenAiEndpointResolver.normalizeChatCompletionsUrl(endpointOrBaseUrl)
        val valid = EndpointValidator.validateEndpointUrl(chatUrl)
        if (valid !is ValidationResult.Valid) {
            return@withContext Result.failure(
                IllegalArgumentException((valid as ValidationResult.Invalid).reason)
            )
        }
        val trimmedModel = model.trim()
        if (trimmedModel.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a Model ID before verifying."))
        }
        val trimmedKey = apiKey.trim()

        suspend fun sendProbe(includeMaxTokens: Boolean): Pair<Int, String> {
            val payload = linkedMapOf<String, Any?>(
                "model" to trimmedModel,
                "messages" to listOf(mapOf("role" to "user", "content" to "Reply with OK."))
            )
            if (includeMaxTokens) {
                payload["max_tokens"] = 8
            }
            val reqBuilder = Request.Builder()
                .url(valid.normalized)
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
            if (trimmedKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $trimmedKey")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val raw = response.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "EndpointVerify").orEmpty()
                return response.code to raw
            }
        }

        val startNanos = System.nanoTime()
        try {
            var (code, raw) = sendProbe(includeMaxTokens = true)
            if (code == 400 && isMaxTokensParamError(raw)) {
                val retry = sendProbe(includeMaxTokens = false)
                code = retry.first
                raw = retry.second
            }
            val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)

            if (code !in 200..299) {
                val message = when (code) {
                    401, 403 -> "Auth failed (HTTP $code). Check your API key."
                    402 -> "Reachable, but insufficient credits/quota (HTTP 402)."
                    404 -> "Endpoint or model not found (HTTP 404). Check URL and Model ID."
                    429 -> "Reachable, but rate-limited (HTTP 429)."
                    in 500..599 -> "Server error (HTTP $code) from endpoint."
                    else -> "Endpoint returned HTTP $code."
                }
                return@withContext Result.failure(LlmHttpException(code, message))
            }

            val root = runCatching { mapAdapter.fromJson(raw) }.getOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException("Endpoint responded (HTTP $code), but returned invalid JSON.")
                )
            val choices = root["choices"] as? List<*>
            if (choices.isNullOrEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Endpoint responded (HTTP $code), but returned no choices.")
                )
            }
            val resolvedModel = (root["model"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            Result.success(
                EndpointConnectivityResult(
                    endpointUrl = valid.normalized,
                    requestedModel = trimmedModel,
                    resolvedModel = resolvedModel,
                    httpCode = code,
                    latencyMs = latencyMs
                )
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val wrapped = if (e is IOException || e is IllegalStateException) {
                e
            } else {
                IOException("Failed to verify endpoint: ${e.message ?: e.javaClass.simpleName}", e)
            }
            Result.failure(wrapped)
        }
    }

    private fun isMaxTokensParamError(rawBody: String): Boolean {
        val lower = rawBody.lowercase()
        return lower.contains("max_tokens") || lower.contains("max_completion_tokens")
    }

    internal fun parseModelIds(rawJson: String): List<String> {
        val root = mapAdapter.fromJson(rawJson)
            ?: throw IllegalStateException("Empty JSON response from models endpoint.")
        val data = root["data"] as? List<*> ?: return emptyList()
        val ids = LinkedHashSet<String>()
        for (item in data) {
            val id = (item as? Map<*, *>)?.get("id")?.toString()?.trim().orEmpty()
            if (id.isNotEmpty()) {
                ids += id
            }
        }
        val autoOrder = OpenAiEndpointResolver.OMNIROUTE_ROUTING_PRESETS
        val pinned = autoOrder.filter { it in ids }
        val rest = ids.filterNot { it in autoOrder }.sorted()
        return (pinned + rest).take(MAX_DISCOVERED_MODELS)
    }

    companion object {
        const val MAX_DISCOVERED_MODELS = 200
    }
}
