package com.seven.companion

import com.seven.companion.network.ExternalToolClients
import com.seven.companion.network.readStringBounded
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.SecureKeyValueStore
import com.seven.companion.security.ValidationResult
import com.seven.companion.security.WebSearchProvider
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WebSearchProvidersTest {

    private class InMemoryStore : SecureKeyValueStore {
        private val map = mutableMapOf<String, Any>()
        override fun getString(key: String, default: String): String = map[key] as? String ?: default
        override fun putString(key: String, value: String) { map[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    @Test
    fun persistsWebSearchProviderAndDefaultsToFreeWeb() {
        val mgr = EncryptedSettingsManager(InMemoryStore())
        assertEquals(WebSearchProvider.FREE_WEB, mgr.state.value.webSearchProvider)

        mgr.savePerplexityConfig(
            enabled = true,
            model = "perplexity/sonar-pro",
            apiKey = null,
            provider = WebSearchProvider.OPENROUTER_SONAR
        )
        assertEquals(WebSearchProvider.OPENROUTER_SONAR, mgr.state.value.webSearchProvider)
        assertTrue(mgr.state.value.perplexityEnabled)

        mgr.savePerplexityConfig(
            enabled = true,
            model = "fast",
            apiKey = "pplx-test-1234",
            provider = WebSearchProvider.PERPLEXITY_SEARCH
        )
        assertEquals(WebSearchProvider.PERPLEXITY_SEARCH, mgr.state.value.webSearchProvider)
        assertTrue(mgr.state.value.hasPerplexityKey)
    }

    @Test
    fun openRouterSearchKeyNeverLeaksOtherProviderCredentials() {
        assertEquals(
            "sk-or-search",
            ExternalToolClients.resolveOpenRouterSearchKey(
                searchKey = "sk-or-search",
                llmKey = "sk-or-llm",
                llmEndpoint = "https://openrouter.ai/api/v1/chat/completions"
            )
        )
        assertEquals(
            "sk-or-llm",
            ExternalToolClients.resolveOpenRouterSearchKey(
                searchKey = "pplx-secret",
                llmKey = "sk-or-llm",
                llmEndpoint = "https://openrouter.ai/api/v1/chat/completions"
            )
        )
        assertEquals(
            "",
            ExternalToolClients.resolveOpenRouterSearchKey(
                searchKey = "pplx-secret",
                llmKey = "sk-or-llm",
                llmEndpoint = "https://api.example.com/v1/chat/completions"
            )
        )
        assertEquals(
            "",
            ExternalToolClients.resolveOpenRouterSearchKey(
                searchKey = "pplx-secret",
                llmKey = "sk-custom-provider",
                llmEndpoint = "https://openrouter.ai/api/v1/chat/completions"
            )
        )
    }

    @Test
    fun boundedResponseReaderRejectsOversizedBodies() {
        assertEquals("ok", "ok".toResponseBody().readStringBounded(10, "Test"))
        try {
            "01234567890".toResponseBody().readStringBounded(10, "Test")
            fail("Expected oversized response to be rejected")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().contains("Test response exceeds"))
        }
    }

    @Test
    fun parsesAllProviderFormatsAndValidatesPublicUrls() {
        val clients = ExternalToolClients(
            httpClient = OkHttpClient(),
            settings = EncryptedSettingsManager(InMemoryStore()),
            diagnosticLog = DiagnosticLog()
        )

        assertEquals("perplexity/sonar", ExternalToolClients.resolveOpenRouterSearchModel("fast"))
        assertEquals("perplexity/sonar-pro", ExternalToolClients.resolveOpenRouterSearchModel("sonar-pro"))
        assertEquals("openai/gpt-4o-mini:online", ExternalToolClients.resolveOpenRouterSearchModel("openai/gpt-4o-mini:online"))

        val pplxSearchRaw = """
            {"results":[{"title":"Squirrels | National Geographic","url":"https://www.nationalgeographic.com/animals/mammals/facts/squirrels","snippet":"Squirrels cache nuts for winter.","date":"2026-03-10"}]}
        """.trimIndent()
        val pplxOut = clients.parsePerplexitySearchApiResponse(pplxSearchRaw)
        assertTrue(pplxOut.contains("Squirrels | National Geographic"))
        assertTrue(pplxOut.contains("[1] https://www.nationalgeographic.com/animals/mammals/facts/squirrels"))

        val orRaw = """
            {"choices":[{"message":{"content":"Squirrels belong to Sciuridae.","annotations":[{"url_citation":{"url":"https://www.nationalgeographic.com/animals/mammals/facts/squirrels"}}]}}]}
        """.trimIndent()
        val orOut = clients.parseOpenRouterSearchResponse(orRaw)
        assertTrue(orOut.contains("Sciuridae"))
        assertTrue(orOut.contains("[1] https://www.nationalgeographic.com/animals/mammals/facts/squirrels"))

        val html = """
            <html><head><title>NatGeo Squirrels</title><meta property="og:description" content="Wildlife overview."/></head>
            <body><article><p>Eastern gray squirrels remember thousands of buried nut locations.</p></article></body></html>
        """.trimIndent()
        val parsed = clients.parseHtmlPage(html, "https://www.nationalgeographic.com/animals/mammals/facts/squirrels")
        assertTrue(parsed != null && parsed.second.contains("NatGeo Squirrels"))
        assertTrue(parsed!!.second.contains("buried nut locations"))

        val ddgHtml = """
            <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.nationalgeographic.com%2Fanimals">NatGeo Animals</a>
            <div class="result__snippet">Explore wildlife articles.</div>
        """.trimIndent()
        val ddgHits = clients.parseDuckDuckGoHtml(ddgHtml)
        assertEquals(1, ddgHits.size)
        assertEquals("https://www.nationalgeographic.com/animals", ddgHits[0].second)

        assertTrue(EndpointValidator.validatePublicWebUrl("https://www.nationalgeographic.com/animals") is ValidationResult.Valid)
        assertTrue(EndpointValidator.validatePublicWebUrl("https://127.0.0.1/internal") is ValidationResult.Invalid)
        assertTrue(EndpointValidator.validatePublicWebUrl("http://www.nationalgeographic.com/animals") is ValidationResult.Invalid)

        val ddgLiteReversedAttrs = """
            <a rel="nofollow" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Ffda.gov%2Fnews" class='result-link'>FDA News &amp;lt;Test&amp;gt; &#128512;</a>
            <td class='result-snippet'>Official public update.</td>
        """.trimIndent()
        val liteHits = clients.parseDuckDuckGoLite(ddgLiteReversedAttrs)
        assertEquals(1, liteHits.size)
        assertEquals("https://fda.gov/news", liteHits[0].second)
        assertTrue(liteHits[0].first.contains("&lt;Test&gt;"))
        assertTrue(liteHits[0].first.contains("\uD83D\uDE00"))
    }
}
