package com.seven.companion.network

import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.IsoDates
import com.seven.companion.data.SevenRepository
import com.seven.companion.sensors.HapticFeedbackManager
import com.seven.companion.sensors.PhoneSensorsManager
import java.time.LocalDate
import java.util.Locale

class SevenToolExecutionBackend(
    private val repository: SevenRepository,
    private val sensorsManager: PhoneSensorsManager,
    private val hapticFeedbackManager: HapticFeedbackManager,
    private val externalToolClients: ExternalToolClients,
    private val documentStorageManager: DocumentStorageManager? = null,
    private val appContext: android.content.Context? = null,
    private val bioContextProvider: () -> String = { "" }
) : ToolExecutionBackend {

    override suspend fun getLiveBioContext(): String = bioContextProvider()

    override suspend fun getPinnedAndRecentMemories(): String =
        getPinnedAndRecentMemories(MemoryAudience.OWNER_PRIVATE)

    override suspend fun getPinnedAndRecentMemories(audience: MemoryAudience): String {
        val all = repository.getAllMemoriesSnapshot()
        var excludedCount = 0
        val eligible = all.filter { m ->
            val decision = com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                id = m.id,
                provenanceRaw = m.provenance,
                isQuarantined = m.isQuarantined
            )
            val ok = decision !is com.seven.companion.data.EligibilityDecision.Exclude &&
                isMemoryVisibleForAudience(m.title, m.tags, audience)
            if (!ok) excludedCount++
            ok
        }
        val pinned = eligible.filter { it.pinned }.take(10)
        val recent = eligible.filterNot { it.pinned }.take(5)
        val combined = pinned + recent
        var truncatedCount = 0
        var identityCoreCount = 0
        val formatted = if (combined.isEmpty()) {
            ""
        } else {
            combined.joinToString("\n") { m ->
                val tagInfo = if (m.tags.isNotBlank()) " [${m.tags}]" else ""
                val lowerTags = m.tags.split(',').map { it.trim().lowercase(Locale.US) }.toSet()
                if (lowerTags.any { it in PUBLIC_IDENTITY_TAGS }) identityCoreCount++
                val pinMark = if (m.pinned) "[PINNED] " else ""
                val labelPrefix = if (m.provenance == com.seven.companion.data.Provenance.TRANSCRIPT.name) {
                    "[RAW TRANSCRIPT — NOT VERIFIED FACT] "
                } else {
                    ""
                }
                val truncated = com.seven.companion.data.SecurityContextPolicy.formatWithTruncationMarker(
                    id = m.id,
                    body = m.body,
                    maxChars = com.seven.companion.data.SecurityContextPolicy.MAX_MEMORY_PROMPT_CHARS,
                    readToolName = "memory_read"
                )
                if (truncated.truncated) truncatedCount++
                "- $labelPrefix$pinMark${m.title}$tagInfo: ${truncated.text}"
            }
        }
        if (com.seven.companion.security.InferencePathDiagnostics.enabled) {
            com.seven.companion.security.InferencePathDiagnostics.lastMemoryStats =
                com.seven.companion.security.MemoryContextStats(
                    available = true,
                    eligible = eligible.size,
                    excluded = excludedCount,
                    selected = combined.size,
                    truncated = truncatedCount,
                    identityCore = identityCoreCount
                )
        }
        return formatted
    }

    override suspend fun getRecentJournals(): String {
        val recent = repository.getRecentJournalsSnapshot(5).filter { j ->
            com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                id = j.date,
                provenanceRaw = j.provenance,
                isQuarantined = j.isQuarantined
            ) !is com.seven.companion.data.EligibilityDecision.Exclude
        }
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { j ->
            val truncated = com.seven.companion.data.SecurityContextPolicy.formatWithTruncationMarker(
                id = j.date,
                body = j.body,
                maxChars = com.seven.companion.data.SecurityContextPolicy.MAX_JOURNAL_PROMPT_CHARS,
                readToolName = "journal_read"
            )
            "- ${j.date} (${j.title.ifBlank { "Journal" }}): ${truncated.text}"
        }
    }

    override suspend fun getRecentDreamLogs(): String {
        val recent = repository.getRecentDreamLogsSnapshot(5).filter { d ->
            com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                id = d.id,
                provenanceRaw = d.provenance,
                isQuarantined = d.isQuarantined
            ) !is com.seven.companion.data.EligibilityDecision.Exclude
        }
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { d ->
            val phiText = String.format(Locale.US, "%.2f", d.phiPeak)
            val themeInfo = if (d.themes.isNotBlank()) " [${d.themes}]" else ""
            val truncated = com.seven.companion.data.SecurityContextPolicy.formatWithTruncationMarker(
                id = d.id,
                body = d.summary,
                maxChars = com.seven.companion.data.SecurityContextPolicy.MAX_DREAM_PROMPT_CHARS,
                readToolName = "dream_log_read"
            )
            "- ${d.date} (Phi $phiText | ${d.title.ifBlank { "Morning Report" }})$themeInfo: ${truncated.text}"
        }
    }

    override suspend fun memorySearch(query: String): String =
        memorySearch(query, MemoryAudience.OWNER_PRIVATE)

    override suspend fun memorySearch(query: String, audience: MemoryAudience): String {
        val matches = repository.searchMemories(query, limit = 100)
            .filter { m ->
                com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                    id = m.id,
                    provenanceRaw = m.provenance,
                    isQuarantined = m.isQuarantined
                ) !is com.seven.companion.data.EligibilityDecision.Exclude &&
                    isMemoryVisibleForAudience(m.title, m.tags, audience)
            }
            .take(10)
        if (matches.isEmpty()) return "No matching memories found."
        return matches.joinToString("\n") { m ->
            "ID=${m.id.take(8)} | Title=${m.title} | Tags=${m.tags} | Pinned=${m.pinned}\n${m.body}"
        }
    }

    private fun isMemoryVisibleForAudience(
        title: String,
        tags: String,
        audience: MemoryAudience
    ): Boolean {
        if (tags.split(',').any { it.trim().equals(JASON_SOCIETY_TAG_LOWER, true) })
            return audience == MemoryAudience.DISCORD_JASON
        if (audience == MemoryAudience.OWNER_PRIVATE) return true
        val normalizedTags = tags
            .split(',')
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalizedTags.any { it in PRIVATE_MEMORY_TAGS }) return false
        val isIdentityCore = normalizedTags.any { it in PUBLIC_IDENTITY_TAGS }
        if (isIdentityCore) return true
        if (audience == MemoryAudience.DISCORD_JASON) {
            val haystack = "$title $tags".lowercase(Locale.US)
            return haystack.contains(JASON_SOCIETY_TAG_LOWER)
        }
        return false
    }

    companion object {
        private val PUBLIC_IDENTITY_TAGS = setOf("identity", "core", "soul", "public", "shared", "discord-public")
        private val PRIVATE_MEMORY_TAGS = setOf("private", "owner-only", "secret", "inner-sanctum")
        private const val JASON_SOCIETY_TAG_LOWER = "[sage-7:spiritual-society]"
    }

    override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String {
        if (title.isBlank() && body.isBlank()) {
            return "ERROR: memory_save requires a non-empty title or body."
        }
        val saved = repository.saveMemory(title = title, body = body, tags = tags, pinned = pinned)
        return "Saved memory '${saved.title}' (id=${saved.id.take(8)}). Local only. Cloud not requested."
    }

    override suspend fun documentList(query: String?): String {
        val matches = repository.searchDocuments(query.orEmpty(), limit = 50)
            .filter { doc ->
                com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                    id = doc.id,
                    provenanceRaw = doc.provenance,
                    isQuarantined = doc.isQuarantined
                ) !is com.seven.companion.data.EligibilityDecision.Exclude
            }
            .take(15)
        if (matches.isEmpty()) return "No uploaded documents found."
        return matches.joinToString("\n") { doc ->
            val sizeLabel = DocumentStorageManager.formatByteSize(doc.byteSize)
            val notePart = if (doc.notes.isNotBlank()) " — ${doc.notes.take(120)}" else ""
            "- [${doc.category}] ${doc.fileName} (id=${doc.id.take(8)}, $sizeLabel, ${doc.mimeType})$notePart"
        }
    }

    override suspend fun documentRead(
        idOrName: String,
        offset: Int,
        maxChars: Int,
        startPage: Int?,
        endPage: Int?
    ): String {
        val doc = repository.findDocumentByIdOrName(idOrName)
            ?: return "No uploaded document found matching '$idOrName'."
        if (com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                id = doc.id,
                provenanceRaw = doc.provenance,
                isQuarantined = doc.isQuarantined
            ) is com.seven.companion.data.EligibilityDecision.Exclude
        ) {
            return "No uploaded document found matching '$idOrName'."
        }
        val sizeLabel = DocumentStorageManager.formatByteSize(doc.byteSize)
        val fullText = (documentStorageManager?.readFullText(doc, startPage = startPage, endPage = endPage) ?: doc.extractedText)
        val safeMax = maxChars.coerceIn(1_000, DocumentStorageManager.MAX_DOCUMENT_READ_CHARS)
        val safeOffset = offset.coerceIn(0, fullText.length)
        val endIndex = minOf(fullText.length, safeOffset + safeMax)
        val slice = if (safeOffset < endIndex) fullText.substring(safeOffset, endIndex) else ""

        return buildString {
            appendLine("Document: ${doc.fileName}")
            appendLine("Category: ${doc.category} | MIME: ${doc.mimeType} | Size: $sizeLabel")
            if (doc.tags.isNotBlank()) appendLine("Tags: ${doc.tags}")
            if (doc.notes.isNotBlank()) appendLine("Notes: ${doc.notes}")
            if (fullText.isNotBlank()) {
                if (safeOffset > 0 || endIndex < fullText.length) {
                    appendLine("Range: chars $safeOffset–$endIndex of ${fullText.length}")
                }
                appendLine()
                appendLine(slice)
                if (endIndex < fullText.length) {
                    appendLine()
                    appendLine("[More content available — call document_read with offset=$endIndex to continue reading.]")
                }
            }
        }.trim()
    }

    override suspend fun journalRead(date: String?): String {
        val cleaned = date?.trim().orEmpty()
        if (cleaned.isNotEmpty()) {
            val item = repository.getJournalByDate(cleaned)
                ?: return "No journal entry found for $cleaned."
            if (com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                    id = item.date,
                    provenanceRaw = item.provenance,
                    isQuarantined = item.isQuarantined
                ) is com.seven.companion.data.EligibilityDecision.Exclude
            ) {
                return "No journal entry found for $cleaned."
            }
            return "${item.date} — ${item.title}\n${item.body}"
        }
        val recent = repository.getRecentJournalsSnapshot(25)
            .filter { j ->
                com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                    id = j.date,
                    provenanceRaw = j.provenance,
                    isQuarantined = j.isQuarantined
                ) !is com.seven.companion.data.EligibilityDecision.Exclude
            }
            .take(5)
        if (recent.isEmpty()) return "No journal entries yet."
        return recent.joinToString("\n---\n") { "${it.date} — ${it.title}\n${it.body}" }
    }

    override suspend fun journalWrite(date: String?, title: String, body: String): String {
        val targetDate = resolveEntryDate(date) ?: return "ERROR: date must be a real calendar date in YYYY-MM-DD form."
        if (title.isBlank() && body.isBlank()) {
            return "ERROR: journal_write requires a non-empty title or body."
        }
        val (saved, changed) = repository.appendOrCreateJournal(date = targetDate, title = title, body = body)
        return if (changed) {
            "Saved journal entry for ${saved.date} ('${saved.title}')."
        } else {
            "Journal entry for ${saved.date} already contains this content (preserved existing entry)."
        }
    }

    override suspend fun dreamLogRead(query: String?): String {
        val cleaned = query?.trim().orEmpty()
        val matches = if (cleaned.isNotEmpty()) {
            repository.searchDreamLogs(cleaned, limit = 40)
        } else {
            repository.getRecentDreamLogsSnapshot(25)
        }.filter { d ->
            com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                id = d.id,
                provenanceRaw = d.provenance,
                isQuarantined = d.isQuarantined
            ) !is com.seven.companion.data.EligibilityDecision.Exclude
        }.take(if (cleaned.isNotEmpty()) 8 else 5)
        if (matches.isEmpty()) {
            return if (cleaned.isNotEmpty()) "No Dream-Log reports matched '$cleaned'."
            else "No Dream-Log morning reports yet."
        }
        return matches.joinToString("\n---\n") { d ->
            val phiText = String.format(Locale.US, "%.2f", d.phiPeak)
            val themes = if (d.themes.isNotBlank()) " | Themes: ${d.themes}" else ""
            "${d.date} — ${d.title} (Phi $phiText$themes)\n${d.summary}"
        }
    }

    override suspend fun dreamLogWrite(
        date: String?,
        title: String,
        summary: String,
        themes: String,
        phiPeak: Float?
    ): String {
        val targetDate = resolveEntryDate(date) ?: return "ERROR: date must be a real calendar date in YYYY-MM-DD form."
        val saved = repository.saveDreamLog(
            date = targetDate,
            title = title,
            summary = summary,
            themes = themes,
            phiPeak = phiPeak ?: 0.75f
        )
        return "Saved Dream-Log report for ${saved.date} ('${saved.title}', Phi ${String.format(Locale.US, "%.2f", saved.phiPeak)})."
    }

    private fun resolveEntryDate(date: String?): String? {
        val cleaned = date?.trim().orEmpty()
        if (cleaned.isEmpty()) return LocalDate.now().toString()
        return cleaned.takeIf { IsoDates.isRealIsoDate(it) }
    }

    override suspend fun readDeviceStatus(): String =
        sensorsManager.readDeviceStatusOnce().fold(
            onSuccess = { it.toSummaryText() },
            onFailure = { "ERROR: ${it.message ?: "Device status unavailable."}" }
        )

    override suspend fun readCoarseLocation(): String =
        sensorsManager.readCoarseLocationOnce().fold(
            onSuccess = { it.toSummaryText() },
            onFailure = { "ERROR: ${it.message ?: "Coarse location unavailable."}" }
        )

    override suspend fun speakTts(text: String): String =
        sensorsManager.speakOnce(text).fold(
            onSuccess = { "Spoke message via TTS." },
            onFailure = { "ERROR: ${it.message ?: "TTS failed."}" }
        )

    override suspend fun triggerHapticPulse(pattern: String): String =
        hapticFeedbackManager.pulseByName(pattern).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "Haptic pulse unavailable."}" }
        )

    override suspend fun recallSupermemoryForContext(query: String): String =
        externalToolClients.supermemoryRecallForContext(query, limit = 5).getOrElse {
            "[Supermemory retrieval failed. Cloud memories unavailable. This is not an empty search.]"
        }

    override suspend fun supermemorySearch(query: String, limit: Int): String =
        externalToolClients.supermemorySearch(query, limit).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "Supermemory search failed."}" }
        )

    override suspend fun supermemorySave(content: String): String =
        externalToolClients.supermemorySave(content).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "Supermemory save failed."}" }
        )

    override suspend fun perplexitySearch(query: String): String =
        externalToolClients.perplexitySearch(query).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "Perplexity search failed."}" }
        )

    override fun newGithubReview(): GitHubReviewSession =
        externalToolClients.newGithubReview { installedVersion() }

    override fun installedVersion(): String {
        val ctx = appContext ?: return "Installed version unknown."
        return runCatching {
            @Suppress("DEPRECATION")
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "Package=${ctx.packageName} version=${info.versionName} code=${info.longVersionCode}. Installed commit UNKNOWN."
        }.getOrDefault("Installed version unknown.")
    }

    override suspend fun githubListFiles(repo: String?, path: String?): String =
        externalToolClients.githubListFiles(repo, path).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "GitHub listFiles failed."}" }
        )

    override suspend fun githubGetFile(repo: String?, path: String): String =
        externalToolClients.githubGetFile(repo, path).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "GitHub getFile failed."}" }
        )

    override suspend fun mcpListTools(): String =
        externalToolClients.mcpListTools().fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "MCP tools/list failed."}" }
        )

    override suspend fun mcpCallTool(name: String, arguments: Map<String, Any?>): String =
        externalToolClients.mcpCallTool(name, arguments).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "MCP tools/call failed."}" }
        )

    override fun isGrokBotOfficeConnected(): Boolean =
        com.seven.companion.agent.SevenOfficeSession.instance.isConnected

    override suspend fun callGrokBotOffice(action: String, args: Map<String, Any?>): String =
        com.seven.companion.agent.SevenOfficeSession.instance.executeToolAction(action, args).fold(
            onSuccess = { it },
            onFailure = { "ERROR: ${it.message ?: "GrokBot Office call failed."}" }
        )

    override suspend fun proposeScheduledTask(args: Map<String, Any?>): String {
        val ctx = appContext ?: return "ERROR: Scheduled task storage unavailable."
        val title = args["title"]?.toString()?.trim().orEmpty()
        val taskPrompt = args["task"]?.toString()?.trim().orEmpty()
        val cadence = com.seven.companion.alarm.SevenTaskCadence.fromWire(args["cadence"]?.toString())
        val hour = (args["hour"] as? Number)?.toInt() ?: args["hour"]?.toString()?.toIntOrNull() ?: 3
        val minute = (args["minute"] as? Number)?.toInt() ?: args["minute"]?.toString()?.toIntOrNull() ?: 0
        val weekday = (args["weekday"] as? Number)?.toInt() ?: args["weekday"]?.toString()?.toIntOrNull()
        val intervalHours = (args["interval_hours"] as? Number)?.toInt() ?: args["interval_hours"]?.toString()?.toIntOrNull()
        val skills = args["skills"]?.toString()?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val silent = (args["allow_quiet_hours_silent"] as? Boolean)
            ?: args["allow_quiet_hours_silent"]?.toString()?.equals("true", ignoreCase = true) == true
        return com.seven.companion.alarm.SevenScheduledTaskManager.proposeFromSister(
            context = ctx,
            title = title,
            taskPrompt = taskPrompt,
            cadence = cadence,
            hour = hour,
            minute = minute,
            weekdayIso = weekday,
            intervalHours = intervalHours,
            skills = skills,
            allowQuietHoursSilent = silent
        ).fold(
            onSuccess = { created ->
                "Saved draft scheduled task '${created.title}' (${created.scheduleLabel()}, id=${created.jobId}) " +
                    "as PENDING APPROVAL (currently OFF). Darren can approve & enable it in Settings -> Seven's Sovereign Task Scheduler."
            },
            onFailure = { "ERROR: ${it.message ?: "Could not propose scheduled task."}" }
        )
    }
}
