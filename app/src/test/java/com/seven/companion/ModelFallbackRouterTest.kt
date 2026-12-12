package com.seven.companion

import com.seven.companion.network.LlmHttpException
import com.seven.companion.network.ModelFallbackRouter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ModelFallbackRouterTest {

    @Test
    fun defaultChainStaysInSevenGoogleGemmaLineageWithZeroSharedMamaModels() {
        val chain = ModelFallbackRouter.buildCandidateChain(
            primaryModel = ModelFallbackRouter.DEFAULT_PRIMARY_MODEL,
            fallbackModelsRaw = ModelFallbackRouter.DEFAULT_FALLBACK_MODELS_TEXT
        )

        assertEquals(
            listOf(
                "google/gemma-4-31b-it:free",
                "google/gemma-4-26b-a4b-it:free",
                "google/gemma-4-31b-it",
                "nvidia/nemotron-3.5-super-vl:free"
            ),
            chain
        )
        assertTrue(chain.none { it.contains("muse", ignoreCase = true) || it.startsWith("meta/") })
    }

    @Test
    fun buildCandidateChainDeduplicatesAndPreservesPrimaryFirstOrder() {
        val chain = ModelFallbackRouter.buildCandidateChain(
            primaryModel = " google/gemma-4-31b-it:free ",
            fallbackModelsRaw = "google/gemma-4-26b-a4b-it:free, google/gemma-4-31b-it:free\n\ngoogle/gemma-4-31b-it; nvidia/nemotron-3.5-super-vl:free"
        )

        assertEquals(
            listOf(
                "google/gemma-4-31b-it:free",
                "google/gemma-4-26b-a4b-it:free",
                "google/gemma-4-31b-it",
                "nvidia/nemotron-3.5-super-vl:free"
            ),
            chain
        )
    }

    @Test
    fun fallsBackAcrossRetryableErrorsUntilModelSucceeds() = runTest {
        val candidates = listOf("m1", "m2", "m3", "m4", "m5")
        val attempted = mutableListOf<String>()

        val result = ModelFallbackRouter.executeWithFallback(candidates) { model ->
            attempted += model
            when (model) {
                "m1" -> Result.failure(LlmHttpException(429, "Rate limited"))
                "m2" -> Result.failure(LlmHttpException(402, "Insufficient credits"))
                "m3" -> Result.failure(LlmHttpException(503, "Upstream unavailable"))
                "m4" -> Result.failure(IOException("Timeout"))
                else -> Result.success("Reply from $model")
            }
        }

        assertTrue(result.isSuccess)
        assertEquals("Reply from m5", result.getOrNull())
        assertEquals(candidates, attempted)
    }

    @Test
    fun stopsImmediatelyOnAuthFailureWithoutTryingFallbacks() = runTest {
        val attempted401 = mutableListOf<String>()
        val res401 = ModelFallbackRouter.executeWithFallback(listOf("m1", "m2")) { model ->
            attempted401 += model
            Result.failure<String>(LlmHttpException(401, "Invalid API key"))
        }
        assertTrue(res401.isFailure)
        assertEquals(listOf("m1"), attempted401)
        assertFalse(ModelFallbackRouter.isRetryableFailure(LlmHttpException(401, "Unauthorized")))

        val attempted403 = mutableListOf<String>()
        val res403 = ModelFallbackRouter.executeWithFallback(listOf("m1", "m2")) { model ->
            attempted403 += model
            Result.failure<String>(LlmHttpException(403, "Forbidden"))
        }
        assertTrue(res403.isFailure)
        assertEquals(listOf("m1"), attempted403)
        assertFalse(ModelFallbackRouter.isRetryableFailure(LlmHttpException(403, "Forbidden")))
    }

    @Test
    fun retriesToolOrVisionRejectionAndEmptyReplies() = runTest {
        assertTrue(ModelFallbackRouter.isRetryableFailure(LlmHttpException(400, "tools rejected", forceRetryable = true)))
        assertFalse(ModelFallbackRouter.isRetryableFailure(LlmHttpException(400, "bad payload")))

        val attempted = mutableListOf<String>()
        val result = ModelFallbackRouter.executeWithFallback(listOf("text-model", "vision-model")) { model ->
            attempted += model
            if (model == "text-model") {
                Result.failure(IllegalStateException("Empty response from LLM endpoint."))
            } else {
                Result.success("seen")
            }
        }
        assertTrue(result.isSuccess)
        assertEquals(listOf("text-model", "vision-model"), attempted)
    }

    @Test
    fun stopsImmediatelyOnInvalidArgumentError() = runTest {
        val attempted = mutableListOf<String>()
        val res = ModelFallbackRouter.executeWithFallback(listOf("m1", "m2")) { model ->
            attempted += model
            Result.failure<String>(IllegalArgumentException("Invalid endpoint URL"))
        }
        assertTrue(res.isFailure)
        assertEquals(listOf("m1"), attempted)
    }
}
