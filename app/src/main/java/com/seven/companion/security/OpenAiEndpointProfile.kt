package com.seven.companion.security

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.UUID

/**
 * UI-safe snapshot of a saved OpenAI-compatible endpoint profile.
 * Plaintext API keys are NEVER stored in this object or in the profile metadata JSON;
 * each key lives under its own EncryptedSharedPreferences entry (`secret_openai_profile_key_<id>`).
 */
data class OpenAiEndpointProfile(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val fallbackModels: String = "",
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = ""
)

internal data class OpenAiProfileMetadata(
    val id: String,
    val name: String,
    val endpoint: String,
    val model: String,
    val fallbackModels: String = ""
)

internal object OpenAiProfileCodec {
    const val MAX_PROFILES = 25
    const val MAX_NAME_LENGTH = 48
    const val DEFAULT_LEGACY_PROFILE_ID = "default"
    const val DEFAULT_LEGACY_PROFILE_NAME = "Default OpenAI"

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,32}$")

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val listType = Types.newParameterizedType(List::class.java, OpenAiProfileMetadata::class.java)
    private val listAdapter = moshi.adapter<List<OpenAiProfileMetadata>>(listType)

    fun isSafeProfileId(raw: String): Boolean = SAFE_ID_REGEX.matches(raw.trim())

    fun newProfileId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    fun sanitizeName(raw: String): String = raw.trim().take(MAX_NAME_LENGTH)

    fun keyStorageName(profileId: String): String {
        val cleaned = profileId.trim()
        require(isSafeProfileId(cleaned)) { "Invalid profile ID." }
        return "secret_openai_profile_key_$cleaned"
    }

    fun decode(rawJson: String): List<OpenAiProfileMetadata> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            listAdapter.fromJson(trimmed).orEmpty()
                .filter { isSafeProfileId(it.id) && it.name.isNotBlank() && it.endpoint.isNotBlank() }
                .distinctBy { it.id }
                .take(MAX_PROFILES)
        }.getOrDefault(emptyList())
    }

    fun encode(profiles: List<OpenAiProfileMetadata>): String =
        listAdapter.toJson(profiles.take(MAX_PROFILES))
}
