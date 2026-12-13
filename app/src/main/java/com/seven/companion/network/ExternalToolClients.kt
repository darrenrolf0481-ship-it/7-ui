package com.seven.companion.network

import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

class ExternalToolClients(
    private val httpClient: OkHttpClient,
    private val settings: EncryptedSettingsManager,
    private val diagnosticLog: DiagnosticLog
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val listType = Types.newParameterizedType(List::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val listAdapter = moshi.adapter<List<Any?>>(listType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /**
     * Switch-gated Perplexity Web Search (`https://api.perplexity.ai/chat/completions`).
     */
    suspend fun perplexitySearch(query: String): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.perplexityEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
            return@withContext Result.failure(IllegalStateException("Perplexity tool is switched OFF."))
        }
        val apiKey = settings.getPerplexityApiKey()
        if (apiKey.isBlank()) {
            diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
            return@withContext Result.failure(IllegalStateException("Perplexity API key is not configured."))
        }

        try {
            val payload = mapOf(
                "model" to snap.perplexityModel.ifBlank { "sonar" },
                "messages" to listOf(
                    mapOf("role" to "system", "content" to "Be concise and factual."),
                    mapOf("role" to "user", "content" to query.take(2000))
                )
            )
            val req = Request.Builder()
                .url("https://api.perplexity.ai/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
                    return@withContext Result.failure(IllegalStateException("Perplexity HTTP ${res.code}"))
                }
                val body = res.body?.string().orEmpty()
                val parsed = mapAdapter.fromJson(body)
                val choices = parsed?.get("choices") as? List<*>
                val first = choices?.firstOrNull() as? Map<*, *>
                val message = first?.get("message") as? Map<*, *>
                val content = message?.get("content")?.toString().orEmpty()
                diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, true)
                Result.success(content.ifBlank { "No result returned." })
            }
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
            Result.failure(e)
        }
    }

    /**
     * Switch-gated Read-Only GitHub (`https://api.github.com`): listFiles only.
     */
    suspend fun githubListFiles(repoArg: String?, pathArg: String?): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.githubEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalStateException("GitHub tool is switched OFF."))
        }
        val repo = (repoArg?.takeIf { it.isNotBlank() } ?: snap.githubDefaultRepo).trim()
        if (repo.isBlank() || !EndpointValidator.isValidGithubRepo(repo)) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalArgumentException("Valid owner/repo is required."))
        }
        val cleanPath = normalizeRepoPath(pathArg ?: "")
        if (cleanPath == null) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalArgumentException("Repository path cannot contain . or .. segments."))
        }
        val encodedPath = cleanPath.split('/').filter { it.isNotEmpty() }
            .joinToString("/") { URLEncoder.encode(it, StandardCharsets.UTF_8.name()) }
        val url = if (encodedPath.isEmpty()) {
            "https://api.github.com/repos/$repo/contents"
        } else {
            "https://api.github.com/repos/$repo/contents/$encodedPath"
        }

        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
            val pat = settings.getGithubPat()
            if (pat.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $pat")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
                    return@withContext Result.failure(IllegalStateException("GitHub HTTP ${res.code}"))
                }
                val raw = res.body?.string().orEmpty()
                val items = listAdapter.fromJson(raw).orEmpty()
                val summary = items.take(80).mapNotNull { entry ->
                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                    val type = map["type"]?.toString() ?: "file"
                    val path = map["path"]?.toString() ?: return@mapNotNull null
                    "[$type] $path"
                }.joinToString("\n")
                diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, true)
                Result.success(summary.ifBlank { "Directory empty." })
            }
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            Result.failure(e)
        }
    }

    /**
     * Switch-gated Read-Only GitHub (`https://api.github.com`): getFile only.
     */
    suspend fun githubGetFile(repoArg: String?, pathArg: String): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.githubEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalStateException("GitHub tool is switched OFF."))
        }
        val repo = (repoArg?.takeIf { it.isNotBlank() } ?: snap.githubDefaultRepo).trim()
        if (repo.isBlank() || !EndpointValidator.isValidGithubRepo(repo)) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalArgumentException("Valid owner/repo is required."))
        }
        val cleanPath = normalizeRepoPath(pathArg)
        if (cleanPath == null) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalArgumentException("Repository path cannot contain . or .. segments."))
        }
        if (cleanPath.isBlank()) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            return@withContext Result.failure(IllegalArgumentException("File path is required."))
        }
        val encodedPath = cleanPath.split('/').filter { it.isNotEmpty() }
            .joinToString("/") { URLEncoder.encode(it, StandardCharsets.UTF_8.name()) }
        val url = "https://api.github.com/repos/$repo/contents/$encodedPath"

        try {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
            val pat = settings.getGithubPat()
            if (pat.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $pat")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
                    return@withContext Result.failure(IllegalStateException("GitHub HTTP ${res.code}"))
                }
                val raw = res.body?.string().orEmpty()
                val obj = mapAdapter.fromJson(raw)
                val encoding = obj?.get("encoding")?.toString()
                val contentB64 = obj?.get("content")?.toString().orEmpty()
                val decoded = if (encoding == "base64" && contentB64.isNotBlank()) {
                    val cleanB64 = contentB64.replace("\n", "").replace("\r", "")
                    String(Base64.getDecoder().decode(cleanB64), StandardCharsets.UTF_8)
                } else {
                    raw
                }
                diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, true)
                Result.success(decoded.take(12_000))
            }
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
            Result.failure(e)
        }
    }

    /**
     * Switch-gated HTTP JSON-RPC MCP client (`tools/list` and `tools/call` only; HTTPS or 127.0.0.1 only).
     */
    suspend fun mcpListTools(): Result<String> = executeMcpRpc(
        method = "tools/list",
        params = emptyMap(),
        action = DiagnosticAction.TOOL_MCP_LIST
    )

    suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): Result<String> = executeMcpRpc(
        method = "tools/call",
        params = mapOf("name" to name, "arguments" to arguments),
        action = DiagnosticAction.TOOL_MCP_CALL
    )

    private suspend fun executeMcpRpc(
        method: String,
        params: Map<String, Any?>,
        action: DiagnosticAction
    ): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.mcpEnabled) {
            diagnosticLog.record(action, false)
            return@withContext Result.failure(IllegalStateException("MCP client is switched OFF."))
        }
        val urlValidation = EndpointValidator.validateEndpointUrl(snap.mcpEndpointUrl)
        if (urlValidation !is ValidationResult.Valid) {
            diagnosticLog.record(action, false)
            return@withContext Result.failure(IllegalArgumentException("Invalid MCP endpoint URL."))
        }

        try {
            val rpcBody = mapOf(
                "jsonrpc" to "2.0",
                "id" to System.currentTimeMillis(),
                "method" to method,
                "params" to params
            )
            val reqBuilder = Request.Builder()
                .url(urlValidation.normalized)
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(rpcBody).toRequestBody(jsonMediaType))

            val token = settings.getMcpAuthToken()
            if (token.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(action, false)
                    return@withContext Result.failure(IllegalStateException("MCP HTTP ${res.code}"))
                }
                val text = res.body?.string().orEmpty().take(12_000)
                diagnosticLog.record(action, true)
                Result.success(text)
            }
        } catch (e: Exception) {
            diagnosticLog.record(action, false)
            Result.failure(e)
        }
    }

    private fun normalizeRepoPath(raw: String): String? {
        val parts = raw.trim().trim('/').split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        return parts.joinToString("/")
    }
}
