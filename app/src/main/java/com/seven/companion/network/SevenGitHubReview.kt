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
    private val settings: EncryptedSettingsManager,
    private val installedVersion: () -> String,
) : GitHubReviewSession {
    private val githubReadClient = GitHubReadClient()
    private val reviewPins = java.util.concurrent.ConcurrentHashMap<String, String>()
    override val pinnedRepositories: Set<String> get() = reviewPins.keys.toSet()
    private val reviewRefs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val comparisonRefs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var reviewOffice: String? = null
    override var reviewStarted = false
        private set

    override suspend fun githubInspect(
        operation: String, repo: String, path: String, ref: String?,
        query: String, base: String, offset: Int,
    ): Result<String> {
        if (!settings.state.value.githubEnabled) {
            return Result.failure(SecurityException("GitHub reads unavailable for this audience or setting."))
        }
        val pat = settings.getGithubPat()
        val office = com.seven.companion.agent.SevenOfficeSession.instance
        val key = repo.trim('/').lowercase()
        fun unknown(reason: String): Result<String> =
            Result.failure(IllegalStateException("UNKNOWN $repo: $reason"))
        if (operation == "github_bootstrap") {
            reviewStarted = true
            val id = office.reviewSessionId() ?: return unknown("PARKED. Office is off. No reads started.")
            if (reviewOffice != null && reviewOffice != id) return unknown("Office session changed. Start a new review.")
            val manifest = if (reviewOffice == null || query == "refresh") {
                office.reviewCatalog(id, refresh = query == "refresh").getOrElse { return unknown("Office manifest unavailable.") }
            } else "Office skills already loaded for this review."
            reviewOffice = id
            val result = githubReadClient.inspect(operation, repo, "", ref, pat)
            val report = result.getOrElse { return result }
            val pin = GitHubReadClient.extractPin(repo, report)
                ?: return unknown("Unable to pin commit.")
            if (id != office.reviewSessionId()) return unknown("Office session ended.")
            val old = reviewPins.putIfAbsent(key, pin)
            if (old != null && old != pin) return unknown("Already pinned to $old. Start a new review for a different revision.")
            reviewRefs.putIfAbsent(key, report.substringAfter(" ref=").substringBefore(" commit="))
            return Result.success("$report\n${installedVersion()}\n$manifest")
        }
        if (!reviewStarted) return githubReadClient.inspect(operation, repo, path, ref, pat, query, base, offset)
        if (reviewOffice == null || office.reviewSessionId() != reviewOffice) return unknown("PARKED. Office session ended.")
        val pin = reviewPins[key] ?: return unknown("Bootstrap this repository separately.")
        val branch = reviewRefs[key] ?: return unknown("Unresolved branch.")
        val target = when {
            ref.isNullOrBlank() || ref == pin || ref == branch || ref == "HEAD" -> pin
            "$key@$ref" in comparisonRefs -> ref
            else -> return unknown("Use the pinned ref or a comparison SHA from this repository.")
        }
        val read = githubReadClient.inspect(operation, repo, path, target, pat, query, base, offset)
        if (office.reviewSessionId() != reviewOffice) return unknown("PARKED. Office session ended.")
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
