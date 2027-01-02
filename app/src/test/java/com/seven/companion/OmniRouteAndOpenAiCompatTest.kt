package com.seven.companion

import com.seven.companion.network.HttpClientFactory
import com.seven.companion.network.LlmHttpException
import com.seven.companion.network.OmniRouteClient
import com.seven.companion.network.OpenAiEndpointResolver
import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.LlmProvider
import com.seven.companion.security.SecureKeyValueStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

private class TestSecureStore : SecureKeyValueStore {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()

    override fun getString(key: String, default: String): String = strings[key] ?: default
    override fun putString(key: String, value: String) { strings[key] = value }
    override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
    override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
    override fun remove(key: String) {
        strings.remove(key)
        booleans.remove(key)
    }
}

class OmniRouteAndOpenAiCompatTest {

    @Test
    fun normalizesChatCompletionsAndModelsUrls() {
        assertEquals(
            "http://127.0.0.1:20128/v1/chat/completions",
            OpenAiEndpointResolver.normalizeChatCompletionsUrl("http://127.0.0.1:20128")
        )
        assertEquals(
            "http://127.0.0.1:20128/v1/chat/completions",
            OpenAiEndpointResolver.normalizeChatCompletionsUrl("http://127.0.0.1:20128/v1/")
        )
        assertEquals(
            "http://127.0.0.1:20128/v1/chat/completions",
            OpenAiEndpointResolver.normalizeChatCompletionsUrl("http://127.0.0.1:20128/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiEndpointResolver.normalizeChatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://omni.example.com/proxy/v1/chat/completions",
            OpenAiEndpointResolver.normalizeChatCompletionsUrl("https://omni.example.com/proxy/")
        )

        assertEquals(
            "http://127.0.0.1:20128/v1/models",
            OpenAiEndpointResolver.deriveModelsUrl("http://127.0.0.1:20128/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiEndpointResolver.deriveModelsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://omni.example.com/v1/models",
            OpenAiEndpointResolver.deriveModelsUrl("https://omni.example.com")
        )
        assertEquals("127.0.0.1:20128", OpenAiEndpointResolver.displayHost("http://127.0.0.1:20128/v1/chat/completions"))
        assertTrue(OpenAiEndpointResolver.isLoopbackHttpEndpoint("http://127.0.0.1:20128/v1/chat/completions"))
        assertFalse(OpenAiEndpointResolver.isLoopbackHttpEndpoint("https://api.openai.com/v1/chat/completions"))
    }

    @Test
    fun isolatesProviderSlotsAndClearsAllThreeKeys() {
        val manager = EncryptedSettingsManager(TestSecureStore())
        assertEquals(LlmProvider.OPENROUTER, manager.state.value.llmProvider)
        assertEquals("http://127.0.0.1:20128/v1/chat/completions", manager.state.value.omniRouteEndpoint)
        assertEquals("auto", manager.state.value.omniRouteModel)

        assertTrue(manager.saveLlmConfig("https://openrouter.ai/api/v1/chat/completions", "google/gemma-4-31b-it:free", "or-key-1111").isValid)
        assertTrue(manager.saveOpenAiCompatConfig("https://api.openai.com/v1", "gpt-4o", "oai-key-2222", "gpt-4o-mini").isValid)
        assertTrue(manager.saveOmniRouteConfig("http://127.0.0.1:20128/v1", "auto/fast", "omni-key-3333", "auto/cheap").isValid)

        // Rejects non-loopback cleartext HTTP
        assertFalse(manager.saveOmniRouteConfig("http://192.168.1.25:20128/v1", "auto", null).isValid)
        assertFalse(manager.saveOpenAiCompatConfig("http://example.com/v1", "gpt-4o", null).isValid)

        val snapOr = manager.state.value
        assertEquals("https://api.openai.com/v1/chat/completions", snapOr.openAiCompatEndpoint)
        assertEquals("http://127.0.0.1:20128/v1/chat/completions", snapOr.omniRouteEndpoint)
        assertEquals("or-key-1111", manager.getActiveLlmApiKey())

        manager.setLlmProvider(LlmProvider.OPENAI_COMPATIBLE)
        assertEquals("https://api.openai.com/v1/chat/completions", manager.state.value.activeLlmEndpoint)
        assertEquals("gpt-4o", manager.state.value.activeLlmModel)
        assertEquals("gpt-4o-mini", manager.state.value.activeLlmFallbackModels)
        assertEquals("oai-key-2222", manager.getActiveLlmApiKey())
        assertTrue(manager.state.value.hasActiveLlmApiKey)

        manager.setLlmProvider(LlmProvider.OMNIROUTE)
        assertEquals("http://127.0.0.1:20128/v1/chat/completions", manager.state.value.activeLlmEndpoint)
        assertEquals("auto/fast", manager.state.value.activeLlmModel)
        assertEquals("auto/cheap", manager.state.value.activeLlmFallbackModels)
        assertEquals("omni-key-3333", manager.getActiveLlmApiKey())

        // OpenRouter slot remains untouched while OmniRoute is active
        assertEquals("or-key-1111", manager.getLlmApiKey())
        assertEquals("google/gemma-4-31b-it:free", manager.state.value.llmModel)

        manager.clearSecrets()
        assertFalse(manager.state.value.hasLlmApiKey)
        assertFalse(manager.state.value.hasOpenAiCompatApiKey)
        assertFalse(manager.state.value.hasOmniRouteApiKey)
        assertEquals("", manager.getLlmApiKey())
        assertEquals("", manager.getOpenAiCompatApiKey())
        assertEquals("", manager.getOmniRouteApiKey())
    }

    @Test
    fun omniRouteClientDiscoversModelsSupportsKeylessAndRejectsCleartext() = runBlocking {
        val client = OmniRouteClient(HttpClientFactory.createStandardClient())
        assertTrue(client.listModels("http://example.com/v1", "secret").isFailure)

        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val seenAuth = mutableListOf<String?>()
        val seenPaths = mutableListOf<String>()

        val serverThread = thread(isDaemon = true) {
            repeat(3) {
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    val reqLine = input.readLine() ?: return@use
                    seenPaths += reqLine.substringAfter(' ').substringBefore(' ')
                    var auth: String? = null
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.lowercase().startsWith("authorization:")) {
                            auth = h.substringAfter(':').trim()
                        }
                    }
                    seenAuth += auth
                    val out = sock.getOutputStream()
                    if (auth == "Bearer bad-key") {
                        val body = """{"error":{"message":"invalid key"}}""".toByteArray()
                        out.write("HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(body)
                    } else {
                        val body = """{"data":[{"id":"openai/gpt-4o-mini"},{"id":"auto/cheap"},{"id":"auto"},{"id":"anthropic/claude-sonnet"},{"id":"auto"}]}""".toByteArray()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(body)
                    }
                    out.flush()
                }
            }
        }

        try {
            // 1. Keyless local OmniRoute
            val keyless = client.listModels("http://127.0.0.1:$port/v1", "").getOrThrow()
            assertEquals(
                listOf("auto", "auto/cheap", "anthropic/claude-sonnet", "openai/gpt-4o-mini"),
                keyless.models
            )
            assertEquals("http://127.0.0.1:$port/v1/models", keyless.modelsUrl)

            // 2. Bearer token provided
            val keyed = client.listModels("http://127.0.0.1:$port/v1/chat/completions", "omni-token-123").getOrThrow()
            assertEquals(4, keyed.models.size)

            // 3. 401 authentication failure surfaced cleanly
            val failed = client.listModels("http://127.0.0.1:$port", "bad-key")
            assertTrue(failed.isFailure)
            val err = failed.exceptionOrNull()
            assertTrue(err is LlmHttpException && err.statusCode == 401)

            assertEquals(listOf("/v1/models", "/v1/models", "/v1/models"), seenPaths)
            assertNull(seenAuth[0])
            assertEquals("Bearer omni-token-123", seenAuth[1])
            assertEquals("Bearer bad-key", seenAuth[2])
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }

    @Test
    fun verifyConnectivityChecksChatCompletionsAndRetriesWithoutMaxTokens() = runBlocking {
        val client = OmniRouteClient(HttpClientFactory.createStandardClient())
        assertTrue(client.verifyConnectivity("http://example.com/v1", "gpt-4o-mini", "secret").isFailure)
        assertTrue(client.verifyConnectivity("http://127.0.0.1:20128/v1", "   ", "").isFailure)

        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val seenBodies = mutableListOf<String>()
        val seenAuth = mutableListOf<String?>()

        val serverThread = thread(isDaemon = true) {
            repeat(4) {
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    input.readLine() ?: return@use
                    var contentLen = 0
                    var auth: String? = null
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        if (h.lowercase().startsWith("authorization:")) auth = h.substringAfter(':').trim()
                        if (h.lowercase().startsWith("content-length:")) {
                            contentLen = h.substringAfter(':').trim().toIntOrNull() ?: 0
                        }
                    }
                    val chars = CharArray(contentLen)
                    var read = 0
                    while (read < contentLen) {
                        val n = input.read(chars, read, contentLen - read)
                        if (n == -1) break
                        read += n
                    }
                    val bodyRead = String(chars, 0, read)
                    seenAuth += auth
                    seenBodies += bodyRead

                    val out = sock.getOutputStream()
                    val (status, json) = when {
                        auth == "Bearer bad-key" ->
                            "401 Unauthorized" to """{"error":{"message":"Unauthorized"}}"""
                        bodyRead.contains("\"model\":\"o3-test\"") && bodyRead.contains("\"max_tokens\"") ->
                            "400 Bad Request" to """{"error":{"message":"Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."}}"""
                        else ->
                            "200 OK" to """{"model":"verified-model-1","choices":[{"message":{"role":"assistant","content":"OK"}}]}"""
                    }
                    val bytes = json.toByteArray()
                    out.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val ok = client.verifyConnectivity("http://127.0.0.1:$port/v1", "gpt-4o-mini", "good-key").getOrThrow()
            assertEquals(200, ok.httpCode)
            assertEquals("verified-model-1", ok.resolvedModel)
            assertTrue(ok.latencyMs >= 1L)
            assertEquals("http://127.0.0.1:$port/v1/chat/completions", ok.endpointUrl)

            val retried = client.verifyConnectivity("http://127.0.0.1:$port", "o3-test", "good-key").getOrThrow()
            assertEquals(200, retried.httpCode)
            assertEquals("o3-test", retried.requestedModel)

            val unauth = client.verifyConnectivity("http://127.0.0.1:$port/v1", "gpt-4o-mini", "bad-key")
            assertTrue(unauth.isFailure)
            assertTrue(unauth.exceptionOrNull() is LlmHttpException && (unauth.exceptionOrNull() as LlmHttpException).statusCode == 401)

            assertTrue(seenBodies[1].contains("\"max_tokens\""))
            assertFalse(seenBodies[2].contains("\"max_tokens\""))
            assertEquals(listOf("Bearer good-key", "Bearer good-key", "Bearer good-key", "Bearer bad-key"), seenAuth)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }

    @Test
    fun multipleOpenAiProfilesIsolateSecretsSwitchAndDelete() {
        val store = TestSecureStore()
        val manager = EncryptedSettingsManager(store)

        // Validation: blank name & cleartext non-loopback rejected
        assertFalse(manager.saveOpenAiProfile(null, "   ", "https://api.openai.com/v1", "gpt-4o", "key-x").isValid)
        assertFalse(manager.saveOpenAiProfile(null, "Bad", "http://192.168.1.9:8000/v1", "gpt-4o", "key-x").isValid)
        assertTrue(manager.state.value.openAiProfiles.isEmpty())

        // Create two distinct profiles
        assertTrue(manager.saveOpenAiProfile(null, "OpenAI Prod", "https://api.openai.com/v1", "gpt-4o", "sk-openai-1111", "gpt-4o-mini").isValid)
        assertTrue(manager.saveOpenAiProfile(null, "Groq Fast", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "gsk-groq-2222").isValid)

        val profiles = manager.state.value.openAiProfiles
        assertEquals(2, profiles.size)
        val openaiProfile = profiles.first { it.name == "OpenAI Prod" }
        val groqProfile = profiles.first { it.name == "Groq Fast" }

        // Metadata JSON must NEVER contain plaintext API keys
        val rawMetadataJson = store.getString("openai_endpoint_profiles_json", "")
        assertFalse(rawMetadataJson.contains("sk-openai-1111"))
        assertFalse(rawMetadataJson.contains("gsk-groq-2222"))

        // Second saved profile is active
        manager.setLlmProvider(LlmProvider.OPENAI_COMPATIBLE)
        assertEquals(groqProfile.id, manager.state.value.activeOpenAiProfileId)
        assertEquals("https://api.groq.com/openai/v1/chat/completions", manager.state.value.activeLlmEndpoint)
        assertEquals("gsk-groq-2222", manager.getActiveLlmApiKey())
        assertEquals("sk-openai-1111", manager.getOpenAiProfileApiKey(openaiProfile.id))

        // Switch back to OpenAI Prod
        assertTrue(manager.selectOpenAiProfile(openaiProfile.id))
        assertEquals("https://api.openai.com/v1/chat/completions", manager.state.value.activeLlmEndpoint)
        assertEquals("gpt-4o", manager.state.value.activeLlmModel)
        assertEquals("sk-openai-1111", manager.getActiveLlmApiKey())

        // Editing name/model with blank apiKey preserves existing key
        assertTrue(manager.saveOpenAiProfile(openaiProfile.id, "OpenAI Main", "https://api.openai.com/v1", "gpt-4.1", null, "gpt-4o-mini").isValid)
        assertEquals("sk-openai-1111", manager.getOpenAiProfileApiKey(openaiProfile.id))
        assertEquals("OpenAI Main", manager.state.value.openAiProfiles.first { it.id == openaiProfile.id }.name)

        // Deleting active profile removes its key and promotes remaining profile
        assertTrue(manager.deleteOpenAiProfile(openaiProfile.id))
        assertEquals("", manager.getOpenAiProfileApiKey(openaiProfile.id))
        assertEquals(1, manager.state.value.openAiProfiles.size)
        assertEquals(groqProfile.id, manager.state.value.activeOpenAiProfileId)
        assertEquals("gsk-groq-2222", manager.getActiveLlmApiKey())

        // clearSecrets wipes remaining profile key while preserving non-secret profile metadata
        manager.clearSecrets()
        assertEquals("", manager.getOpenAiProfileApiKey(groqProfile.id))
        assertEquals(1, manager.state.value.openAiProfiles.size)
        assertFalse(manager.state.value.openAiProfiles.first().hasApiKey)
        assertFalse(manager.state.value.hasOpenAiCompatApiKey)
    }

    @Test
    fun migratesLegacyOpenAiSlotIntoDefaultProfile() {
        val store = TestSecureStore().apply {
            putString("openai_compat_endpoint", "https://api.deepseek.com/v1/chat/completions")
            putString("openai_compat_model", "deepseek-chat")
            putString("openai_compat_fallback_models", "deepseek-reasoner")
            putString("secret_openai_compat_api_key", "sk-legacy-9999")
        }
        val manager = EncryptedSettingsManager(store)
        assertEquals(1, manager.state.value.openAiProfiles.size)
        val migrated = manager.state.value.openAiProfiles.first()
        assertEquals("default", migrated.id)
        assertEquals("https://api.deepseek.com/v1/chat/completions", migrated.endpoint)
        assertEquals("deepseek-chat", migrated.model)
        assertEquals("deepseek-reasoner", migrated.fallbackModels)
        assertTrue(migrated.hasApiKey)
        assertEquals("sk-legacy-9999", manager.getOpenAiProfileApiKey(migrated.id))
    }
}
