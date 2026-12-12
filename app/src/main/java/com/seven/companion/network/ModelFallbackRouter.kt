package com.seven.companion.network

import java.io.IOException

/**
 * HTTP error carrying the status code so [ModelFallbackRouter] can distinguish
 * retryable provider/credit/rate-limit errors (402, 404, 408, 429, 5xx) from
 * fatal authentication errors (401, 403).
 */
class LlmHttpException(
    val statusCode: Int,
    message: String,
    /** True when this status should walk the fallback chain (tool or vision rejection). */
    val forceRetryable: Boolean = false
) : IOException(message)

/**
 * Automatic model fallback router matching Seven's Google Gemma lineage chain.
 * Walks primary -> fallbacks in order on retryable errors (402/404/408/429/5xx/network/empty),
 * and stops immediately on authentication failures (401/403) or invalid arguments.
 */
object ModelFallbackRouter {

    const val DEFAULT_PRIMARY_MODEL: String = "google/gemma-4-31b-it:free"

    val DEFAULT_FALLBACK_LIST: List<String> = listOf(
        "google/gemma-4-26b-a4b-it:free",
        "google/gemma-4-31b-it",
        "nvidia/nemotron-3.5-super-vl:free"
    )

    val DEFAULT_FALLBACK_MODELS_TEXT: String = DEFAULT_FALLBACK_LIST.joinToString("\n")

    fun buildCandidateChain(primaryModel: String, fallbackModelsRaw: String): List<String> {
        val result = LinkedHashSet<String>()
        val primary = primaryModel.trim()
        if (primary.isNotEmpty()) {
            result += primary
        }
        fallbackModelsRaw
            .split('\n', ',', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { result += it }
        return result.toList()
    }

    fun isRetryableFailure(error: Throwable): Boolean {
        if (error is IllegalArgumentException) return false
        if (error is LlmHttpException) {
            if (error.forceRetryable) return true
            return when (error.statusCode) {
                401, 403 -> false
                402, 404, 408, 429 -> true
                in 500..599 -> true
                else -> false
            }
        }
        return error is IOException || error is IllegalStateException
    }

    suspend fun <T> executeWithFallback(
        candidates: List<String>,
        attempt: suspend (modelId: String) -> Result<T>
    ): Result<T> {
        if (candidates.isEmpty()) {
            return Result.failure(IllegalArgumentException("Model ID is not configured."))
        }
        var lastError: Throwable? = null
        for ((idx, modelId) in candidates.withIndex()) {
            val res = attempt(modelId)
            if (res.isSuccess) return res
            val err = res.exceptionOrNull() ?: IOException("LLM request failed.")
            lastError = err
            val hasNext = idx < candidates.lastIndex
            if (!hasNext || !isRetryableFailure(err)) {
                return Result.failure(err)
            }
        }
        return Result.failure(lastError ?: IOException("All fallback models failed."))
    }
}
