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
        assertFalse(snap.elevenLabsEnabled)
        assertEquals("", snap.elevenLabsVoiceId)
        assertEquals("eleven_multilingual_v2", snap.elevenLabsModelId)
        assertTrue(snap.elevenLabsFallbackToDevice)
        assertFalse(snap.hasElevenLabsApiKey)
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
        manager.saveElevenLabsApiKey("sk_elevenlabs_secret_0006")

        assertTrue(manager.state.value.hasLlmApiKey)
        assertTrue(manager.state.value.hasSupermemoryKey)
        assertTrue(manager.state.value.hasPerplexityKey)
        assertTrue(manager.state.value.hasGithubPat)
        assertTrue(manager.state.value.hasMcpToken)
        assertTrue(manager.state.value.hasDiscordBotToken)
        assertTrue(manager.state.value.hasElevenLabsApiKey)

        manager.clearSecrets()

        val cleared = manager.state.value
        assertFalse(cleared.hasLlmApiKey)
        assertFalse(cleared.hasSupermemoryKey)
        assertEquals("sage-7", cleared.supermemoryNamespace)
        assertFalse(cleared.hasPerplexityKey)
        assertFalse(cleared.hasGithubPat)
        assertFalse(cleared.hasMcpToken)
        assertFalse(cleared.hasDiscordBotToken)
        assertFalse(cleared.hasElevenLabsApiKey)
        assertEquals("", manager.getLlmApiKey())
        assertEquals("", manager.getSupermemoryApiKey())
        assertEquals("", manager.getPerplexityApiKey())
        assertEquals("", manager.getGithubPat())
        assertEquals("", manager.getMcpAuthToken())
        assertEquals("", manager.getDiscordBotToken())
        assertEquals("", manager.getElevenLabsApiKey())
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
    fun elevenLabsApiKeySavesMasksAndClears() {
        val store = InMemorySecureStore()
        val manager = EncryptedSettingsManager(store)

        manager.saveElevenLabsApiKey("   ")
        assertFalse(manager.state.value.hasElevenLabsApiKey)
        assertEquals("", manager.getElevenLabsApiKey())

        manager.saveElevenLabsApiKey("  sk_elevenlabs_voice_987654  ")
        val saved = EncryptedSettingsManager(store)
        assertTrue(saved.state.value.hasElevenLabsApiKey)
        assertEquals("sk_••••••••654", saved.state.value.maskedElevenLabsApiKey)
        assertEquals("sk_elevenlabs_voice_987654", saved.getElevenLabsApiKey())

        saved.clearElevenLabsApiKey()
        assertFalse(saved.state.value.hasElevenLabsApiKey)
        assertFalse(saved.state.value.elevenLabsEnabled)
        assertEquals("", saved.state.value.maskedElevenLabsApiKey)
        assertEquals("", saved.getElevenLabsApiKey())
    }

    @Test
    fun elevenLabsConfigValidatesVoiceIdAndPersists() {
        val store = InMemorySecureStore()
        val manager = EncryptedSettingsManager(store)

        assertFalse(
            manager.saveElevenLabsConfig(
                enabled = true,
                voiceId = "../bad/id",
                modelId = "eleven_flash_v2_5",
                apiKey = "sk_el_1234567890",
                fallbackToDevice = false
            ).isValid
        )
        assertFalse(manager.state.value.elevenLabsEnabled)

        assertTrue(
            manager.saveElevenLabsConfig(
                enabled = true,
                voiceId = "21m00Tcm4TlvDq8ikWAM",
                modelId = "eleven_flash_v2_5",
                apiKey = "sk_el_1234567890",
                fallbackToDevice = false
            ).isValid
        )

        val reloaded = EncryptedSettingsManager(store)
        assertTrue(reloaded.state.value.elevenLabsEnabled)
        assertEquals("21m00Tcm4TlvDq8ikWAM", reloaded.state.value.elevenLabsVoiceId)
        assertEquals("eleven_flash_v2_5", reloaded.state.value.elevenLabsModelId)
        assertFalse(reloaded.state.value.elevenLabsFallbackToDevice)
        assertTrue(reloaded.state.value.hasElevenLabsApiKey)

        reloaded.clearElevenLabsApiKey()
        assertFalse(reloaded.state.value.elevenLabsEnabled)
        assertFalse(reloaded.state.value.hasElevenLabsApiKey)
    }
}
