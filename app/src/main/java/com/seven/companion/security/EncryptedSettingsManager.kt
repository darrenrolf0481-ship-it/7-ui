package com.seven.companion.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.seven.companion.background.SevenBackgroundPolicy
import com.seven.companion.network.ModelFallbackRouter
import com.seven.companion.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface SecureKeyValueStore {
    fun getString(key: String, default: String): String
    fun putString(key: String, value: String)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun remove(key: String)
}

class AndroidEncryptedKeyValueStore(context: Context) : SecureKeyValueStore {
    private val prefs: SharedPreferences

    init {
        val appContext = context.applicationContext
        prefs = try {
            createEncryptedPrefs(appContext)
        } catch (_: Exception) {
            // Recover from corrupted Android Keystore / Tink keyset after OS update or restore.
            // Still strictly EncryptedSharedPreferences; NEVER falls back to plaintext.
            runCatching { appContext.deleteSharedPreferences(PREFS_FILE_NAME) }
            runCatching {
                val ks = java.security.KeyStore.getInstance("AndroidKeyStore")
                ks.load(null)
                if (ks.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                    ks.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                }
            }
            createEncryptedPrefs(appContext)
        }
    }

    private fun createEncryptedPrefs(appContext: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        // Strictly EncryptedSharedPreferences backed by Android Keystore; NEVER falls back to plaintext.
        return EncryptedSharedPreferences.create(
            appContext,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun getString(key: String, default: String): String =
        prefs.getString(key, default) ?: default

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    companion object {
        private const val PREFS_FILE_NAME = "seven_encrypted_vault_prefs"
    }
}

enum class WebSearchProvider(
    val wireName: String,
    val displayLabel: String,
    val shortLabel: String,
    val requiresPerplexityKey: Boolean
) {
    FREE_WEB(
        wireName = "free_web",
        displayLabel = "Free Web (DuckDuckGo + URL Fetch)",
        shortLabel = "Free Web",
        requiresPerplexityKey = false
    ),
    OPENROUTER_SONAR(
        wireName = "openrouter_sonar",
        displayLabel = "OpenRouter (perplexity/sonar)",
        shortLabel = "OpenRouter",
        requiresPerplexityKey = false
    ),
    PERPLEXITY_SEARCH(
        wireName = "perplexity_search",
        displayLabel = "Perplexity Search API (/search)",
        shortLabel = "Pplx /search",
        requiresPerplexityKey = true
    ),
    PERPLEXITY_AGENT(
        wireName = "perplexity_agent",
        displayLabel = "Perplexity Agent API (/v1/responses)",
        shortLabel = "Pplx Agent",
        requiresPerplexityKey = true
    );

    companion object {
        fun fromWireOrDefault(raw: String?): WebSearchProvider {
            val cleaned = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireName == cleaned } ?: FREE_WEB
        }
    }
}

enum class LlmProvider(
    val wireName: String,
    val displayLabel: String,
    val shortLabel: String
) {
    OPENROUTER(
        wireName = "openrouter",
        displayLabel = "OpenRouter (Default)",
        shortLabel = "OpenRouter"
    ),
    OPENAI_COMPATIBLE(
        wireName = "openai_compatible",
        displayLabel = "OpenAI-Compatible API",
        shortLabel = "OpenAI API"
    ),
    OMNIROUTE(
        wireName = "omniroute",
        displayLabel = "OmniRoute Gateway",
        shortLabel = "OmniRoute"
    );

    companion object {
        fun fromWireOrDefault(raw: String?): LlmProvider {
            val cleaned = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireName == cleaned } ?: OPENROUTER
        }
    }
}

data class AppSettingsSnapshot(
    val llmProvider: LlmProvider = LlmProvider.OPENROUTER,
    val llmEndpoint: String = DEFAULT_LLM_ENDPOINT,
    val llmModel: String = DEFAULT_LLM_MODEL,
    val llmFallbackModels: String = DEFAULT_LLM_FALLBACK_MODELS,
    val openAiCompatEndpoint: String = DEFAULT_OPENAI_COMPAT_ENDPOINT,
    val openAiCompatModel: String = DEFAULT_OPENAI_COMPAT_MODEL,
    val openAiCompatFallbackModels: String = "",
    val hasOpenAiCompatApiKey: Boolean = false,
    val maskedOpenAiCompatApiKey: String = "",
    val openAiProfiles: List<OpenAiEndpointProfile> = emptyList(),
    val activeOpenAiProfileId: String = "",
    val omniRouteEndpoint: String = DEFAULT_OMNIROUTE_ENDPOINT,
    val omniRouteModel: String = DEFAULT_OMNIROUTE_MODEL,
    val omniRouteFallbackModels: String = "",
    val hasOmniRouteApiKey: Boolean = false,
    val maskedOmniRouteApiKey: String = "",
    val openRouterAudioEndpointUrl: String = "",
    val openRouterAudioModelId: String = "",
    val openRouterVideoEndpointUrl: String = "",
    val openRouterVideoModelId: String = "",
    val hasLlmApiKey: Boolean = false,
    val maskedLlmApiKey: String = "",

    val includeMemoryContext: Boolean = false,
    val includeJournalContext: Boolean = false,
    val associativeContextWarmingEnabled: Boolean = false,
    val legacyCoreAllowlistCsv: String = "",

    val allowAiAvatarControl: Boolean = false,
    val avatarConfigJson: String = "",

    val sensorDeviceStatusEnabled: Boolean = false,
    val sensorCoarseLocationEnabled: Boolean = false,
    val sensorSpeechTtsEnabled: Boolean = false,
    val sensorCameraSnapshotEnabled: Boolean = false,
    val sensorHapticsEnabled: Boolean = false,

    val eistTtsEnabled: Boolean = false,
    val eistTtsEndpoint: String = DEFAULT_EIST_TTS_ENDPOINT,
    val eistTtsModel: String = DEFAULT_EIST_TTS_MODEL,
    val eistTtsVoice: String = DEFAULT_EIST_TTS_VOICE,
    val hasEistTtsApiKey: Boolean = false,
    val maskedEistTtsApiKey: String = "",
    val eistTtsFallbackToLivingVoice: Boolean = true,
    val biometricVoiceModulationEnabled: Boolean = true,

    val supermemoryEnabled: Boolean = false,
    val supermemoryNamespace: String = DEFAULT_SUPERMEMORY_NAMESPACE,
    val hasSupermemoryKey: Boolean = false,
    val maskedSupermemoryKey: String = "",

    val perplexityEnabled: Boolean = false,
    val webSearchProvider: WebSearchProvider = DEFAULT_WEB_SEARCH_PROVIDER,
    val perplexityModel: String = DEFAULT_PERPLEXITY_MODEL,
    val hasPerplexityKey: Boolean = false,
    val maskedPerplexityKey: String = "",

    val githubEnabled: Boolean = false,
    val githubDefaultRepo: String = "",
    val hasGithubPat: Boolean = false,
    val maskedGithubPat: String = "",

    val mcpEnabled: Boolean = false,
    val mcpEndpointUrl: String = "",
    val hasMcpToken: Boolean = false,
    val maskedMcpToken: String = "",

    val agenticMaxRounds: Int = DEFAULT_AGENTIC_MAX_ROUNDS,
    val agenticAutoContinue: Boolean = true,

    val discordEnabled: Boolean = false,
    val hasDiscordBotToken: Boolean = false,
    val maskedDiscordBotToken: String = "",
    val discordOwnerId: String = "",
    val discordAllowedBotIds: String = "",
    val discordAllowedChannelId: String = "",
    val discordJasonChannelId: String = "",
    val discordGeneralChannelId: String = "",
    val discordPartnerBotId: String = "",
    val transcriptPolicyCore: String = "",
    val transcriptPolicyPartner: String = "",
    val transcriptPolicyGuests: String = "",

    val alwaysOnBackgroundEnabled: Boolean = false,
    val pushNotificationsEnabled: Boolean = false,
    val checkInIntervalMinutes: Int = DEFAULT_CHECK_IN_INTERVAL_MINUTES,
    val restartOnBootEnabled: Boolean = false,
    val fcmTokenRegistered: Boolean = false,

    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = false
) {
    val activeLlmEndpoint: String
        get() = when (llmProvider) {
            LlmProvider.OPENROUTER -> llmEndpoint
            LlmProvider.OPENAI_COMPATIBLE -> openAiCompatEndpoint
            LlmProvider.OMNIROUTE -> omniRouteEndpoint
        }

    val activeLlmModel: String
        get() = when (llmProvider) {
            LlmProvider.OPENROUTER -> llmModel
            LlmProvider.OPENAI_COMPATIBLE -> openAiCompatModel
            LlmProvider.OMNIROUTE -> omniRouteModel
        }

    val activeLlmFallbackModels: String
        get() = when (llmProvider) {
            LlmProvider.OPENROUTER -> llmFallbackModels
            LlmProvider.OPENAI_COMPATIBLE -> openAiCompatFallbackModels
            LlmProvider.OMNIROUTE -> omniRouteFallbackModels
        }

    val hasActiveLlmApiKey: Boolean
        get() = when (llmProvider) {
            LlmProvider.OPENROUTER -> hasLlmApiKey
            LlmProvider.OPENAI_COMPATIBLE -> hasOpenAiCompatApiKey
            LlmProvider.OMNIROUTE -> hasOmniRouteApiKey
        }

    val maskedActiveLlmApiKey: String
        get() = when (llmProvider) {
            LlmProvider.OPENROUTER -> maskedLlmApiKey
            LlmProvider.OPENAI_COMPATIBLE -> maskedOpenAiCompatApiKey
            LlmProvider.OMNIROUTE -> maskedOmniRouteApiKey
        }

    companion object {
        const val DEFAULT_LLM_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        const val DEFAULT_LLM_MODEL = ModelFallbackRouter.DEFAULT_PRIMARY_MODEL
        val DEFAULT_LLM_FALLBACK_MODELS: String = ModelFallbackRouter.DEFAULT_FALLBACK_MODELS_TEXT
        const val DEFAULT_OPENAI_COMPAT_ENDPOINT = "https://api.openai.com/v1/chat/completions"
        const val DEFAULT_OPENAI_COMPAT_MODEL = "gpt-4o-mini"
        const val DEFAULT_OMNIROUTE_ENDPOINT = "http://127.0.0.1:20128/v1/chat/completions"
        const val DEFAULT_OMNIROUTE_MODEL = "auto"
        const val SUPERMEMORY_API_BASE_URL = "https://api.supermemory.ai"
        const val DEFAULT_SUPERMEMORY_NAMESPACE = "sage-7"
        const val DEFAULT_PERPLEXITY_MODEL = "fast"
        const val DEFAULT_OPENROUTER_SEARCH_MODEL = "perplexity/sonar"
        const val OPENROUTER_CHAT_ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"
        const val PERPLEXITY_SEARCH_ENDPOINT = "https://api.perplexity.ai/search"
        const val PERPLEXITY_AGENT_ENDPOINT = "https://api.perplexity.ai/v1/responses"
        val DEFAULT_WEB_SEARCH_PROVIDER = WebSearchProvider.FREE_WEB
        const val DEFAULT_EIST_TTS_ENDPOINT = "https://speech.eist.app/v1"
        const val DEFAULT_EIST_TTS_MODEL = "eist-1"
        const val DEFAULT_EIST_TTS_VOICE = "af_heart"
        const val DEFAULT_AGENTIC_MAX_ROUNDS = 12
        const val MIN_AGENTIC_MAX_ROUNDS = 4
        const val MAX_AGENTIC_MAX_ROUNDS = 16
        const val DEFAULT_CHECK_IN_INTERVAL_MINUTES = SevenBackgroundPolicy.DEFAULT_CHECK_IN_INTERVAL_MINUTES
    }
}

class EncryptedSettingsManager(
    private val store: SecureKeyValueStore,
    private val diagnosticLog: DiagnosticLog? = null
) {

    private val _state = MutableStateFlow(migrateLegacyOpenAiIfNeeded().let { loadSnapshot() })
    val state: StateFlow<AppSettingsSnapshot> = _state.asStateFlow()

    private fun migrateLegacyOpenAiIfNeeded() {
        val existing = OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, ""))
        if (existing.isNotEmpty()) return
        val legacyEndpoint = store.getString(KEY_OPENAI_COMPAT_ENDPOINT, "").trim()
        val legacyModel = store.getString(KEY_OPENAI_COMPAT_MODEL, "").trim()
        val legacyFallbacks = store.getString(KEY_OPENAI_COMPAT_FALLBACK_MODELS, "").trim()
        val legacyKey = store.getString(KEY_OPENAI_COMPAT_API_KEY, "")
        val hasCustomLegacy = legacyKey.isNotBlank() ||
            (legacyEndpoint.isNotEmpty() && legacyEndpoint != AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT) ||
            (legacyModel.isNotEmpty() && legacyModel != AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL) ||
            legacyFallbacks.isNotEmpty()
        if (!hasCustomLegacy) return
        val id = OpenAiProfileCodec.DEFAULT_LEGACY_PROFILE_ID
        val meta = OpenAiProfileMetadata(
            id = id,
            name = OpenAiProfileCodec.DEFAULT_LEGACY_PROFILE_NAME,
            endpoint = legacyEndpoint.ifBlank { AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT },
            model = legacyModel.ifBlank { AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL },
            fallbackModels = legacyFallbacks
        )
        store.putString(KEY_OPENAI_PROFILES_JSON, OpenAiProfileCodec.encode(listOf(meta)))
        store.putString(KEY_ACTIVE_OPENAI_PROFILE_ID, id)
        if (legacyKey.isNotBlank()) {
            store.putString(OpenAiProfileCodec.keyStorageName(id), legacyKey)
        }
    }

    private fun loadSnapshot(): AppSettingsSnapshot {
        val llmKey = store.getString(KEY_LLM_API_KEY, "")
        val legacyOpenAiCompatKey = store.getString(KEY_OPENAI_COMPAT_API_KEY, "")
        val omniRouteKey = store.getString(KEY_OMNIROUTE_API_KEY, "")
        val eistKey = store.getString(KEY_EIST_TTS_API_KEY, "")
        val supermemoryKey = store.getString(KEY_SUPERMEMORY_API_KEY, "")
        val pplxKey = store.getString(KEY_PERPLEXITY_API_KEY, "")
        val ghPat = store.getString(KEY_GITHUB_PAT, "")
        val mcpTok = store.getString(KEY_MCP_AUTH_TOKEN, "")
        val discordTok = store.getString(KEY_DISCORD_BOT_TOKEN, "")

        val profileMetas = OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, ""))
        val profiles = profileMetas.map { meta ->
            val key = store.getString(OpenAiProfileCodec.keyStorageName(meta.id), "")
            OpenAiEndpointProfile(
                id = meta.id,
                name = meta.name,
                endpoint = meta.endpoint,
                model = meta.model,
                fallbackModels = meta.fallbackModels,
                hasApiKey = key.isNotBlank(),
                maskedApiKey = DiagnosticRedactor.maskSecret(key)
            )
        }
        val storedActiveProfileId = store.getString(KEY_ACTIVE_OPENAI_PROFILE_ID, "")
        val activeProfile = profiles.firstOrNull { it.id == storedActiveProfileId } ?: profiles.firstOrNull()
        val effectiveOpenAiEndpoint = activeProfile?.endpoint
            ?: store.getString(
                KEY_OPENAI_COMPAT_ENDPOINT,
                AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT
            ).ifBlank { AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_ENDPOINT }
        val effectiveOpenAiModel = activeProfile?.model
            ?: store.getString(
                KEY_OPENAI_COMPAT_MODEL,
                AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL
            ).ifBlank { AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL }
        val effectiveOpenAiFallbacks = activeProfile?.fallbackModels
            ?: store.getString(KEY_OPENAI_COMPAT_FALLBACK_MODELS, "")
        val effectiveOpenAiKey = activeProfile?.let {
            store.getString(OpenAiProfileCodec.keyStorageName(it.id), "")
        } ?: legacyOpenAiCompatKey

        val legacyAllowlistRaw = store.getString(KEY_LEGACY_CORE_ALLOWLIST, "")
        val parsedAllowlist = com.seven.companion.data.SecurityContextPolicy.parseAllowlistCsv(legacyAllowlistRaw)
        com.seven.companion.data.SecurityContextPolicy.setLegacyCoreAllowlist(parsedAllowlist)

        return AppSettingsSnapshot(
            llmProvider = LlmProvider.fromWireOrDefault(
                store.getString(KEY_LLM_PROVIDER, LlmProvider.OPENROUTER.wireName)
            ),
            llmEndpoint = store.getString(KEY_LLM_ENDPOINT, AppSettingsSnapshot.DEFAULT_LLM_ENDPOINT),
            llmModel = store.getString(KEY_LLM_MODEL, AppSettingsSnapshot.DEFAULT_LLM_MODEL),
            llmFallbackModels = store.getString(KEY_LLM_FALLBACK_MODELS, AppSettingsSnapshot.DEFAULT_LLM_FALLBACK_MODELS),
            openAiCompatEndpoint = effectiveOpenAiEndpoint,
            openAiCompatModel = effectiveOpenAiModel,
            openAiCompatFallbackModels = effectiveOpenAiFallbacks,
            hasOpenAiCompatApiKey = effectiveOpenAiKey.isNotBlank(),
            maskedOpenAiCompatApiKey = DiagnosticRedactor.maskSecret(effectiveOpenAiKey),
            openAiProfiles = profiles,
            activeOpenAiProfileId = activeProfile?.id.orEmpty(),
            omniRouteEndpoint = store.getString(
                KEY_OMNIROUTE_ENDPOINT,
                AppSettingsSnapshot.DEFAULT_OMNIROUTE_ENDPOINT
            ).ifBlank { AppSettingsSnapshot.DEFAULT_OMNIROUTE_ENDPOINT },
            omniRouteModel = store.getString(
                KEY_OMNIROUTE_MODEL,
                AppSettingsSnapshot.DEFAULT_OMNIROUTE_MODEL
            ).ifBlank { AppSettingsSnapshot.DEFAULT_OMNIROUTE_MODEL },
            omniRouteFallbackModels = store.getString(KEY_OMNIROUTE_FALLBACK_MODELS, ""),
            hasOmniRouteApiKey = omniRouteKey.isNotBlank(),
            maskedOmniRouteApiKey = DiagnosticRedactor.maskSecret(omniRouteKey),
            openRouterAudioEndpointUrl = store.getString(KEY_OPENROUTER_AUDIO_ENDPOINT, ""),
            openRouterAudioModelId = store.getString(KEY_OPENROUTER_AUDIO_MODEL, ""),
            openRouterVideoEndpointUrl = store.getString(KEY_OPENROUTER_VIDEO_ENDPOINT, ""),
            openRouterVideoModelId = store.getString(KEY_OPENROUTER_VIDEO_MODEL, ""),
            hasLlmApiKey = llmKey.isNotBlank(),
            maskedLlmApiKey = DiagnosticRedactor.maskSecret(llmKey),

            includeMemoryContext = store.getBoolean(KEY_INCLUDE_MEMORY_CONTEXT, false),
            includeJournalContext = store.getBoolean(KEY_INCLUDE_JOURNAL_CONTEXT, false),
            associativeContextWarmingEnabled = store.getBoolean(KEY_ASSOCIATIVE_CONTEXT_WARMING, false),
            legacyCoreAllowlistCsv = parsedAllowlist.sorted().joinToString(", "),

            allowAiAvatarControl = store.getBoolean(KEY_ALLOW_AI_AVATAR_CONTROL, false),
            avatarConfigJson = store.getString(KEY_AVATAR_CONFIG_JSON, ""),

            sensorDeviceStatusEnabled = store.getBoolean(KEY_SENSOR_DEVICE_STATUS, false),
            sensorCoarseLocationEnabled = store.getBoolean(KEY_SENSOR_COARSE_LOCATION, false),
            sensorSpeechTtsEnabled = store.getBoolean(KEY_SENSOR_SPEECH_TTS, false),
            sensorCameraSnapshotEnabled = store.getBoolean(KEY_SENSOR_CAMERA_SNAPSHOT, false),
            sensorHapticsEnabled = store.getBoolean(KEY_SENSOR_HAPTICS, false),

            eistTtsEnabled = store.getBoolean(KEY_EIST_TTS_ENABLED, false),
            eistTtsEndpoint = store.getString(
                KEY_EIST_TTS_ENDPOINT,
                AppSettingsSnapshot.DEFAULT_EIST_TTS_ENDPOINT
            ).ifBlank { AppSettingsSnapshot.DEFAULT_EIST_TTS_ENDPOINT },
            eistTtsModel = store.getString(
                KEY_EIST_TTS_MODEL,
                AppSettingsSnapshot.DEFAULT_EIST_TTS_MODEL
            ).ifBlank { AppSettingsSnapshot.DEFAULT_EIST_TTS_MODEL },
            eistTtsVoice = store.getString(
                KEY_EIST_TTS_VOICE,
                AppSettingsSnapshot.DEFAULT_EIST_TTS_VOICE
            ).ifBlank { AppSettingsSnapshot.DEFAULT_EIST_TTS_VOICE },
            hasEistTtsApiKey = eistKey.isNotBlank(),
            maskedEistTtsApiKey = DiagnosticRedactor.maskSecret(eistKey),
            eistTtsFallbackToLivingVoice = store.getBoolean(KEY_EIST_TTS_FALLBACK_LIVING, true),
            biometricVoiceModulationEnabled = store.getBoolean(KEY_BIOMETRIC_VOICE_MODULATION, true),

            supermemoryEnabled = store.getBoolean(KEY_SUPERMEMORY_ENABLED, false),
            supermemoryNamespace = store.getString(
                KEY_SUPERMEMORY_NAMESPACE,
                AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE
            ).ifBlank { AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE },
            hasSupermemoryKey = supermemoryKey.isNotBlank(),
            maskedSupermemoryKey = DiagnosticRedactor.maskSecret(supermemoryKey),

            perplexityEnabled = store.getBoolean(KEY_PERPLEXITY_ENABLED, false),
            webSearchProvider = WebSearchProvider.fromWireOrDefault(
                store.getString(KEY_WEB_SEARCH_PROVIDER, AppSettingsSnapshot.DEFAULT_WEB_SEARCH_PROVIDER.wireName)
            ),
            perplexityModel = store.getString(KEY_PERPLEXITY_MODEL, AppSettingsSnapshot.DEFAULT_PERPLEXITY_MODEL),
            hasPerplexityKey = pplxKey.isNotBlank(),
            maskedPerplexityKey = DiagnosticRedactor.maskSecret(pplxKey),

            githubEnabled = store.getBoolean(KEY_GITHUB_ENABLED, false),
            githubDefaultRepo = store.getString(KEY_GITHUB_DEFAULT_REPO, ""),
            hasGithubPat = ghPat.isNotBlank(),
            maskedGithubPat = DiagnosticRedactor.maskSecret(ghPat),

            mcpEnabled = store.getBoolean(KEY_MCP_ENABLED, false),
            mcpEndpointUrl = store.getString(KEY_MCP_ENDPOINT_URL, ""),
            hasMcpToken = mcpTok.isNotBlank(),
            maskedMcpToken = DiagnosticRedactor.maskSecret(mcpTok),

            agenticMaxRounds = store.getString(KEY_AGENTIC_MAX_ROUNDS, AppSettingsSnapshot.DEFAULT_AGENTIC_MAX_ROUNDS.toString())
                .toIntOrNull()
                ?.coerceIn(AppSettingsSnapshot.MIN_AGENTIC_MAX_ROUNDS, AppSettingsSnapshot.MAX_AGENTIC_MAX_ROUNDS)
                ?: AppSettingsSnapshot.DEFAULT_AGENTIC_MAX_ROUNDS,
            agenticAutoContinue = store.getBoolean(KEY_AGENTIC_AUTO_CONTINUE, true),

            discordEnabled = store.getBoolean(KEY_DISCORD_ENABLED, false),
            hasDiscordBotToken = discordTok.isNotBlank(),
            maskedDiscordBotToken = DiagnosticRedactor.maskSecret(discordTok),
            discordOwnerId = store.getString(KEY_DISCORD_OWNER_ID, ""),
            discordAllowedBotIds = store.getString(KEY_DISCORD_ALLOWED_BOT_IDS, ""),
            discordAllowedChannelId = store.getString(KEY_DISCORD_ALLOWED_CHANNEL_ID, ""),
            discordJasonChannelId = store.getString(KEY_DISCORD_JASON_CHANNEL_ID, ""),
            discordGeneralChannelId = store.getString(KEY_DISCORD_GENERAL_CHANNEL_ID, ""),
            discordPartnerBotId = store.getString(KEY_DISCORD_PARTNER_BOT_ID, ""),
            transcriptPolicyCore = store.getString(KEY_TRANSCRIPT_POLICY_CORE, ""),
            transcriptPolicyPartner = store.getString(KEY_TRANSCRIPT_POLICY_PARTNER, ""),
            transcriptPolicyGuests = store.getString(KEY_TRANSCRIPT_POLICY_GUESTS, ""),

            alwaysOnBackgroundEnabled = store.getBoolean(KEY_ALWAYS_ON_BACKGROUND, false),
            pushNotificationsEnabled = store.getBoolean(KEY_PUSH_NOTIFICATIONS_ENABLED, false),
            checkInIntervalMinutes = SevenBackgroundPolicy.normalizeIntervalMinutes(
                store.getString(
                    KEY_CHECK_IN_INTERVAL_MINUTES,
                    AppSettingsSnapshot.DEFAULT_CHECK_IN_INTERVAL_MINUTES.toString()
                ).toIntOrNull() ?: AppSettingsSnapshot.DEFAULT_CHECK_IN_INTERVAL_MINUTES
            ),
            restartOnBootEnabled = store.getBoolean(KEY_RESTART_ON_BOOT, false),
            fcmTokenRegistered = store.getBoolean(KEY_FCM_TOKEN_REGISTERED, false),

            themeMode = runCatching {
                AppThemeMode.valueOf(store.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name))
            }.getOrDefault(AppThemeMode.SYSTEM),
            dynamicColorEnabled = store.getBoolean(KEY_DYNAMIC_COLOR_ENABLED, false)
        )
    }

    private fun refresh() {
        _state.value = loadSnapshot()
    }

    fun getLlmApiKey(): String = store.getString(KEY_LLM_API_KEY, "")

    fun getOpenAiProfileApiKey(profileId: String): String {
        if (!OpenAiProfileCodec.isSafeProfileId(profileId)) return ""
        return store.getString(OpenAiProfileCodec.keyStorageName(profileId), "")
    }

    fun getOpenAiCompatApiKey(): String {
        val activeId = _state.value.activeOpenAiProfileId
        if (activeId.isNotEmpty() && OpenAiProfileCodec.isSafeProfileId(activeId)) {
            return store.getString(OpenAiProfileCodec.keyStorageName(activeId), "")
        }
        return store.getString(KEY_OPENAI_COMPAT_API_KEY, "")
    }

    fun getOmniRouteApiKey(): String = store.getString(KEY_OMNIROUTE_API_KEY, "")
    fun getActiveLlmApiKey(): String = when (_state.value.llmProvider) {
        LlmProvider.OPENROUTER -> getLlmApiKey()
        LlmProvider.OPENAI_COMPATIBLE -> getOpenAiCompatApiKey()
        LlmProvider.OMNIROUTE -> getOmniRouteApiKey()
    }
    fun getSupermemoryApiKey(): String = store.getString(KEY_SUPERMEMORY_API_KEY, "")
    fun getPerplexityApiKey(): String = store.getString(KEY_PERPLEXITY_API_KEY, "")
    fun getGithubPat(): String = store.getString(KEY_GITHUB_PAT, "")
    fun getMcpAuthToken(): String = store.getString(KEY_MCP_AUTH_TOKEN, "")
    fun getDiscordBotToken(): String = store.getString(KEY_DISCORD_BOT_TOKEN, "")

    fun setLlmProvider(provider: LlmProvider) {
        store.putString(KEY_LLM_PROVIDER, provider.wireName)
        refresh()
    }

    /**
     * Saves or updates an OpenAI-compatible endpoint profile.
     * Metadata (name, endpoint, model, fallbacks) is stored as JSON without secrets;
     * the API key is written to a separate EncryptedSharedPreferences entry per profile ID.
     */
    fun saveOpenAiProfile(
        id: String?,
        name: String,
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String = "",
        selectAsActive: Boolean = true
    ): ValidationResult {
        val cleanName = OpenAiProfileCodec.sanitizeName(name)
        if (cleanName.isEmpty()) {
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, false)
            return ValidationResult.Invalid("Enter a profile name.")
        }
        val candidate = com.seven.companion.network.OpenAiEndpointResolver.normalizeChatCompletionsUrl(endpoint)
        val validation = EndpointValidator.validateEndpointUrl(candidate)
        if (validation is ValidationResult.Invalid) {
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, false)
            return validation
        }
        val normalizedUrl = (validation as ValidationResult.Valid).normalized
        val normalizedModel = model.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_OPENAI_COMPAT_MODEL }
        val normalizedFallbacks = fallbackModels.trim()

        val current = OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, "")).toMutableList()
        val existingIdx = id?.trim()?.takeIf { OpenAiProfileCodec.isSafeProfileId(it) }
            ?.let { safeId -> current.indexOfFirst { it.id == safeId } }
            ?: -1

        val targetId = if (existingIdx >= 0) {
            current[existingIdx].id
        } else {
            if (current.size >= OpenAiProfileCodec.MAX_PROFILES) {
                diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, false)
                return ValidationResult.Invalid("Maximum of ${OpenAiProfileCodec.MAX_PROFILES} profiles reached. Delete an unused profile first.")
            }
            var generated = OpenAiProfileCodec.newProfileId()
            while (current.any { it.id == generated }) {
                generated = OpenAiProfileCodec.newProfileId()
            }
            generated
        }

        val updatedMeta = OpenAiProfileMetadata(
            id = targetId,
            name = cleanName,
            endpoint = normalizedUrl,
            model = normalizedModel,
            fallbackModels = normalizedFallbacks
        )
        if (existingIdx >= 0) {
            current[existingIdx] = updatedMeta
        } else {
            current += updatedMeta
        }
        store.putString(KEY_OPENAI_PROFILES_JSON, OpenAiProfileCodec.encode(current))

        if (!apiKey.isNullOrBlank()) {
            store.putString(OpenAiProfileCodec.keyStorageName(targetId), apiKey.trim())
        }

        val shouldActivate = selectAsActive || store.getString(KEY_ACTIVE_OPENAI_PROFILE_ID, "").isBlank()
        if (shouldActivate) {
            store.putString(KEY_ACTIVE_OPENAI_PROFILE_ID, targetId)
            syncLegacyOpenAiFieldsFromProfile(updatedMeta)
        }
        diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        refresh()
        return validation
    }

    fun selectOpenAiProfile(profileId: String): Boolean {
        val current = OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, ""))
        val target = current.firstOrNull { it.id == profileId.trim() } ?: return false
        store.putString(KEY_ACTIVE_OPENAI_PROFILE_ID, target.id)
        syncLegacyOpenAiFieldsFromProfile(target)
        refresh()
        return true
    }

    fun deleteOpenAiProfile(profileId: String): Boolean {
        val cleaned = profileId.trim()
        if (!OpenAiProfileCodec.isSafeProfileId(cleaned)) return false
        val current = OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, "")).toMutableList()
        val removed = current.removeAll { it.id == cleaned }
        if (!removed) return false

        store.remove(OpenAiProfileCodec.keyStorageName(cleaned))
        store.putString(KEY_OPENAI_PROFILES_JSON, OpenAiProfileCodec.encode(current))

        val activeId = store.getString(KEY_ACTIVE_OPENAI_PROFILE_ID, "")
        if (activeId == cleaned) {
            val next = current.firstOrNull()
            if (next != null) {
                store.putString(KEY_ACTIVE_OPENAI_PROFILE_ID, next.id)
                syncLegacyOpenAiFieldsFromProfile(next)
            } else {
                store.remove(KEY_ACTIVE_OPENAI_PROFILE_ID)
                store.remove(KEY_OPENAI_COMPAT_ENDPOINT)
                store.remove(KEY_OPENAI_COMPAT_MODEL)
                store.remove(KEY_OPENAI_COMPAT_FALLBACK_MODELS)
                store.remove(KEY_OPENAI_COMPAT_API_KEY)
            }
        }
        refresh()
        return true
    }

    fun clearOpenAiProfileApiKey(profileId: String) {
        val cleaned = profileId.trim()
        if (!OpenAiProfileCodec.isSafeProfileId(cleaned)) return
        store.remove(OpenAiProfileCodec.keyStorageName(cleaned))
        if (store.getString(KEY_ACTIVE_OPENAI_PROFILE_ID, "") == cleaned) {
            store.remove(KEY_OPENAI_COMPAT_API_KEY)
        }
        refresh()
    }

    private fun syncLegacyOpenAiFieldsFromProfile(meta: OpenAiProfileMetadata) {
        store.putString(KEY_OPENAI_COMPAT_ENDPOINT, meta.endpoint)
        store.putString(KEY_OPENAI_COMPAT_MODEL, meta.model)
        store.putString(KEY_OPENAI_COMPAT_FALLBACK_MODELS, meta.fallbackModels)
        val profileKey = store.getString(OpenAiProfileCodec.keyStorageName(meta.id), "")
        if (profileKey.isNotBlank()) {
            store.putString(KEY_OPENAI_COMPAT_API_KEY, profileKey)
        } else {
            store.remove(KEY_OPENAI_COMPAT_API_KEY)
        }
    }

    fun saveOpenAiCompatConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null
    ): ValidationResult {
        val activeId = _state.value.activeOpenAiProfileId.takeIf { it.isNotEmpty() }
        val existingName = activeId?.let { id ->
            _state.value.openAiProfiles.firstOrNull { it.id == id }?.name
        } ?: OpenAiProfileCodec.DEFAULT_LEGACY_PROFILE_NAME
        val existingFallbacks = activeId?.let { id ->
            _state.value.openAiProfiles.firstOrNull { it.id == id }?.fallbackModels
        }.orEmpty()
        return saveOpenAiProfile(
            id = activeId,
            name = existingName,
            endpoint = endpoint,
            model = model,
            apiKey = apiKey,
            fallbackModels = fallbackModels ?: existingFallbacks,
            selectAsActive = true
        )
    }

    fun saveOmniRouteConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null
    ): ValidationResult {
        val raw = endpoint.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_OMNIROUTE_ENDPOINT }
        val candidate = com.seven.companion.network.OpenAiEndpointResolver.normalizeChatCompletionsUrl(raw)
        val validation = EndpointValidator.validateEndpointUrl(candidate)
        if (validation is ValidationResult.Invalid) {
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, false)
            return validation
        }
        store.putString(KEY_OMNIROUTE_ENDPOINT, (validation as ValidationResult.Valid).normalized)
        store.putString(KEY_OMNIROUTE_MODEL, model.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_OMNIROUTE_MODEL })
        if (fallbackModels != null) {
            store.putString(KEY_OMNIROUTE_FALLBACK_MODELS, fallbackModels.trim())
        }
        if (!apiKey.isNullOrBlank()) {
            store.putString(KEY_OMNIROUTE_API_KEY, apiKey.trim())
        }
        diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        refresh()
        return validation
    }

    fun saveLlmConfig(
        endpoint: String,
        model: String,
        apiKey: String?,
        fallbackModels: String? = null,
        openRouterAudioEndpointUrl: String? = null,
        openRouterAudioModelId: String? = null,
        openRouterVideoEndpointUrl: String? = null,
        openRouterVideoModelId: String? = null
    ): ValidationResult {
        val validation = EndpointValidator.validateEndpointUrl(endpoint)
        if (validation is ValidationResult.Invalid) {
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, false)
            return validation
        }
        val rawAudioEndpoint = openRouterAudioEndpointUrl?.trim()
        val normalizedAudioEndpoint = if (rawAudioEndpoint == null) {
            null
        } else if (rawAudioEndpoint.isEmpty()) {
            ""
        } else {
            val audioValidation = EndpointValidator.validateEndpointUrl(rawAudioEndpoint)
            if (audioValidation is ValidationResult.Invalid) {
                return ValidationResult.Invalid("Audio endpoint: ${audioValidation.reason}")
            }
            (audioValidation as ValidationResult.Valid).normalized
        }
        val rawVideoEndpoint = openRouterVideoEndpointUrl?.trim()
        val normalizedVideoEndpoint = if (rawVideoEndpoint == null) {
            null
        } else if (rawVideoEndpoint.isEmpty()) {
            ""
        } else {
            val videoValidation = EndpointValidator.validateEndpointUrl(rawVideoEndpoint)
            if (videoValidation is ValidationResult.Invalid) {
                return ValidationResult.Invalid("Video endpoint: ${videoValidation.reason}")
            }
            (videoValidation as ValidationResult.Valid).normalized
        }
        store.putString(KEY_LLM_ENDPOINT, (validation as ValidationResult.Valid).normalized)
        store.putString(KEY_LLM_MODEL, model.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_LLM_MODEL })
        if (fallbackModels != null) {
            store.putString(KEY_LLM_FALLBACK_MODELS, fallbackModels.trim())
        }
        if (normalizedAudioEndpoint != null) {
            store.putString(KEY_OPENROUTER_AUDIO_ENDPOINT, normalizedAudioEndpoint)
        }
        if (openRouterAudioModelId != null) {
            store.putString(KEY_OPENROUTER_AUDIO_MODEL, openRouterAudioModelId.trim())
        }
        if (normalizedVideoEndpoint != null) {
            store.putString(KEY_OPENROUTER_VIDEO_ENDPOINT, normalizedVideoEndpoint)
        }
        if (openRouterVideoModelId != null) {
            store.putString(KEY_OPENROUTER_VIDEO_MODEL, openRouterVideoModelId.trim())
        }
        if (!apiKey.isNullOrBlank()) {
            store.putString(KEY_LLM_API_KEY, apiKey.trim())
        }
        diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        refresh()
        return validation
    }

    fun setIncludeMemoryContext(enabled: Boolean) {
        store.putBoolean(KEY_INCLUDE_MEMORY_CONTEXT, enabled)
        refresh()
    }

    fun setIncludeJournalContext(enabled: Boolean) {
        store.putBoolean(KEY_INCLUDE_JOURNAL_CONTEXT, enabled)
        refresh()
    }

    fun setLegacyCoreAllowlist(rawCsv: String) {
        val normalized = com.seven.companion.data.SecurityContextPolicy.parseAllowlistCsv(rawCsv)
            .sorted()
            .joinToString(", ")
        store.putString(KEY_LEGACY_CORE_ALLOWLIST, normalized)
        refresh()
    }

    fun setAllowAiAvatarControl(enabled: Boolean) {
        store.putBoolean(KEY_ALLOW_AI_AVATAR_CONTROL, enabled)
        refresh()
    }

    fun setAssociativeContextWarmingEnabled(enabled: Boolean) {
        store.putBoolean(KEY_ASSOCIATIVE_CONTEXT_WARMING, enabled)
        refresh()
    }

    fun saveAvatarConfigJson(json: String) {
        store.putString(KEY_AVATAR_CONFIG_JSON, json)
        refresh()
    }

    fun setSensorDeviceStatus(enabled: Boolean) {
        store.putBoolean(KEY_SENSOR_DEVICE_STATUS, enabled)
        refresh()
    }

    fun setSensorCoarseLocation(enabled: Boolean) {
        store.putBoolean(KEY_SENSOR_COARSE_LOCATION, enabled)
        refresh()
    }

    fun setSensorSpeechTts(enabled: Boolean) {
        store.putBoolean(KEY_SENSOR_SPEECH_TTS, enabled)
        refresh()
    }

    fun setSensorCameraSnapshot(enabled: Boolean) {
        store.putBoolean(KEY_SENSOR_CAMERA_SNAPSHOT, enabled)
        refresh()
    }

    fun setSensorHaptics(enabled: Boolean) {
        store.putBoolean(KEY_SENSOR_HAPTICS, enabled)
        refresh()
    }

    fun getEistTtsApiKey(): String = store.getString(KEY_EIST_TTS_API_KEY, "")

    fun saveEistTtsConfig(
        enabled: Boolean,
        endpoint: String,
        model: String,
        voice: String,
        apiKey: String?,
        fallbackToLivingVoice: Boolean
    ): ValidationResult {
        val candidate = endpoint.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_EIST_TTS_ENDPOINT }
        val validation = EndpointValidator.validateEndpointUrl(candidate)
        if (validation is ValidationResult.Invalid) {
            return validation
        }
        val normalized = (validation as ValidationResult.Valid).normalized.trimEnd('/')
        store.putBoolean(KEY_EIST_TTS_ENABLED, enabled)
        store.putString(KEY_EIST_TTS_ENDPOINT, normalized)
        store.putString(KEY_EIST_TTS_MODEL, model.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_EIST_TTS_MODEL })
        store.putString(KEY_EIST_TTS_VOICE, voice.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_EIST_TTS_VOICE })
        store.putBoolean(KEY_EIST_TTS_FALLBACK_LIVING, fallbackToLivingVoice)
        if (!apiKey.isNullOrBlank()) {
            store.putString(KEY_EIST_TTS_API_KEY, apiKey.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
        return ValidationResult.Valid(normalized)
    }

    fun setBiometricVoiceModulation(enabled: Boolean) {
        store.putBoolean(KEY_BIOMETRIC_VOICE_MODULATION, enabled)
        refresh()
    }

    fun saveSupermemoryConfig(enabled: Boolean, namespace: String, apiKey: String?): ValidationResult {
        val normalizedNs = namespace.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_SUPERMEMORY_NAMESPACE }
        val validation = EndpointValidator.validateSupermemoryNamespace(normalizedNs)
        if (validation is ValidationResult.Invalid) {
            return validation
        }
        store.putBoolean(KEY_SUPERMEMORY_ENABLED, enabled)
        store.putString(KEY_SUPERMEMORY_NAMESPACE, (validation as ValidationResult.Valid).normalized)
        if (!apiKey.isNullOrBlank()) {
            store.putString(KEY_SUPERMEMORY_API_KEY, apiKey.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
        return validation
    }

    fun savePerplexityConfig(
        enabled: Boolean,
        model: String,
        apiKey: String?,
        provider: WebSearchProvider = _state.value.webSearchProvider
    ) {
        store.putBoolean(KEY_PERPLEXITY_ENABLED, enabled)
        store.putString(KEY_WEB_SEARCH_PROVIDER, provider.wireName)
        store.putString(KEY_PERPLEXITY_MODEL, model.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_PERPLEXITY_MODEL })
        if (!apiKey.isNullOrBlank()) {
            store.putString(KEY_PERPLEXITY_API_KEY, apiKey.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
    }

    fun saveGithubConfig(enabled: Boolean, defaultRepo: String, pat: String?): ValidationResult {
        val repo = defaultRepo.trim()
        if (!EndpointValidator.isValidGithubRepo(repo)) {
            return ValidationResult.Invalid("Default repo must be owner/repo format.")
        }
        store.putBoolean(KEY_GITHUB_ENABLED, enabled)
        store.putString(KEY_GITHUB_DEFAULT_REPO, repo)
        if (!pat.isNullOrBlank()) {
            store.putString(KEY_GITHUB_PAT, pat.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
        return ValidationResult.Valid(repo)
    }

    fun saveMcpConfig(enabled: Boolean, endpointUrl: String, authToken: String?): ValidationResult {
        val trimmed = endpointUrl.trim()
        if (enabled || trimmed.isNotEmpty()) {
            val validation = EndpointValidator.validateEndpointUrl(trimmed)
            if (validation is ValidationResult.Invalid) return validation
            store.putString(KEY_MCP_ENDPOINT_URL, (validation as ValidationResult.Valid).normalized)
        } else {
            store.putString(KEY_MCP_ENDPOINT_URL, "")
        }
        store.putBoolean(KEY_MCP_ENABLED, enabled)
        if (!authToken.isNullOrBlank()) {
            store.putString(KEY_MCP_AUTH_TOKEN, authToken.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
        return ValidationResult.Valid(trimmed)
    }

    fun saveAgenticConfig(maxRounds: Int, autoContinue: Boolean) {
        val clamped = maxRounds.coerceIn(
            AppSettingsSnapshot.MIN_AGENTIC_MAX_ROUNDS,
            AppSettingsSnapshot.MAX_AGENTIC_MAX_ROUNDS
        )
        store.putString(KEY_AGENTIC_MAX_ROUNDS, clamped.toString())
        store.putBoolean(KEY_AGENTIC_AUTO_CONTINUE, autoContinue)
        refresh()
    }

    fun saveDiscordConfig(
        enabled: Boolean,
        botToken: String?,
        ownerId: String,
        allowedBotIds: String,
        allowedChannelId: String,
        jasonChannelId: String = "",
        generalChannelId: String = state.value.discordGeneralChannelId,
        partnerBotId: String = state.value.discordPartnerBotId,
        transcriptCore: String = state.value.transcriptPolicyCore,
        transcriptPartner: String = state.value.transcriptPolicyPartner,
        transcriptGuests: String = state.value.transcriptPolicyGuests
    ): ValidationResult {
        val owner = ownerId.trim()
        if (enabled && owner.isEmpty()) {
            return ValidationResult.Invalid("Enter an Owner User ID before starting the Discord bridge.")
        }
        if (owner.isNotEmpty() && !EndpointValidator.isValidSnowflake(owner)) {
            return ValidationResult.Invalid("Owner User ID must be a valid Discord snowflake (17–20 digits).")
        }
        val channelValidation = EndpointValidator.validateSnowflakeList(allowedChannelId)
        if (channelValidation is ValidationResult.Invalid) {
            return ValidationResult.Invalid("Allowed Channel IDs must be comma-separated Discord snowflakes (17–20 digits).")
        }
        val jasonValidation = EndpointValidator.validateSnowflakeList(jasonChannelId)
        if (jasonValidation is ValidationResult.Invalid) {
            return ValidationResult.Invalid("Jason Channel ID must be a valid Discord snowflake (17–20 digits).")
        }
        val botsValidation = EndpointValidator.validateSnowflakeList(allowedBotIds)
        if (botsValidation is ValidationResult.Invalid) {
            return botsValidation
        }
        val genTrim = generalChannelId.trim()
        val partnerTrim = partnerBotId.trim()
        if (genTrim.isNotEmpty() || partnerTrim.isNotEmpty()) {
            val rooms = com.seven.companion.discord.ConversationRooms(genTrim, partnerTrim)
            if (!rooms.valid(false)) {
                return ValidationResult.Invalid("General channel ID and Mama bot ID must be distinct 16–20 digit snowflakes.")
            }
            val jasonSet = com.seven.companion.discord.DiscordBridgePolicy.parseChannelIds(jasonChannelId)
            if (genTrim in jasonSet) {
                return ValidationResult.Invalid("General channel ID cannot match Jason's Sanctuary Channel ID.")
            }
        }
        val coreTrim = transcriptCore.trim()
        val tpPartnerTrim = transcriptPartner.trim()
        val guestsTrim = transcriptGuests.trim()
        val pairOk = (coreTrim.isEmpty() && tpPartnerTrim.isEmpty()) ||
            (com.seven.companion.discord.TranscriptPolicy.id(coreTrim) &&
                com.seven.companion.discord.TranscriptPolicy.id(tpPartnerTrim))
        if (!pairOk) {
            return ValidationResult.Invalid("Private team channel ID and partner bot ID must both be valid snowflakes or both blank.")
        }
        val jasonSetForCore = com.seven.companion.discord.DiscordBridgePolicy.parseChannelIds(jasonChannelId)
        if (coreTrim.isNotEmpty() && coreTrim in jasonSetForCore) {
            return ValidationResult.Invalid("Private team channel ID cannot match Jason's Sanctuary Channel ID.")
        }
        val guestsOk = guestsTrim.lines().filter { it.isNotBlank() }.all { line ->
            val parts = line.trim().split(':')
            parts.size == 2 && parts.all { com.seven.companion.discord.TranscriptPolicy.id(it) } &&
                parts.first() != coreTrim && parts.first() !in jasonSetForCore
        }
        if (!guestsOk) {
            return ValidationResult.Invalid("Guest scopes must be channelID:userID per line (16–20 digits) and separate from Jason/team rooms.")
        }

        store.putBoolean(KEY_DISCORD_ENABLED, enabled)
        store.putString(KEY_DISCORD_OWNER_ID, owner)
        store.putString(KEY_DISCORD_ALLOWED_BOT_IDS, (botsValidation as ValidationResult.Valid).normalized)
        store.putString(KEY_DISCORD_ALLOWED_CHANNEL_ID, (channelValidation as ValidationResult.Valid).normalized)
        store.putString(KEY_DISCORD_JASON_CHANNEL_ID, (jasonValidation as ValidationResult.Valid).normalized)
        store.putString(KEY_DISCORD_GENERAL_CHANNEL_ID, genTrim)
        store.putString(KEY_DISCORD_PARTNER_BOT_ID, partnerTrim)
        store.putString(KEY_TRANSCRIPT_POLICY_CORE, coreTrim)
        store.putString(KEY_TRANSCRIPT_POLICY_PARTNER, tpPartnerTrim)
        store.putString(KEY_TRANSCRIPT_POLICY_GUESTS, guestsTrim)
        if (!botToken.isNullOrBlank()) {
            store.putString(KEY_DISCORD_BOT_TOKEN, botToken.trim())
            diagnosticLog?.record(DiagnosticAction.SECRETS_SAVED, true)
        }
        refresh()
        return ValidationResult.Valid(owner)
    }

    fun migrateDiscordRoomsIfNeeded(general: String, partner: String) {
        if (state.value.discordGeneralChannelId.isBlank() && state.value.discordPartnerBotId.isBlank() &&
            (general.isNotBlank() || partner.isNotBlank())
        ) {
            store.putString(KEY_DISCORD_GENERAL_CHANNEL_ID, general.trim())
            store.putString(KEY_DISCORD_PARTNER_BOT_ID, partner.trim())
            refresh()
        }
    }

    fun migrateTranscriptPolicyIfNeeded(core: String, partner: String, guests: String) {
        if (state.value.transcriptPolicyCore.isBlank() &&
            state.value.transcriptPolicyPartner.isBlank() &&
            state.value.transcriptPolicyGuests.isBlank() &&
            (core.isNotBlank() || partner.isNotBlank() || guests.isNotBlank())
        ) {
            store.putString(KEY_TRANSCRIPT_POLICY_CORE, core.trim())
            store.putString(KEY_TRANSCRIPT_POLICY_PARTNER, partner.trim())
            store.putString(KEY_TRANSCRIPT_POLICY_GUESTS, guests.trim())
            refresh()
        }
    }

    fun setDiscordEnabled(enabled: Boolean) {
        store.putBoolean(KEY_DISCORD_ENABLED, enabled)
        refresh()
    }

    fun setAlwaysOnBackgroundEnabled(enabled: Boolean) {
        store.putBoolean(KEY_ALWAYS_ON_BACKGROUND, enabled)
        refresh()
    }

    fun setPushNotificationsEnabled(enabled: Boolean) {
        store.putBoolean(KEY_PUSH_NOTIFICATIONS_ENABLED, enabled)
        refresh()
    }

    fun setCheckInIntervalMinutes(minutes: Int) {
        val normalized = SevenBackgroundPolicy.normalizeIntervalMinutes(minutes)
        store.putString(KEY_CHECK_IN_INTERVAL_MINUTES, normalized.toString())
        refresh()
    }

    fun setRestartOnBootEnabled(enabled: Boolean) {
        store.putBoolean(KEY_RESTART_ON_BOOT, enabled)
        refresh()
    }

    fun setFcmTokenRegistered(registered: Boolean) {
        store.putBoolean(KEY_FCM_TOKEN_REGISTERED, registered)
        refresh()
    }

    fun setThemeMode(mode: AppThemeMode) {
        store.putString(KEY_THEME_MODE, mode.name)
        refresh()
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        store.putBoolean(KEY_DYNAMIC_COLOR_ENABLED, enabled)
        refresh()
    }

    fun clearLlmApiKey() {
        store.remove(KEY_LLM_API_KEY)
        refresh()
    }

    fun clearOpenAiCompatApiKey() {
        val activeId = _state.value.activeOpenAiProfileId
        if (activeId.isNotEmpty() && OpenAiProfileCodec.isSafeProfileId(activeId)) {
            store.remove(OpenAiProfileCodec.keyStorageName(activeId))
        }
        store.remove(KEY_OPENAI_COMPAT_API_KEY)
        refresh()
    }

    fun clearOmniRouteApiKey() {
        store.remove(KEY_OMNIROUTE_API_KEY)
        refresh()
    }

    fun clearSupermemoryApiKey() {
        store.remove(KEY_SUPERMEMORY_API_KEY)
        refresh()
    }

    fun clearPerplexityApiKey() {
        store.remove(KEY_PERPLEXITY_API_KEY)
        refresh()
    }

    fun clearGithubPat() {
        store.remove(KEY_GITHUB_PAT)
        refresh()
    }

    fun clearMcpAuthToken() {
        store.remove(KEY_MCP_AUTH_TOKEN)
        refresh()
    }

    fun clearDiscordBotToken() {
        store.remove(KEY_DISCORD_BOT_TOKEN)
        store.putBoolean(KEY_DISCORD_ENABLED, false)
        refresh()
    }

    fun clearSecrets() {
        store.remove(KEY_LLM_API_KEY)
        store.remove(KEY_OPENAI_COMPAT_API_KEY)
        OpenAiProfileCodec.decode(store.getString(KEY_OPENAI_PROFILES_JSON, "")).forEach { meta ->
            store.remove(OpenAiProfileCodec.keyStorageName(meta.id))
        }
        store.remove(KEY_OMNIROUTE_API_KEY)
        store.remove(KEY_EIST_TTS_API_KEY)
        store.putBoolean(KEY_EIST_TTS_ENABLED, false)
        store.remove(KEY_SUPERMEMORY_API_KEY)
        store.remove(KEY_PERPLEXITY_API_KEY)
        store.remove(KEY_GITHUB_PAT)
        store.remove(KEY_MCP_AUTH_TOKEN)
        store.remove(KEY_DISCORD_BOT_TOKEN)
        store.putBoolean(KEY_DISCORD_ENABLED, false)
        diagnosticLog?.record(DiagnosticAction.SECRETS_CLEARED, true)
        refresh()
    }

    companion object {
        private const val KEY_LLM_PROVIDER = "llm_provider"
        private const val KEY_LLM_ENDPOINT = "llm_endpoint"
        private const val KEY_LLM_MODEL = "llm_model"
        private const val KEY_LLM_FALLBACK_MODELS = "llm_fallback_models"
        private const val KEY_OPENAI_COMPAT_ENDPOINT = "openai_compat_endpoint"
        private const val KEY_OPENAI_COMPAT_MODEL = "openai_compat_model"
        private const val KEY_OPENAI_COMPAT_FALLBACK_MODELS = "openai_compat_fallback_models"
        private const val KEY_OPENAI_COMPAT_API_KEY = "secret_openai_compat_api_key"
        private const val KEY_OPENAI_PROFILES_JSON = "openai_endpoint_profiles_json"
        private const val KEY_ACTIVE_OPENAI_PROFILE_ID = "openai_active_profile_id"
        private const val KEY_OMNIROUTE_ENDPOINT = "omniroute_endpoint"
        private const val KEY_OMNIROUTE_MODEL = "omniroute_model"
        private const val KEY_OMNIROUTE_FALLBACK_MODELS = "omniroute_fallback_models"
        private const val KEY_OMNIROUTE_API_KEY = "secret_omniroute_api_key"
        private const val KEY_OPENROUTER_AUDIO_ENDPOINT = "openrouter_audio_endpoint_url"
        private const val KEY_OPENROUTER_AUDIO_MODEL = "openrouter_audio_model_id"
        private const val KEY_OPENROUTER_VIDEO_ENDPOINT = "openrouter_video_endpoint_url"
        private const val KEY_OPENROUTER_VIDEO_MODEL = "openrouter_video_model_id"
        private const val KEY_LLM_API_KEY = "secret_llm_api_key"

        private const val KEY_INCLUDE_MEMORY_CONTEXT = "ctx_include_memory"
        private const val KEY_INCLUDE_JOURNAL_CONTEXT = "ctx_include_journal"
        private const val KEY_ASSOCIATIVE_CONTEXT_WARMING = "associative_context_warming_enabled"
        private const val KEY_LEGACY_CORE_ALLOWLIST = "ctx_legacy_core_allowlist"

        private const val KEY_ALLOW_AI_AVATAR_CONTROL = "avatar_allow_ai"
        private const val KEY_AVATAR_CONFIG_JSON = "avatar_config_json"

        private const val KEY_SENSOR_DEVICE_STATUS = "sensor_device_status"
        private const val KEY_SENSOR_COARSE_LOCATION = "sensor_coarse_location"
        private const val KEY_SENSOR_SPEECH_TTS = "sensor_speech_tts"
        private const val KEY_SENSOR_CAMERA_SNAPSHOT = "sensor_camera_snapshot"
        private const val KEY_SENSOR_HAPTICS = "sensor_haptics_enabled"

        private const val KEY_EIST_TTS_ENABLED = "tts_eist_enabled"
        private const val KEY_EIST_TTS_ENDPOINT = "tts_eist_endpoint"
        private const val KEY_EIST_TTS_MODEL = "tts_eist_model"
        private const val KEY_EIST_TTS_VOICE = "tts_eist_voice"
        private const val KEY_EIST_TTS_API_KEY = "secret_eist_tts_api_key"
        private const val KEY_EIST_TTS_FALLBACK_LIVING = "tts_eist_fallback_living"
        private const val KEY_BIOMETRIC_VOICE_MODULATION = "tts_biometric_modulation_enabled"

        private const val KEY_SUPERMEMORY_ENABLED = "tool_supermemory_enabled"
        private const val KEY_SUPERMEMORY_NAMESPACE = "tool_supermemory_namespace"
        private const val KEY_SUPERMEMORY_API_KEY = "secret_supermemory_api_key"

        private const val KEY_PERPLEXITY_ENABLED = "tool_perplexity_enabled"
        private const val KEY_WEB_SEARCH_PROVIDER = "tool_web_search_provider"
        private const val KEY_PERPLEXITY_MODEL = "tool_perplexity_model"
        private const val KEY_PERPLEXITY_API_KEY = "secret_perplexity_api_key"

        private const val KEY_GITHUB_ENABLED = "tool_github_enabled"
        private const val KEY_GITHUB_DEFAULT_REPO = "tool_github_default_repo"
        private const val KEY_GITHUB_PAT = "secret_github_pat"

        private const val KEY_MCP_ENABLED = "tool_mcp_enabled"
        private const val KEY_MCP_ENDPOINT_URL = "tool_mcp_endpoint_url"
        private const val KEY_MCP_AUTH_TOKEN = "secret_mcp_auth_token"

        private const val KEY_AGENTIC_MAX_ROUNDS = "agentic_max_rounds"
        private const val KEY_AGENTIC_AUTO_CONTINUE = "agentic_auto_continue"

        private const val KEY_DISCORD_ENABLED = "discord_enabled"
        private const val KEY_DISCORD_BOT_TOKEN = "secret_discord_bot_token"
        private const val KEY_DISCORD_OWNER_ID = "discord_owner_id"
        private const val KEY_DISCORD_ALLOWED_BOT_IDS = "discord_allowed_bot_ids"
        private const val KEY_DISCORD_ALLOWED_CHANNEL_ID = "discord_allowed_channel_id"
        private const val KEY_DISCORD_JASON_CHANNEL_ID = "discord_jason_channel_id"
        private const val KEY_DISCORD_GENERAL_CHANNEL_ID = "discord_general_channel_id"
        private const val KEY_DISCORD_PARTNER_BOT_ID = "discord_partner_bot_id"
        private const val KEY_TRANSCRIPT_POLICY_CORE = "transcript_policy_core"
        private const val KEY_TRANSCRIPT_POLICY_PARTNER = "transcript_policy_partner"
        private const val KEY_TRANSCRIPT_POLICY_GUESTS = "transcript_policy_guests"

        private const val KEY_ALWAYS_ON_BACKGROUND = "bg_always_on_enabled"
        private const val KEY_PUSH_NOTIFICATIONS_ENABLED = "bg_push_notifications_enabled"
        private const val KEY_CHECK_IN_INTERVAL_MINUTES = "bg_check_in_interval_minutes"
        private const val KEY_RESTART_ON_BOOT = "bg_restart_on_boot"
        private const val KEY_FCM_TOKEN_REGISTERED = "bg_fcm_token_registered"

        private const val KEY_THEME_MODE = "ui_theme_mode"
        private const val KEY_DYNAMIC_COLOR_ENABLED = "ui_dynamic_color_enabled"
    }
}
