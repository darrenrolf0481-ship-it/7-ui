package com.seven.companion

import com.seven.companion.security.EncryptedSettingsManager
import com.seven.companion.security.SecureKeyValueStore
import com.seven.companion.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySecureStore : SecureKeyValueStore {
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

class EncryptedSettingsManagerTest {

    @Test
    fun allSensitiveTogglesDefaultOff() {
        val manager = EncryptedSettingsManager(InMemorySecureStore())
        val snap = manager.state.value

        assertFalse(snap.includeMemoryContext)
        assertFalse(snap.includeJournalContext)
        assertFalse(snap.allowAiAvatarControl)
        assertFalse(snap.sensorDeviceStatusEnabled)
        assertFalse(snap.sensorCoarseLocationEnabled)
        assertFalse(snap.sensorSpeechTtsEnabled)
        assertFalse(snap.piperTtsEnabled)
        assertEquals("http://127.0.0.1:5000", snap.piperTtsEndpoint)
        assertEquals("", snap.piperTtsVoice)
        assertTrue(snap.piperTtsFallbackToDevice)
        assertFalse(snap.sensorCameraSnapshotEnabled)
        assertFalse(snap.sensorHapticsEnabled)
        assertFalse(snap.supermemoryEnabled)
        assertFalse(snap.hasSupermemoryKey)
        assertEquals("sage-7", snap.supermemoryNamespace)
        assertFalse(snap.perplexityEnabled)
        assertFalse(snap.githubEnabled)
        assertFalse(snap.mcpEnabled)
        assertFalse(snap.discordEnabled)
        assertFalse(snap.hasLlmApiKey)
    }

    @Test
    fun clearSecretsRemovesAllStoredCredentials() {
        val manager = EncryptedSettingsManager(InMemorySecureStore())

        assertTrue(manager.saveLlmConfig("https://openrouter.ai/api/v1/chat/completions", "model-x", "sk-test-secret-0001").isValid)
        assertTrue(manager.saveSupermemoryConfig(true, "sage-7", "sm_secret_seven_00001").isValid)
        manager.savePerplexityConfig(true, "sonar", "pplx-secret-0002")
        assertTrue(manager.saveGithubConfig(true, "octo/repo", "ghp_secretToken0000000000000003").isValid)
        assertTrue(manager.saveMcpConfig(true, "http://127.0.0.1:9000/rpc", "mcp-secret-0004").isValid)
        assertTrue(
            manager.saveDiscordConfig(
                enabled = false,
                botToken = "discord-bot-secret-0005",
                ownerId = "123456789012345678",
                allowedBotIds = "",
                allowedChannelId = "987654321098765432"
            ).isValid
        )

        assertTrue(manager.state.value.hasLlmApiKey)
        assertTrue(manager.state.value.hasSupermemoryKey)
        assertTrue(manager.state.value.hasPerplexityKey)
        assertTrue(manager.state.value.hasGithubPat)
        assertTrue(manager.state.value.hasMcpToken)
        assertTrue(manager.state.value.hasDiscordBotToken)

        manager.clearSecrets()

        val cleared = manager.state.value
        assertFalse(cleared.hasLlmApiKey)
        assertFalse(cleared.hasSupermemoryKey)
        assertEquals("sage-7", cleared.supermemoryNamespace)
        assertFalse(cleared.hasPerplexityKey)
        assertFalse(cleared.hasGithubPat)
        assertFalse(cleared.hasMcpToken)
        assertFalse(cleared.hasDiscordBotToken)
        assertEquals("", manager.getLlmApiKey())
        assertEquals("", manager.getSupermemoryApiKey())
        assertEquals("", manager.getPerplexityApiKey())
        assertEquals("", manager.getGithubPat())
        assertEquals("", manager.getMcpAuthToken())
        assertEquals("", manager.getDiscordBotToken())
    }

    @Test
    fun persistsThemeModeAndDynamicColorAcrossClearSecrets() {
        val store = InMemorySecureStore()
        val manager = EncryptedSettingsManager(store)

        assertEquals(AppThemeMode.SYSTEM, manager.state.value.themeMode)
        assertFalse(manager.state.value.dynamicColorEnabled)

        manager.setThemeMode(AppThemeMode.LIGHT)
        manager.setDynamicColorEnabled(true)
        assertEquals(AppThemeMode.LIGHT, manager.state.value.themeMode)
        assertTrue(manager.state.value.dynamicColorEnabled)

        manager.clearSecrets()
        assertEquals(AppThemeMode.LIGHT, manager.state.value.themeMode)
        assertTrue(manager.state.value.dynamicColorEnabled)
    }

    @Test
    fun piperTtsConfigValidatesEndpointAndPersists() {
        val store = InMemorySecureStore()
        val manager = EncryptedSettingsManager(store)

        // Rejects non-loopback cleartext HTTP
        assertFalse(
            manager.savePiperTtsConfig(
                enabled = true,
                endpoint = "http://192.168.1.50:5000",
                voice = "en_US-lessac-medium",
                lengthScale = 0.95f,
                fallbackToDevice = false
            ).isValid
        )
        assertFalse(manager.state.value.piperTtsEnabled)

        // Accepts loopback 127.0.0.1 and persists across reload
        assertTrue(
            manager.savePiperTtsConfig(
                enabled = true,
                endpoint = "http://127.0.0.1:5000/",
                voice = "en_US-lessac-medium",
                lengthScale = 0.95f,
                fallbackToDevice = false
            ).isValid
        )
        val reloaded = EncryptedSettingsManager(store).state.value
        assertTrue(reloaded.piperTtsEnabled)
        assertEquals("http://127.0.0.1:5000", reloaded.piperTtsEndpoint)
        assertEquals("en_US-lessac-medium", reloaded.piperTtsVoice)
        assertEquals(0.95f, reloaded.piperTtsLengthScale, 0.01f)
        assertFalse(reloaded.piperTtsFallbackToDevice)
    }
}
