package com.seven.companion.security

import java.net.URI

sealed class ValidationResult {
    data class Valid(val normalized: String) : ValidationResult()
    data class Invalid(val reason: String) : ValidationResult()

    val isValid: Boolean get() = this is Valid
}

object EndpointValidator {

    private val SNOWFLAKE_REGEX = Regex("^[0-9]{17,20}$")
    private val GITHUB_REPO_REGEX = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")
    private val SUPERMEMORY_NAMESPACE_REGEX = Regex("^[A-Za-z0-9._-]{1,64}$")

    /**
     * Allows strictly `https://` to any non-empty host, or `http://127.0.0.1` loopback.
     * Rejects userinfo (`user:pass@`), fragments, non-loopback `http://`, `localhost` over http,
     * and non-http(s) schemes.
     */
    fun validateEndpointUrl(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ValidationResult.Invalid("Endpoint URL cannot be empty.")
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return ValidationResult.Invalid("Malformed URL syntax.")
        }

        val scheme = uri.scheme?.lowercase()
            ?: return ValidationResult.Invalid("URL must include a scheme.")
        val host = uri.host?.lowercase()
            ?: return ValidationResult.Invalid("URL must include a valid host.")

        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return ValidationResult.Invalid("Embedded credentials in URL are not permitted.")
        }
        if (uri.port != -1 && (uri.port < 1 || uri.port > 65535)) {
            return ValidationResult.Invalid("Port out of valid range.")
        }

        return when (scheme) {
            "https" -> {
                if (host.isBlank()) {
                    ValidationResult.Invalid("Host cannot be blank.")
                } else {
                    ValidationResult.Valid(trimmed)
                }
            }
            "http" -> {
                if (host == "127.0.0.1") {
                    ValidationResult.Valid(trimmed)
                } else {
                    ValidationResult.Invalid("Cleartext HTTP is permitted only for 127.0.0.1 loopback.")
                }
            }
            else -> ValidationResult.Invalid("Only https:// or http://127.0.0.1 endpoints are allowed.")
        }
    }

    fun isValidSnowflake(raw: String): Boolean = SNOWFLAKE_REGEX.matches(raw.trim())

    fun parseSnowflakeList(raw: String): Set<String> =
        raw.split(',', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() && isValidSnowflake(it) }
            .toSet()

    fun validateSnowflakeList(raw: String): ValidationResult {
        val tokens = raw.split(',', '\n', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val invalid = tokens.firstOrNull { !isValidSnowflake(it) }
        return if (invalid != null) {
            ValidationResult.Invalid("Invalid Discord snowflake ID format.")
        } else {
            ValidationResult.Valid(tokens.joinToString(","))
        }
    }

    fun isValidGithubRepo(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true // optional default repo
        return GITHUB_REPO_REGEX.matches(trimmed) && !trimmed.contains("..")
    }

    fun validateSupermemoryNamespace(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return ValidationResult.Invalid("Supermemory namespace cannot be empty.")
        }
        if (trimmed == "." || trimmed == ".." || !SUPERMEMORY_NAMESPACE_REGEX.matches(trimmed)) {
            return ValidationResult.Invalid("Namespace may only contain letters, digits, '.', '_', or '-' (max 64 chars).")
        }
        return ValidationResult.Valid(trimmed)
    }

    fun isValidSupermemoryUrl(raw: String): Boolean {
        val validation = validateEndpointUrl(raw)
        if (validation !is ValidationResult.Valid) return false
        return try {
            val uri = URI(validation.normalized)
            uri.scheme?.equals("https", ignoreCase = true) == true &&
                uri.host?.equals("api.supermemory.ai", ignoreCase = true) == true &&
                uri.fragment == null
        } catch (_: Exception) {
            false
        }
    }

    fun validatePublicWebUrl(raw: String): ValidationResult {
        val base = validateEndpointUrl(raw)
        if (base !is ValidationResult.Valid) return base
        val uri = URI(base.normalized)
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()?.trimEnd('.')
            ?: return ValidationResult.Invalid("URL must include a valid host.")
        if (scheme != "https") {
            return ValidationResult.Invalid("Public web fetch requires https://.")
        }
        if (uri.fragment != null) {
            return ValidationResult.Invalid("URL fragments are not permitted.")
        }
        if (isPrivateOrLocalHost(host)) {
            return ValidationResult.Invalid("Private or local addresses are not allowed for web fetch.")
        }
        return base
    }

    internal fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().trim().removePrefix("[").removeSuffix("]").trimEnd('.')
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
            return true
        }
        if (host == "::1" || host == "::") {
            return true
        }
        if (host.contains(':')) {
            if (host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) {
                return true
            }
            if (host.startsWith("::ffff:")) {
                val mapped = host.removePrefix("::ffff:")
                if (mapped.isNotEmpty() && isPrivateOrLocalHost(mapped)) return true
            }
        }
        // Reject single-integer / hex / octal non-standard IP literals (e.g. 2130706433, 0x7f000001, 0177.0.0.1)
        if (host.all { it.isDigit() } || host.startsWith("0x")) {
            return true
        }
        val ipv4Parts = host.split('.')
        if (ipv4Parts.size == 4 && ipv4Parts.all { part ->
                part.isNotEmpty() && (part.all { it.isDigit() } || part.startsWith("0x"))
            }
        ) {
            if (ipv4Parts.any { it.startsWith("0x") || (it.length > 1 && it.startsWith("0")) }) {
                return true
            }
            if (ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
                val a = ipv4Parts[0].toInt()
                val b = ipv4Parts[1].toInt()
                if (a == 0 || a == 10 || a == 127) return true
                if (a == 169 && b == 254) return true
                if (a == 172 && b in 16..31) return true
                if (a == 192 && b == 168) return true
                if (a == 100 && b in 64..127) return true
            }
        }
        return false
    }
}
