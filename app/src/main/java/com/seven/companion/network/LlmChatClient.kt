package com.seven.companion.network

import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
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

data class LlmToolDefinition(
    val name: String,
    val description: String,
    val parametersSchema: Map<String, Any?>
)

data class LlmToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

enum class LlmAttachmentType {
    IMAGE,
    AUDIO,
    FILE
}

data class LlmAttachment(
    val type: LlmAttachmentType,
    val fileName: String,
    val mimeType: String,
    val base64Data: String,
    val audioFormat: String? = null
)

data class LlmTurnMessage(
    val role: String, // "system" | "user" | "assistant" | "tool"
    val content: String? = null,
    val imageBase64Jpeg: String? = null,
    val attachments: List<LlmAttachment> = emptyList(),
    val toolCallId: String? = null,
    val toolCalls: List<LlmToolCall> = emptyList()
)

data class LlmCompletionResponse(
    val content: String,
    val toolCalls: List<LlmToolCall> = emptyList()
)

interface LlmGateway {
    suspend fun complete(
        endpoint: String,
        model: String,
        apiKey: String,
        messages: List<LlmTurnMessage>,
        tools: List<LlmToolDefinition>
    ): Result<LlmCompletionResponse>
}

class OpenAiCompatibleLlmClient(
    private val httpClient: OkHttpClient,
    private val diagnosticLog: DiagnosticLog
) : LlmGateway {

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun complete(
        endpoint: String,
        model: String,
        apiKey: String,
        messages: List<LlmTurnMessage>,
        tools: List<LlmToolDefinition>
    ): Result<LlmCompletionResponse> = withContext(Dispatchers.IO) {
        val validUrl = EndpointValidator.validateEndpointUrl(endpoint)
        if (validUrl !is ValidationResult.Valid) {
            diagnosticLog.record(DiagnosticAction.LLM_REQUEST, false)
            return@withContext Result.failure(
                IllegalArgumentException((validUrl as ValidationResult.Invalid).reason)
            )
        }

        val serializedMessages = messages.map { msg ->
            buildMap<String, Any?> {
                put("role", msg.role)
                val hasMultimodal = msg.role == "user" &&
                    (msg.imageBase64Jpeg != null || msg.attachments.isNotEmpty())
                if (hasMultimodal) {
                    val parts = mutableListOf<Map<String, Any?>>()
                    if (!msg.content.isNullOrBlank()) {
                        parts += mapOf("type" to "text", "text" to msg.content)
                    }
                    if (msg.imageBase64Jpeg != null) {
                        parts += mapOf(
                            "type" to "image_url",
                            "image_url" to mapOf("url" to "data:image/jpeg;base64,${msg.imageBase64Jpeg}")
                        )
                    }
                    msg.attachments.forEach { attachment ->
                        when (attachment.type) {
                            LlmAttachmentType.IMAGE -> {
                                val mime = attachment.mimeType.ifBlank { "image/jpeg" }
                                parts += mapOf(
                                    "type" to "image_url",
                                    "image_url" to mapOf("url" to "data:$mime;base64,${attachment.base64Data}")
                                )
                            }
                            LlmAttachmentType.AUDIO -> {
                                val format = attachment.audioFormat?.takeIf { it.isNotBlank() } ?: "mp3"
                                parts += mapOf(
                                    "type" to "input_audio",
                                    "input_audio" to mapOf(
                                        "data" to attachment.base64Data,
                                        "format" to format
                                    )
                                )
                            }
                            LlmAttachmentType.FILE -> {
                                val mime = attachment.mimeType.ifBlank { "application/octet-stream" }
                                parts += mapOf(
                                    "type" to "file",
                                    "file" to mapOf(
                                        "filename" to attachment.fileName.ifBlank { "document" },
                                        "file_data" to "data:$mime;base64,${attachment.base64Data}"
                                    )
                                )
                            }
                        }
                    }
                    put("content", parts)
                } else if (msg.content != null) {
                    put("content", msg.content)
                } else if (msg.role == "assistant" && msg.toolCalls.isNotEmpty()) {
                    put("content", "")
                }
                if (msg.toolCallId != null) {
                    put("tool_call_id", msg.toolCallId)
                }
                if (msg.toolCalls.isNotEmpty()) {
                    put(
                        "tool_calls",
                        msg.toolCalls.map { tc ->
                            mapOf(
                                "id" to tc.id,
                                "type" to "function",
                                "function" to mapOf(
                                    "name" to tc.name,
                                    "arguments" to tc.argumentsJson
                                )
                            )
                        }
                    )
                }
            }
        }

        val payload = linkedMapOf<String, Any?>(
            "model" to model,
            "messages" to serializedMessages
        )
        if (tools.isNotEmpty()) {
            payload["tools"] = tools.map { t ->
                mapOf(
                    "type" to "function",
                    "function" to mapOf(
                        "name" to t.name,
                        "description" to t.description,
                        "parameters" to t.parametersSchema
                    )
                )
            }
            payload["tool_choice"] = "auto"
        }

        val reqBuilder = Request.Builder()
            .url(validUrl.normalized)
            .header("Accept", "application/json")
            .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))

        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        var requestLogged = false
        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                diagnosticLog.record(DiagnosticAction.LLM_REQUEST, true)
                requestLogged = true
                if (!response.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.LLM_RESPONSE, false)
                    val hasMedia = messages.any {
                        !it.imageBase64Jpeg.isNullOrBlank() || it.attachments.isNotEmpty()
                    }
                    val retryToolOrMedia = (response.code == 400 || response.code == 415 || response.code == 422) &&
                        (tools.isNotEmpty() || hasMedia)
                    val hint = if (hasMedia && (response.code == 400 || response.code == 415 || response.code == 422)) {
                        " (selected model may not support this media/attachment format)"
                    } else {
                        ""
                    }
                    return@withContext Result.failure(
                        LlmHttpException(
                            statusCode = response.code,
                            message = "LLM endpoint returned HTTP ${response.code}$hint.",
                            forceRetryable = retryToolOrMedia
                        )
                    )
                }
                val raw = response.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "LLM").orEmpty()
                val parsed = parseResponse(raw)
                if (parsed.content.isBlank() && parsed.toolCalls.isEmpty()) {
                    diagnosticLog.record(DiagnosticAction.LLM_RESPONSE, false)
                    return@withContext Result.failure(
                        IllegalStateException("Empty response from LLM endpoint.")
                    )
                }
                diagnosticLog.record(DiagnosticAction.LLM_RESPONSE, true)
                Result.success(parsed)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (!requestLogged) {
                diagnosticLog.record(DiagnosticAction.LLM_REQUEST, false)
            }
            diagnosticLog.record(DiagnosticAction.LLM_RESPONSE, false)
            Result.failure(e)
        }
    }

    private fun parseResponse(raw: String): LlmCompletionResponse {
        val root = mapAdapter.fromJson(raw)
            ?: throw IllegalStateException("Empty JSON response from LLM endpoint.")
        val choices = root["choices"] as? List<*>
        val first = choices?.firstOrNull() as? Map<*, *>
            ?: throw IllegalStateException("No choices returned by LLM endpoint.")
        val message = first["message"] as? Map<*, *>
            ?: throw IllegalStateException("Malformed choice message from LLM endpoint.")

        val content = when (val rawContent = message["content"]) {
            is String -> rawContent
            is List<*> -> rawContent.mapNotNull { part ->
                (part as? Map<*, *>)?.get("text")?.toString()
            }.joinToString("\n")
            else -> ""
        }

        val rawToolCalls = message["tool_calls"] as? List<*> ?: emptyList<Any>()
        val toolCalls = rawToolCalls.mapIndexedNotNull { idx, item ->
            val tc = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val fn = tc["function"] as? Map<*, *> ?: return@mapIndexedNotNull null
            val name = fn["name"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            val args = when (val a = fn["arguments"]) {
                is String -> a
                is Map<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    mapAdapter.toJson(a as Map<String, Any?>)
                }
                else -> "{}"
            }
            val id = tc["id"]?.toString()?.takeIf { it.isNotBlank() } ?: "call_$idx"
            LlmToolCall(id = id, name = name, argumentsJson = args)
        }

        return LlmCompletionResponse(content = content, toolCalls = toolCalls)
    }
}
