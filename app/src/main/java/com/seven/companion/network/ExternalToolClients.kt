package com.seven.companion.network

import com.seven.companion.security.AppSettingsSnapshot
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.DiagnosticRedactor
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.seven.companion.security.WebSearchProvider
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
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

class ExternalToolClients(
    private val httpClient: OkHttpClient,
    private val settings: EncryptedSettingsManager,
    private val diagnosticLog: DiagnosticLog
) {
    internal fun newGithubReview(version: () -> String): GitHubReviewSession =
        SevenGitHubReview(settings, version)

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val listType = Types.newParameterizedType(List::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val listAdapter = moshi.adapter<List<Any?>>(listType)
    private val anyAdapter = moshi.adapter(Any::class.java)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val noRedirectClient: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val contextRecallClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()

    /**
     * Switch-gated Supermemory v5 search (`https://api.supermemory.ai/ns/{namespace}/search`).
     * Pre-configured for Seven's `sage-7` namespace (`searchMode = "memories"`, `threshold = 0.6`,
     * `rerank = "order"`, `rewriteQuery = false`).
     */
    suspend fun supermemorySearch(query: String, limit: Int = 5): Result<String> =
        executeSupermemorySearch(query = query, limit = limit, client = httpClient, emptyFallback = "No matching memories found in Supermemory.")

    /**
     * Short-timeout fail-soft Supermemory v5 recall for automatic system-prompt injection
     * when both Supermemory and Memory Vault context are enabled.
     */
    suspend fun supermemoryRecallForContext(query: String, limit: Int = 5): Result<String> =
        executeSupermemorySearch(query = query, limit = limit, client = contextRecallClient, emptyFallback = "")

    internal suspend fun scopedSearch(ns: String, query: String) =
        executeSupermemorySearch(query, 5, httpClient, "", ns)

    private suspend fun executeSupermemorySearch(
        query: String,
        limit: Int,
        client: OkHttpClient,
        emptyFallback: String,
        namespace: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.supermemoryEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            return@withContext Result.failure(IllegalStateException("Supermemory is switched OFF."))
        }
        val apiKey = settings.getSupermemoryApiKey().trim()
        if (apiKey.isBlank()) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            return@withContext Result.failure(IllegalStateException("Supermemory API key is not configured."))
        }
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            return@withContext Result.failure(IllegalArgumentException("Supermemory query cannot be empty."))
        }
        val nsCheck = EndpointValidator.validateSupermemoryNamespace(namespace ?: snap.supermemoryNamespace)
        if (nsCheck !is ValidationResult.Valid) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            return@withContext Result.failure(IllegalArgumentException("Invalid Supermemory namespace."))
        }
        val url = buildSupermemorySearchUrl(nsCheck.normalized)
        if (!EndpointValidator.isValidSupermemoryUrl(url)) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            return@withContext Result.failure(IllegalArgumentException("Invalid Supermemory endpoint."))
        }

        try {
            val payload = mapOf(
                "query" to trimmedQuery.take(1000),
                "limit" to limit.coerceIn(1, 15),
                "searchMode" to if (namespace == null) "memories" else "chunks",
                "threshold" to if (namespace == null) 0.6 else 0.0,
                "rerank" to "order",
                "rewriteQuery" to false
            )
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
                    return@withContext Result.failure(IllegalStateException("Supermemory HTTP ${res.code}"))
                }
                val raw = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                val root = sharedMapAdapter.fromJson(raw)
                val rows = ((root?.get("data") as? Map<*, *>) ?: root)?.get("results") as? List<*>
                val hits = parseSupermemoryResults(raw)
                if (rows == null || (rows.isNotEmpty() && hits.isEmpty())) {
                    diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
                    return@withContext Result.failure(IllegalStateException("Unexpected Supermemory search response."))
                }
                diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, true)
                if (hits.isEmpty()) {
                    Result.success(emptyFallback)
                } else {
                    val formatted = hits.joinToString("\n") { (text, score) ->
                        val scoreTag = score?.let { "[${String.format(Locale.US, "%.2f", it)}] " } ?: ""
                        "- $scoreTag${text.take(600)}"
                    }
                    Result.success(formatted)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SEARCH, false)
            val safeMsg = DiagnosticRedactor.redactSecrets(e.message ?: "Supermemory search failed.")
            Result.failure(IllegalStateException(safeMsg))
        }
    }

    /**
     * Switch-gated Supermemory v5 save (`https://api.supermemory.ai/ns/{namespace}/document`).
     * Uses `dreaming = "instant"` matching Seven's supermemory_sync.py.
     */
    suspend fun supermemorySave(content: String, namespace: String? = null): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.supermemoryEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            return@withContext Result.failure(IllegalStateException("Supermemory is switched OFF."))
        }
        val apiKey = settings.getSupermemoryApiKey().trim()
        if (apiKey.isBlank()) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            return@withContext Result.failure(IllegalStateException("Supermemory API key is not configured."))
        }
        val trimmedContent = content.trim()
        if (trimmedContent.isEmpty()) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            return@withContext Result.failure(IllegalArgumentException("Memory content cannot be empty."))
        }
        val nsCheck = EndpointValidator.validateSupermemoryNamespace(namespace ?: snap.supermemoryNamespace)
        if (nsCheck !is ValidationResult.Valid) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            return@withContext Result.failure(IllegalArgumentException("Invalid Supermemory namespace."))
        }
        val url = buildSupermemoryDocumentUrl(nsCheck.normalized)
        if (!EndpointValidator.isValidSupermemoryUrl(url)) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            return@withContext Result.failure(IllegalArgumentException("Invalid Supermemory endpoint."))
        }

        try {
            val payload = mapOf(
                "content" to trimmedContent.take(7500),
                "metadata" to mapOf("source" to "seven-apk"),
                "dreaming" to "instant"
            )
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
                    return@withContext Result.failure(IllegalStateException("Supermemory HTTP ${res.code}"))
                }
                diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, true)
                Result.success("Saved memory to Supermemory (${nsCheck.normalized}).")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.TOOL_SUPERMEMORY_SAVE, false)
            val safeMsg = DiagnosticRedactor.redactSecrets(e.message ?: "Supermemory save failed.")
            Result.failure(IllegalStateException(safeMsg))
        }
    }

    /**
     * Switch-gated multi-provider Web Search:
     * - [WebSearchProvider.FREE_WEB]: Direct public HTTPS page fetch + DuckDuckGo search (no API key).
     * - [WebSearchProvider.OPENROUTER_SONAR]: OpenRouter Chat Completions (`perplexity/sonar`).
     * - [WebSearchProvider.PERPLEXITY_SEARCH]: Perplexity Search API (`https://api.perplexity.ai/search`).
     * - [WebSearchProvider.PERPLEXITY_AGENT]: Perplexity Agent API (`https://api.perplexity.ai/v1/responses`).
     */
    suspend fun perplexitySearch(query: String): Result<String> = withContext(Dispatchers.IO) {
        val snap = settings.state.value
        if (!snap.perplexityEnabled) {
            diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
            return@withContext Result.failure(IllegalStateException("Web search tool is switched OFF."))
        }
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) {
            diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, false)
            return@withContext Result.failure(IllegalArgumentException("Search query cannot be empty."))
        }

        val result = when (snap.webSearchProvider) {
            WebSearchProvider.FREE_WEB -> runFreeWebSearch(trimmedQuery)
            WebSearchProvider.OPENROUTER_SONAR -> runOpenRouterSearch(trimmedQuery, snap.perplexityModel)
            WebSearchProvider.PERPLEXITY_SEARCH -> runPerplexitySearchApi(trimmedQuery)
            WebSearchProvider.PERPLEXITY_AGENT -> runPerplexityAgentApi(trimmedQuery, snap.perplexityModel)
        }
        diagnosticLog.record(DiagnosticAction.TOOL_PERPLEXITY, result.isSuccess)
        result
    }

    private fun resolveOpenRouterSearchKey(): String = resolveOpenRouterSearchKey(
        searchKey = settings.getPerplexityApiKey().trim(),
        llmKey = settings.getLlmApiKey().trim(),
        llmEndpoint = settings.state.value.llmEndpoint
    )

    private fun runPerplexityAgentApi(query: String, modelOrEffort: String): Result<String> {
        val apiKey = settings.getPerplexityApiKey().trim()
        if (apiKey.isBlank()) {
            return Result.failure(IllegalStateException("Perplexity API key is not configured."))
        }
        return try {
            val payload = buildPerplexityPayload(
                query = query.take(2000),
                modelOrEffort = modelOrEffort.ifBlank { "fast" }
            )
            val req = Request.Builder()
                .url(AppSettingsSnapshot.PERPLEXITY_AGENT_ENDPOINT)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            noRedirectClient.newCall(req).execute().use { res ->
                val body = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                if (!res.isSuccessful) {
                    val detail = extractPerplexityError(body)
                    val msg = if (detail.isNullOrBlank()) "Perplexity Agent HTTP ${res.code}" else "Perplexity Agent error: $detail"
                    return Result.failure(IllegalStateException(msg))
                }
                val content = parsePerplexityResponse(body)
                Result.success(content.ifBlank { "No result returned." })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun runPerplexitySearchApi(query: String): Result<String> {
        val apiKey = settings.getPerplexityApiKey().trim()
        if (apiKey.isBlank()) {
            return Result.failure(IllegalStateException("Perplexity API key is not configured."))
        }
        return try {
            val payload = mapOf(
                "query" to query.take(2000),
                "max_results" to 6
            )
            val req = Request.Builder()
                .url(AppSettingsSnapshot.PERPLEXITY_SEARCH_ENDPOINT)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            noRedirectClient.newCall(req).execute().use { res ->
                val body = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                if (!res.isSuccessful) {
                    val detail = extractPerplexityError(body)
                    val msg = if (detail.isNullOrBlank()) "Perplexity Search API HTTP ${res.code}" else "Perplexity Search API error: $detail"
                    return Result.failure(IllegalStateException(msg))
                }
                val formatted = parsePerplexitySearchApiResponse(body)
                if (formatted.isBlank()) Result.failure(IllegalStateException("Perplexity Search API returned no results."))
                else Result.success(formatted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun runOpenRouterSearch(query: String, modelOrEffort: String): Result<String> {
        val apiKey = resolveOpenRouterSearchKey()
        if (apiKey.isBlank()) {
            return Result.failure(
                IllegalStateException(
                    "OpenRouter API key is not configured (set an sk-or- Web Search override key, or use an OpenRouter LLM endpoint with an sk-or- LLM key)."
                )
            )
        }
        return try {
            val payload = mapOf(
                "model" to resolveOpenRouterSearchModel(modelOrEffort),
                "messages" to listOf(
                    mapOf("role" to "system", "content" to "Be concise, factual, and cite sources when answering web search or URL lookups."),
                    mapOf("role" to "user", "content" to query.take(2000))
                )
            )
            val req = Request.Builder()
                .url(AppSettingsSnapshot.OPENROUTER_CHAT_ENDPOINT)
                .header("Authorization", "Bearer $apiKey")
                .header("Accept", "application/json")
                .header("HTTP-Referer", "https://github.com")
                .header("X-Title", "Seven Companion")
                .post(mapAdapter.toJson(payload).toRequestBody(jsonMediaType))
                .build()

            noRedirectClient.newCall(req).execute().use { res ->
                val body = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                if (!res.isSuccessful) {
                    val detail = extractPerplexityError(body)
                    val msg = if (detail.isNullOrBlank()) "OpenRouter web search HTTP ${res.code}" else "OpenRouter web search error: $detail"
                    return Result.failure(IllegalStateException(msg))
                }
                val formatted = parseOpenRouterSearchResponse(body)
                if (formatted.isBlank()) Result.failure(IllegalStateException("OpenRouter web search returned an empty response."))
                else Result.success(formatted)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun runFreeWebSearch(query: String): Result<String> {
        val urls = extractHttpsUrls(query)
        val sections = mutableListOf<String>()
        val citations = LinkedHashSet<String>()
        var fetchedSubstantialPage = false
        var lastUrlError: String? = null

        val primaryUrl = urls.firstOrNull()
        if (primaryUrl != null) {
            fetchPublicWebPage(primaryUrl).fold(
                onSuccess = { (finalUrl, formattedText, bodyLen) ->
                    citations += finalUrl
                    sections += formattedText
                    if (bodyLen >= 350) fetchedSubstantialPage = true
                },
                onFailure = { err -> lastUrlError = err.message }
            )
        }

        if (primaryUrl == null || !fetchedSubstantialPage) {
            val ddgQuery = if (primaryUrl != null) buildSearchQueryFromUrl(primaryUrl, query) else query
            val hits = queryDuckDuckGo(ddgQuery)
            if (hits.isNotEmpty()) {
                val formattedSearch = buildString {
                    if (sections.isNotEmpty()) appendLine("Related web search results:")
                    hits.take(6).forEachIndexed { idx, (title, url, snippet) ->
                        appendLine("${idx + 1}. $title")
                        if (snippet.isNotBlank()) appendLine("   $snippet")
                        if (url.isNotBlank()) {
                            appendLine("   $url")
                            citations += url
                        }
                    }
                }.trim()
                if (formattedSearch.isNotEmpty()) sections += formattedSearch
            }
        }

        if (sections.isEmpty()) {
            return Result.failure(IllegalStateException(lastUrlError?.takeIf { it.isNotBlank() } ?: "No results returned from Free Web search."))
        }

        val combined = buildString {
            append(sections.joinToString("\n\n").take(8000))
            val topCitations = citations.take(6)
            if (topCitations.isNotEmpty()) {
                appendLine()
                appendLine()
                appendLine("Sources:")
                topCitations.forEachIndexed { idx, url -> appendLine("[${idx + 1}] $url") }
            }
        }.trim()
        return Result.success(combined)
    }

    private fun fetchPublicWebPage(rawUrl: String): Result<Triple<String, String, Int>> {
        var currentUrl = rawUrl
        for (hop in 0..3) {
            val validation = EndpointValidator.validatePublicWebUrl(currentUrl)
            if (validation !is ValidationResult.Valid) {
                return Result.failure(IllegalArgumentException((validation as ValidationResult.Invalid).reason))
            }
            val host = URI(validation.normalized).host.orEmpty()
            if (!isPublicResolvableHost(host)) {
                return Result.failure(IllegalArgumentException("Blocked non-public destination host."))
            }
            val req = Request.Builder()
                .url(validation.normalized)
                .header("User-Agent", FREE_WEB_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            try {
                noRedirectClient.newCall(req).execute().use { res ->
                    if (res.code in 300..399) {
                        val location = res.header("Location")?.trim().orEmpty()
                        if (location.isEmpty() || hop == 3) {
                            return Result.failure(IllegalStateException("Too many redirects fetching page."))
                        }
                        currentUrl = runCatching { URI(validation.normalized).resolve(location).toString() }.getOrNull()
                            ?: return Result.failure(IllegalStateException("Invalid redirect target."))
                        return@use
                    }
                    val html = String(readLimitedBytes(res.body, MAX_HTML_BYTES), StandardCharsets.UTF_8)
                    if (!res.isSuccessful) {
                        return Result.failure(IllegalStateException("Direct page fetch returned HTTP ${res.code}."))
                    }
                    val parsed = parseHtmlPage(html, validation.normalized)
                        ?: return Result.failure(IllegalStateException("Page returned no readable text."))
                    return Result.success(parsed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(IllegalStateException("Failed to fetch public web page: ${e.message ?: "network error"}"))
            }
        }
        return Result.failure(IllegalStateException("Failed to fetch public web page."))
    }

    private fun isPublicResolvableHost(host: String): Boolean {
        if (EndpointValidator.isPrivateOrLocalHost(host)) return false
        return try {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.none { addr ->
                addr.isLoopbackAddress ||
                    addr.isAnyLocalAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isSiteLocalAddress ||
                    addr.isMulticastAddress
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readLimitedBytes(body: okhttp3.ResponseBody?, maxBytes: Int): ByteArray {
        val stream = body?.byteStream() ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var remaining = maxBytes
        stream.use { input ->
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read <= 0) break
                out.write(buf, 0, read)
                remaining -= read
            }
        }
        return out.toByteArray()
    }

    private fun queryDuckDuckGo(query: String): List<Triple<String, String, String>> {
        val encoded = URLEncoder.encode(query.take(300), "UTF-8")
        val htmlHits = fetchTextFromAllowedHost("https://html.duckduckgo.com/html/?q=$encoded", "html.duckduckgo.com")
            ?.let { parseDuckDuckGoHtml(it) }.orEmpty()
        if (htmlHits.isNotEmpty()) return htmlHits

        val liteHits = fetchTextFromAllowedHost("https://lite.duckduckgo.com/lite/?q=$encoded", "lite.duckduckgo.com")
            ?.let { parseDuckDuckGoLite(it) }.orEmpty()
        if (liteHits.isNotEmpty()) return liteHits

        return fetchTextFromAllowedHost(
            "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1",
            "api.duckduckgo.com"
        )?.let { parseDuckDuckGoInstantAnswer(it) }.orEmpty()
    }

    private fun fetchTextFromAllowedHost(url: String, expectedHost: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.host?.lowercase() != expectedHost) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", FREE_WEB_USER_AGENT)
            .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
            .build()
        return try {
            noRedirectClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                String(readLimitedBytes(res.body, MAX_HTML_BYTES), StandardCharsets.UTF_8)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseHtmlPage(html: String, url: String): Triple<String, String, Int>? {
        if (html.isBlank()) return null
        val title = decodeHtmlEntities(
            extractMetaContent(html, "property", "og:title")
                ?: TITLE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
        ).trim()
        val description = decodeHtmlEntities(
            extractMetaContent(html, "property", "og:description")
                ?: extractMetaContent(html, "name", "description")
                ?: ""
        ).trim()
        val (ldHeadline, ldDesc, ldBody) = extractJsonLdArticleText(html)
        val container = ARTICLE_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?.takeIf { stripHtmlToText(it).length >= 200 }
            ?: MAIN_REGEX.find(html)?.groupValues?.getOrNull(1)
                ?.takeIf { stripHtmlToText(it).length >= 200 }
            ?: BODY_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: html
        val bodyText = stripHtmlToText(container)
        val bestBody = when {
            ldBody.length > bodyText.length -> ldBody
            ldBody.isNotBlank() && bodyText.length < 300 -> ldBody
            else -> bodyText
        }
        val effectiveTitle = title.ifBlank { ldHeadline }
        val effectiveDesc = description.ifBlank { ldDesc }
        if (effectiveTitle.isBlank() && effectiveDesc.isBlank() && bestBody.isBlank()) return null
        val formatted = buildString {
            if (effectiveTitle.isNotBlank()) appendLine("Title: $effectiveTitle")
            appendLine("URL: $url")
            if (effectiveDesc.isNotBlank()) appendLine("Summary: $effectiveDesc")
            if (bestBody.isNotBlank()) {
                appendLine()
                append(bestBody.take(5500))
            }
        }.trim()
        return Triple(url, formatted, bestBody.length)
    }

    private fun extractJsonLdArticleText(html: String): Triple<String, String, String> {
        var headline = ""
        var description = ""
        var articleBody = ""
        JSON_LD_REGEX.findAll(html).forEach { match ->
            val rawJson = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (rawJson.isEmpty()) return@forEach
            val parsed = runCatching { anyAdapter.fromJson(rawJson) }.getOrNull() ?: return@forEach
            collectJsonMaps(parsed).forEach { node ->
                if (headline.isBlank()) headline = (node["headline"] as? String ?: node["name"] as? String).orEmpty().trim()
                if (description.isBlank()) description = (node["description"] as? String).orEmpty().trim()
                val body = (node["articleBody"] as? String ?: node["text"] as? String).orEmpty().trim()
                if (body.length > articleBody.length) articleBody = body
            }
        }
        return Triple(decodeHtmlEntities(headline), decodeHtmlEntities(description), decodeHtmlEntities(articleBody))
    }

    private fun collectJsonMaps(node: Any?): List<Map<*, *>> {
        val result = mutableListOf<Map<*, *>>()
        when (node) {
            is Map<*, *> -> {
                result += node
                node["@graph"]?.let { result += collectJsonMaps(it) }
                node["mainEntity"]?.let { result += collectJsonMaps(it) }
            }
            is List<*> -> node.forEach { result += collectJsonMaps(it) }
        }
        return result
    }

    internal fun parseDuckDuckGoHtml(html: String): List<Triple<String, String, String>> {
        if (html.isBlank()) return emptyList()
        val links = extractAnchorMatches(html, classContains = "result__a")
        val snippets = DDG_HTML_SNIPPET_REGEX.findAll(html).toList()
        val hits = mutableListOf<Triple<String, String, String>>()
        links.forEachIndexed { idx, (rawHref, innerHtml) ->
            val url = unwrapDuckDuckGoUrl(decodeHtmlEntities(rawHref))
            val title = stripHtmlToText(innerHtml)
            val snippetMatch = snippets.getOrNull(idx)
            val rawSnippet = snippetMatch?.groupValues?.getOrNull(1).orEmpty()
                .ifBlank { snippetMatch?.groupValues?.getOrNull(2).orEmpty() }
            val snippet = stripHtmlToText(rawSnippet)
            if (title.isNotBlank() && url.startsWith("http")) {
                hits += Triple(title, url, snippet)
            }
        }
        return hits
    }

    internal fun parseDuckDuckGoLite(html: String): List<Triple<String, String, String>> {
        if (html.isBlank()) return emptyList()
        val links = extractAnchorMatches(html, classContains = "result-link")
        val snippets = DDG_LITE_SNIPPET_REGEX.findAll(html).toList()
        val hits = mutableListOf<Triple<String, String, String>>()
        links.forEachIndexed { idx, (rawHref, innerHtml) ->
            val url = unwrapDuckDuckGoUrl(decodeHtmlEntities(rawHref))
            val title = stripHtmlToText(innerHtml)
            val snippet = snippets.getOrNull(idx)?.groupValues?.getOrNull(1)?.let { stripHtmlToText(it) }.orEmpty()
            if (title.isNotBlank() && url.startsWith("http")) {
                hits += Triple(title, url, snippet)
            }
        }
        return hits
    }

    private fun extractAnchorMatches(html: String, classContains: String): List<Pair<String, String>> {
        val matches = mutableListOf<Pair<String, String>>()
        ANCHOR_TAG_REGEX.findAll(html).forEach { m ->
            val attrs = m.groupValues[1]
            val classVal = ATTR_CLASS_REGEX.find(attrs)?.let {
                it.groupValues[1].ifEmpty { it.groupValues[2] }
            }.orEmpty()
            if (!classVal.contains(classContains, ignoreCase = true)) return@forEach
            val hrefVal = ATTR_HREF_REGEX.find(attrs)?.let {
                it.groupValues[1].ifEmpty { it.groupValues[2] }
            }.orEmpty()
            if (hrefVal.isNotBlank()) {
                matches += hrefVal to m.groupValues[2]
            }
        }
        return matches
    }

    internal fun parseDuckDuckGoInstantAnswer(rawJson: String): List<Triple<String, String, String>> {
        if (rawJson.isBlank()) return emptyList()
        val parsed = runCatching { mapAdapter.fromJson(rawJson) }.getOrNull() ?: return emptyList()
        val hits = mutableListOf<Triple<String, String, String>>()
        val abstractText = (parsed["AbstractText"] as? String)?.trim().orEmpty()
        val abstractUrl = (parsed["AbstractURL"] as? String)?.trim().orEmpty()
        val heading = (parsed["Heading"] as? String)?.trim().orEmpty()
        if (abstractText.isNotBlank()) hits += Triple(heading.ifBlank { "Summary" }, abstractUrl, abstractText)
        (parsed["RelatedTopics"] as? List<*>)?.forEach { itemAny ->
            val item = itemAny as? Map<*, *> ?: return@forEach
            val text = (item["Text"] as? String)?.trim().orEmpty()
            val url = (item["FirstURL"] as? String)?.trim().orEmpty()
            if (text.isNotBlank() && url.isNotBlank()) hits += Triple(text.take(90), url, text)
            (item["Topics"] as? List<*>)?.forEach { subAny ->
                val sub = subAny as? Map<*, *> ?: return@forEach
                val subText = (sub["Text"] as? String)?.trim().orEmpty()
                val subUrl = (sub["FirstURL"] as? String)?.trim().orEmpty()
                if (subText.isNotBlank() && subUrl.isNotBlank()) hits += Triple(subText.take(90), subUrl, subText)
            }
        }
        return hits.take(6)
    }

    internal fun parsePerplexitySearchApiResponse(body: String): String {
        if (body.isBlank()) return ""
        val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull() ?: return ""
        val results = parsed["results"] as? List<*> ?: return ""
        if (results.isEmpty()) return ""
        val citations = LinkedHashSet<String>()
        val entries = mutableListOf<String>()
        results.take(6).forEachIndexed { idx, itemAny ->
            val item = itemAny as? Map<*, *> ?: return@forEachIndexed
            val title = (item["title"] as? String)?.trim().orEmpty()
            val url = (item["url"] as? String)?.trim().orEmpty()
            val snippet = (item["snippet"] as? String)?.trim().orEmpty()
            val date = (item["date"] as? String)?.trim().orEmpty()
            if (url.isNotEmpty()) citations += url
            if (title.isEmpty() && snippet.isEmpty()) return@forEachIndexed
            entries += buildString {
                val datePart = if (date.isNotEmpty()) " ($date)" else ""
                appendLine("${idx + 1}. ${title.ifBlank { url }}$datePart")
                if (snippet.isNotEmpty()) appendLine(snippet.take(1200))
                if (url.isNotEmpty()) append("URL: $url")
            }.trim()
        }
        if (entries.isEmpty()) return ""
        return buildString {
            append(entries.joinToString("\n\n").take(8000))
            if (citations.isNotEmpty()) {
                appendLine()
                appendLine()
                appendLine("Sources:")
                citations.take(6).forEachIndexed { idx, url -> appendLine("[${idx + 1}] $url") }
            }
        }.trim()
    }

    internal fun parseOpenRouterSearchResponse(body: String): String {
        if (body.isBlank()) return ""
        val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull() ?: return ""
        val choices = parsed["choices"] as? List<*>
        val first = choices?.firstOrNull() as? Map<*, *>
        val message = first?.get("message") as? Map<*, *>
        val content = (message?.get("content") as? String)?.trim().orEmpty()
        if (content.isEmpty()) return ""
        val citations = LinkedHashSet<String>()
        (parsed["citations"] as? List<*>)?.forEach { cAny ->
            (cAny as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }
        (parsed["search_results"] as? List<*>)?.forEach { rAny ->
            ((rAny as? Map<*, *>)?.get("url") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }
        (message?.get("annotations") as? List<*>)?.forEach { annAny ->
            val ann = annAny as? Map<*, *> ?: return@forEach
            (ann["url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
            ((ann["url_citation"] as? Map<*, *>)?.get("url") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }
        val topCitations = citations.take(6)
        return buildString {
            append(content.take(8000))
            if (topCitations.isNotEmpty()) {
                appendLine()
                appendLine()
                appendLine("Sources:")
                topCitations.forEachIndexed { idx, url -> appendLine("[${idx + 1}] $url") }
            }
        }.trim()
    }

    internal fun buildPerplexityPayload(query: String, modelOrEffort: String): Map<String, Any?> {
        val cleaned = modelOrEffort.trim()
        val normalized = cleaned.lowercase()
        val effort = when {
            normalized.isEmpty() -> "fast"
            normalized in setOf("fast", "low", "medium", "high", "xhigh", "ultra") -> normalized
            normalized in setOf("sonar", "perplexity/sonar", "fast-search") -> "fast"
            normalized in setOf("sonar-pro", "perplexity/sonar-pro", "sonar-reasoning", "pro-search") -> "low"
            normalized in setOf("sonar-reasoning-pro", "advanced-deep-search") -> "medium"
            normalized in setOf("sonar-deep-research", "deep-research") -> "high"
            normalized.contains("/") -> null
            else -> "fast"
        }
        return buildMap {
            if (effort != null) put("effort", effort) else put("model", cleaned)
            put("input", query)
            put("tools", listOf(mapOf("type" to "web_search"), mapOf("type" to "fetch_url")))
        }
    }

    private fun extractPerplexityError(body: String): String? {
        if (body.isBlank()) return null
        val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull() ?: return null
        val err = parsed["error"]
        val fromErr = when (err) {
            is Map<*, *> -> err["message"]?.toString()?.trim()
            is String -> err.trim()
            else -> null
        }
        return fromErr?.takeIf { it.isNotEmpty() }
            ?: parsed["detail"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed["message"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parsePerplexityResponse(body: String): String {
        if (body.isBlank()) return ""
        val parsed = runCatching { mapAdapter.fromJson(body) }.getOrNull() ?: return ""
        val chunks = mutableListOf<String>()
        val citations = LinkedHashSet<String>()

        val topOutputText = (parsed["output_text"] as? String)?.trim().orEmpty()
        if (topOutputText.isNotEmpty()) chunks += topOutputText

        (parsed["output"] as? List<*>)?.forEach { itemAny ->
            val item = itemAny as? Map<*, *> ?: return@forEach
            val type = item["type"]?.toString()?.lowercase().orEmpty()
            (item["content"] as? List<*>)?.forEach { partAny ->
                val part = partAny as? Map<*, *> ?: return@forEach
                if (topOutputText.isEmpty()) {
                    val t = (part["text"] as? String)?.trim().orEmpty()
                    if (t.isNotEmpty()) chunks += t
                }
                (part["annotations"] as? List<*>)?.forEach { annAny ->
                    val ann = annAny as? Map<*, *> ?: return@forEach
                    (ann["url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
                    ((ann["url_citation"] as? Map<*, *>)?.get("url") as? String)?.trim()
                        ?.takeIf { it.isNotEmpty() }?.let { citations += it }
                }
            }
            if (type == "search_results" || item["results"] is List<*>) {
                (item["results"] as? List<*>)?.forEach { rAny ->
                    ((rAny as? Map<*, *>)?.get("url") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
                }
            }
            (item["url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }

        (parsed["search_results"] as? List<*>)?.forEach { rAny ->
            ((rAny as? Map<*, *>)?.get("url") as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }
        (parsed["citations"] as? List<*>)?.forEach { cAny ->
            (cAny as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { citations += it }
        }

        if (chunks.isEmpty()) {
            val choices = parsed["choices"] as? List<*>
            val first = choices?.firstOrNull() as? Map<*, *>
            val message = first?.get("message") as? Map<*, *>
            val legacy = (message?.get("content") as? String)?.trim().orEmpty()
            if (legacy.isNotEmpty()) chunks += legacy
        }

        val answer = chunks.joinToString("\n\n").trim()
        if (answer.isEmpty()) return ""
        val topCitations = citations.take(6)
        return buildString {
            append(answer.take(8000))
            if (topCitations.isNotEmpty()) {
                appendLine()
                appendLine()
                appendLine("Sources:")
                topCitations.forEachIndexed { idx, url -> appendLine("[${idx + 1}] $url") }
            }
        }.trim()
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
            .joinToString("/") { URLEncoder.encode(it, StandardCharsets.UTF_8.name()).replace("+", "%20") }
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
                val raw = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                val parsedAny = anyAdapter.fromJson(raw)
                val items: List<*> = when (parsedAny) {
                    is List<*> -> parsedAny
                    is Map<*, *> -> listOf(parsedAny)
                    else -> emptyList<Any>()
                }
                val summary = items.take(80).mapNotNull { entry ->
                    val map = entry as? Map<*, *> ?: return@mapNotNull null
                    val type = map["type"]?.toString() ?: "file"
                    val path = map["path"]?.toString() ?: return@mapNotNull null
                    "[$type] $path"
                }.joinToString("\n")
                diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, true)
                Result.success(summary.ifBlank { "Directory empty." })
            }
        } catch (e: CancellationException) {
            throw e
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
            .joinToString("/") { URLEncoder.encode(it, StandardCharsets.UTF_8.name()).replace("+", "%20") }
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
                val raw = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                val parsedAny = anyAdapter.fromJson(raw)
                if (parsedAny is List<*>) {
                    diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, false)
                    return@withContext Result.failure(IllegalArgumentException("Requested GitHub path is a directory; use github_list_files instead."))
                }
                val obj = parsedAny as? Map<*, *>
                val encoding = obj?.get("encoding")?.toString()
                val contentB64 = obj?.get("content")?.toString().orEmpty()
                val decoded = if (encoding == "base64" && contentB64.isNotBlank()) {
                    val cleanB64 = contentB64.replace("\n", "").replace("\r", "")
                    String(Base64.getDecoder().decode(cleanB64), StandardCharsets.UTF_8)
                } else {
                    raw
                }
                diagnosticLog.record(DiagnosticAction.TOOL_GITHUB, true)
                val output = if (decoded.length <= 120_000) {
                    decoded
                } else {
                    "${decoded.take(120_000)}\n\n[Truncated at 120000 of ${decoded.length} characters]"
                }
                Result.success(output)
            }
        } catch (e: CancellationException) {
            throw e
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
                val raw = res.body?.readStringBounded(MAX_API_RESPONSE_BYTES, "API").orEmpty()
                if (method == "tools/call") {
                    val unwrapped = extractMcpCallResult(raw)
                    return@withContext unwrapped.fold(
                        onSuccess = { cleanText ->
                            diagnosticLog.record(action, true)
                            val output = if (cleanText.length <= 120_000) {
                                cleanText
                            } else {
                                "${cleanText.take(120_000)}\n\n[Truncated at 120000 of ${cleanText.length} characters]"
                            }
                            Result.success(output)
                        },
                        onFailure = { err ->
                            diagnosticLog.record(action, false)
                            Result.failure(err)
                        }
                    )
                }
                val text = raw.take(120_000)
                diagnosticLog.record(action, true)
                Result.success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(action, false)
            Result.failure(e)
        }
    }

    private fun extractMcpCallResult(rawJson: String): Result<String> {
        val parsed = try {
            mapAdapter.fromJson(rawJson)
        } catch (_: Exception) {
            null
        } ?: return Result.success(rawJson)

        val rpcError = parsed["error"] as? Map<*, *>
        if (rpcError != null) {
            val errMsg = (rpcError["message"] as? String)?.trim().orEmpty().ifEmpty { "MCP JSON-RPC error" }
            return Result.failure(IllegalStateException(errMsg.take(300)))
        }

        val resultObj = parsed["result"] as? Map<*, *> ?: return Result.success(rawJson)
        val isError = resultObj["isError"] as? Boolean ?: false
        val contentList = resultObj["content"] as? List<*>
        val extracted = if (contentList != null) {
            contentList.mapNotNull { block ->
                (block as? Map<*, *>)?.get("text") as? String
            }.joinToString("\n").trim()
        } else {
            (resultObj["output"] as? String)?.trim().orEmpty()
        }
        val finalText = extracted.ifEmpty { rawJson }
        return if (isError) {
            Result.failure(IllegalStateException(finalText.take(300)))
        } else {
            Result.success(finalText)
        }
    }

    private fun normalizeRepoPath(raw: String): String? {
        val parts = raw.trim().trim('/').split('/').filter { it.isNotEmpty() }
        if (parts.any { it == "." || it == ".." }) return null
        return parts.joinToString("/")
    }

    companion object {
        private const val MAX_HTML_BYTES = 512 * 1024
        private const val FREE_WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val HTTPS_URL_REGEX = Regex("""https://[^\s<>"')\]}]+""")
        private val TITLE_REGEX = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val ARTICLE_REGEX = Regex("""<article\b[^>]*>(.*?)</article>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val MAIN_REGEX = Regex("""<main\b[^>]*>(.*?)</main>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val BODY_REGEX = Regex("""<body\b[^>]*>(.*?)</body>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val JSON_LD_REGEX = Regex(
            """<script[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val NOISE_BLOCK_REGEX = Regex(
            """<(script|style|noscript|svg|nav|footer|header|aside|iframe)\b[^>]*>.*?</\1>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val HTML_COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
        private val BLOCK_BREAK_REGEX = Regex("""</?(p|div|br|li|h[1-6]|tr|section|article|blockquote)[^>]*>""", RegexOption.IGNORE_CASE)
        private val ANY_TAG_REGEX = Regex("""<[^>]+>""")
        private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
        private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")
        private val ANCHOR_TAG_REGEX = Regex(
            """<a\b([^>]*)>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val ATTR_CLASS_REGEX = Regex(
            """\bclass\s*=\s*(?:"([^"]*)"|'([^']*)')""",
            RegexOption.IGNORE_CASE
        )
        private val ATTR_HREF_REGEX = Regex(
            """\bhref\s*=\s*(?:"([^"]*)"|'([^']*)')""",
            RegexOption.IGNORE_CASE
        )
        private val DDG_HTML_SNIPPET_REGEX = Regex(
            """<a[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>|<div[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val DDG_LITE_SNIPPET_REGEX = Regex(
            """<td[^>]*class=['"]result-snippet['"][^>]*>(.*?)</td>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        internal fun resolveOpenRouterSearchKey(
            searchKey: String,
            llmKey: String,
            llmEndpoint: String
        ): String {
            if (searchKey.startsWith("sk-or-")) return searchKey
            val endpoint = runCatching { URI(llmEndpoint.trim()) }.getOrNull()
            val isOpenRouterEndpoint = endpoint?.scheme?.equals("https", ignoreCase = true) == true &&
                endpoint?.host?.equals("openrouter.ai", ignoreCase = true) == true
            return if (isOpenRouterEndpoint && llmKey.startsWith("sk-or-")) llmKey else ""
        }

        fun resolveOpenRouterSearchModel(rawModelOrEffort: String): String {
            val cleaned = rawModelOrEffort.trim()
            val normalized = cleaned.lowercase()
            if (normalized.isEmpty()) return AppSettingsSnapshot.DEFAULT_OPENROUTER_SEARCH_MODEL
            if (cleaned.contains("/")) return cleaned
            return when (normalized) {
                "fast", "sonar", "fast-search" -> "perplexity/sonar"
                "low", "sonar-pro", "sonar-reasoning", "pro-search" -> "perplexity/sonar-pro"
                "medium", "sonar-reasoning-pro", "advanced-deep-search" -> "perplexity/sonar-reasoning-pro"
                "high", "xhigh", "ultra", "sonar-deep-research", "deep-research" -> "perplexity/sonar-deep-research"
                else -> AppSettingsSnapshot.DEFAULT_OPENROUTER_SEARCH_MODEL
            }
        }

        internal fun extractHttpsUrls(text: String): List<String> =
            HTTPS_URL_REGEX.findAll(text)
                .map { it.value.trimEnd('.', ',', ';', ':', '!', '?') }
                .distinct()
                .toList()

        internal fun buildSearchQueryFromUrl(url: String, originalQuery: String): String {
            val remainder = originalQuery.replace(url, " ").trim()
            val uri = runCatching { URI(url) }.getOrNull()
            val host = uri?.host?.removePrefix("www.").orEmpty()
            val slugWords = uri?.path.orEmpty()
                .split('/', '-', '_', '.')
                .map { it.trim() }
                .filter { it.length >= 2 && it.lowercase() !in setOf("html", "htm", "php", "amp", "article", "articles") }
                .take(10)
                .joinToString(" ")
            return listOf(host, slugWords, remainder)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { url }
        }

        internal fun unwrapDuckDuckGoUrl(rawHref: String): String {
            val cleaned = rawHref.trim()
            val normalized = when {
                cleaned.startsWith("//") -> "https:$cleaned"
                cleaned.startsWith("/") -> "https://duckduckgo.com$cleaned"
                else -> cleaned
            }
            val uddgMatch = Regex("""[?&]uddg=([^&]+)""").find(normalized)
            if (uddgMatch != null) {
                val decoded = runCatching { URLDecoder.decode(uddgMatch.groupValues[1], "UTF-8") }.getOrNull()
                if (!decoded.isNullOrBlank()) return decoded
            }
            return normalized
        }

        internal fun extractMetaContent(html: String, attrName: String, attrValue: String): String? {
            val escaped = Regex.escape(attrValue)
            val pattern1 = Regex(
                """<meta[^>]*\b$attrName\s*=\s*["']$escaped["'][^>]*\bcontent\s*=\s*["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            )
            pattern1.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it }
            val pattern2 = Regex(
                """<meta[^>]*\bcontent\s*=\s*["']([^"']+)["'][^>]*\b$attrName\s*=\s*["']$escaped["']""",
                RegexOption.IGNORE_CASE
            )
            return pattern2.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        }

        internal fun stripHtmlToText(html: String): String {
            val withoutNoise = html
                .replace(HTML_COMMENT_REGEX, " ")
                .replace(NOISE_BLOCK_REGEX, " ")
                .replace(BLOCK_BREAK_REGEX, "\n")
                .replace(ANY_TAG_REGEX, " ")
            return decodeHtmlEntities(withoutNoise)
                .lines()
                .map { it.replace(Regex("""[ \t\r]+"""), " ").trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }

        internal fun decodeHtmlEntities(input: String): String {
            if (!input.contains('&')) return input
            var out = input
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–")
                .replace("&rsquo;", "’")
                .replace("&lsquo;", "‘")
                .replace("&rdquo;", "”")
                .replace("&ldquo;", "“")
            out = NUMERIC_ENTITY_REGEX.replace(out) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
            out = HEX_ENTITY_REGEX.replace(out) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
            }
            return out.replace("&amp;", "&")
        }

        private val sharedMoshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        private val sharedMapAdapter = sharedMoshi.adapter<Map<String, Any?>>(
            Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        )

        fun buildSupermemorySearchUrl(
            namespace: String,
            baseUrl: String = AppSettingsSnapshot.SUPERMEMORY_API_BASE_URL
        ): String {
            val encoded = URLEncoder.encode(namespace.trim(), StandardCharsets.UTF_8.name()).replace("+", "%20")
            return "${baseUrl.trimEnd('/')}/ns/$encoded/search"
        }

        fun buildSupermemoryDocumentUrl(
            namespace: String,
            baseUrl: String = AppSettingsSnapshot.SUPERMEMORY_API_BASE_URL
        ): String {
            val encoded = URLEncoder.encode(namespace.trim(), StandardCharsets.UTF_8.name()).replace("+", "%20")
            return "${baseUrl.trimEnd('/')}/ns/$encoded/document"
        }

        fun parseSupermemoryResults(rawJson: String): List<Pair<String, Double?>> {
            if (rawJson.isBlank()) return emptyList()
            val root = try {
                sharedMapAdapter.fromJson(rawJson)
            } catch (_: Exception) {
                null
            } ?: return emptyList()

            @Suppress("UNCHECKED_CAST")
            val body = (root["data"] as? Map<String, Any?>) ?: root
            val results = body["results"] as? List<*> ?: return emptyList()
            return results.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val text = (map["memory"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (map["chunk"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (map["content"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val score = (map["similarity"] as? Number)?.toDouble()
                    ?: (map["score"] as? Number)?.toDouble()
                text to score
            }
        }
    }
}
