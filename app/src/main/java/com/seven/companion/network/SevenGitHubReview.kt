package com.seven.companion.network

import com.seven.companion.security.EncryptedSettingsManager

interface GitHubReviewSession {
    val reviewStarted: Boolean
    val pinnedRepositories: Set<String> get() = emptySet()
    suspend fun githubInspect(
        operation: String, repo: String, path: String, ref: String?,
        query: String, base: String, offset: Int,
    ): Result<String>
}

/** Created afresh per conversation turn. Never keep pins in the shared application backend. */
internal class SevenGitHubReview(
    private val enabled: () -> Boolean,
    private val token: () -> String,
    private val installedVersion: () -> String,
    private val inspect: suspend (String, String, String, String?, String, String, String, Int) -> Result<String>,
) : GitHubReviewSession {
    constructor(settings: EncryptedSettingsManager, installedVersion: () -> String) : this(
        { settings.state.value.githubEnabled }, { settings.getGithubPat() },
        installedVersion, GitHubReadClient()::inspect
    )

    private val reviewPins = java.util.concurrent.ConcurrentHashMap<String, String>()
    override val pinnedRepositories: Set<String> get() = reviewPins.keys.toSet()
    private val reviewRefs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val comparisonRefs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override var reviewStarted = false
        private set

    override suspend fun githubInspect(
        operation: String, repo: String, path: String, ref: String?,
        query: String, base: String, offset: Int,
    ): Result<String> {
        if (!enabled()) {
            return Result.failure(SecurityException("GitHub reads unavailable for this audience or setting."))
        }
        val pat = token()
        val key = repo.trim('/').lowercase()
        fun unknown(reason: String): Result<String> =
            Result.failure(IllegalStateException("UNKNOWN $repo: $reason"))
        if (operation == "github_bootstrap") {
            reviewStarted = true
            val result = inspect(operation, repo, "", ref, pat, "", "", 0)
            val report = result.getOrElse { return result }
            val pin = GitHubReadClient.extractPin(repo, report)
                ?: return unknown("Unable to pin commit.")
            val old = reviewPins.putIfAbsent(key, pin)
            if (old != null && old != pin) return unknown("Already pinned to $old. Start a new review for a different revision.")
            reviewRefs.putIfAbsent(key, report.substringAfter(" ref=").substringBefore(" commit="))
            return Result.success("$report\nNative GitHub pin for this turn. Use repo=$repo on every read. In a new turn bootstrap repo=$repo ref=$pin to resume.\n${installedVersion()}")
        }
        if (!reviewStarted) return inspect(operation, repo, path, ref, pat, query, base, offset)
        val pin = reviewPins[key] ?: return unknown("Bootstrap this repository separately.")
        val branch = reviewRefs[key] ?: return unknown("Unresolved branch.")
        val target = when {
            ref.isNullOrBlank() || ref == pin || ref == branch || ref == "HEAD" -> pin
            "$key@$ref" in comparisonRefs -> ref
            else -> return unknown("Use the pinned ref or a comparison SHA from this repository.")
        }
        val read = inspect(operation, repo, path, target, pat, query, base, offset)
        return read.map { report ->
            if (operation in setOf("github_compare", "github_diff", "github_bisect")) {
                val metadata = report.lines().getOrNull(3).orEmpty()
                Regex("""(?:^| )(?:base|midpoint)=([a-f0-9]{40})(?: |$)""")
                    .findAll(metadata).forEach { comparisonRefs.add("$key@" + it.groupValues[1]) }
                Regex(""" midpoint=([a-f0-9]{40}) """).find(metadata)?.let {
                    comparisonRefs.add("$key@" + it.groupValues[1])
                }
            }
            val origin = if (target == pin) branch else "historical"
            report.lineSequence().joinToString("\n") { line ->
                if (line.startsWith("$repo@$target:")) "$repo@$origin@" + line.removePrefix("$repo@") else line
            }
        }
    }
}
