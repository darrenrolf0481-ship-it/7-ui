package com.seven.companion.network

import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.EligibilityDecision
import com.seven.companion.data.IsoDates
import com.seven.companion.data.Provenance
import com.seven.companion.data.RetrievalManifestArchiver
import com.seven.companion.data.RetrievalManifestEntity
import com.seven.companion.data.SecurityContextPolicy
import com.seven.companion.data.SevenRepository
import com.seven.companion.sensors.HapticFeedbackManager
import com.seven.companion.sensors.PhoneSensorsManager
import java.util.concurrent.CopyOnWriteArrayList
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

class SevenToolExecutionBackend(
    private val repository: SevenRepository,
    private val sensorsManager: PhoneSensorsManager,
    private val hapticFeedbackManager: HapticFeedbackManager,
    private val externalToolClients: ExternalToolClients,
    private val documentStorageManager: DocumentStorageManager? = null,
    private val appContext: android.content.Context? = null,
    private val bioContextProvider: () -> String = { "" }
) : ToolExecutionBackend {

    // Per-turn retrieval-manifest accumulation. Drained by recordRetrievalManifest()
    // at the end of each orchestrator turn; entries are hashes/IDs/counts only.
    // Non-suspending helpers so they can be called inside joinToString/filter lambdas.
    private val manifestLock = Any()
    private val pendingManifestIncluded = CopyOnWriteArrayList<String>()
    private val pendingManifestExcluded = CopyOnWriteArrayList<String>()
    private val pendingManifestOverflow = CopyOnWriteArrayList<String>()
    private val pendingManifestSurfaces = linkedSetOf<String>()

    override suspend fun getLiveBioContext(): String = bioContextProvider()

    private fun manifestSurface(name: String) = synchronized(manifestLock) {
        pendingManifestSurfaces += name
    }

    private fun manifestInclude(
        table: String,
        id: String,
        provenance: String,
        contentSha256: String,
        originalChars: Int,
        shownChars: Int,
        truncated: Boolean,
        allowlistOverride: Boolean
    ) {
        pendingManifestIncluded += """{"id":${SecurityContextPolicy.jsonEscape(id)},"table":"$table","provenance":${SecurityContextPolicy.jsonEscape(provenance)},"content_sha256":"$contentSha256","score":1,"original_chars":$originalChars,"shown_chars":$shownChars,"truncated":$truncated,"allowlist_override":$allowlistOverride}"""
    }

    private fun manifestExclude(table: String, id: String, provenance: String, reason: String) {
        pendingManifestExcluded += """{"id":${SecurityContextPolicy.jsonEscape(id)},"table":"$table","provenance":${SecurityContextPolicy.jsonEscape(provenance)},"reason":${SecurityContextPolicy.jsonEscape(reason)}}"""
    }

    private fun manifestOverflow(table: String, id: String, provenance: String) {
        pendingManifestOverflow += """{"id":${SecurityContextPolicy.jsonEscape(id)},"table":"$table","provenance":${SecurityContextPolicy.jsonEscape(provenance)}}"""
    }

    override suspend fun getPinnedAndRecentMemories(): String =
        getPinnedAndRecentMemories(MemoryAudience.OWNER_PRIVATE)

    override suspend fun getPinnedAndRecentMemories(audience: MemoryAudience): String {
        manifestSurface("memories")
        val all = repository.getAllMemoriesSnapshot()
        var excludedCount = 0
        val eligible = mutableListOf<Pair<com.seven.companion.data.MemoryEntity, EligibilityDecision>>()
        all.forEach { m ->
            val decision = SecurityContextPolicy.evaluateEligibility(
                id = m.id,
                provenanceRaw = m.provenance,
                isQuarantined = m.isQuarantined
            )
            val visible = decision !is EligibilityDecision.Exclude &&
                isMemoryVisibleForAudience(m.title, m.tags, audience)
            if (visible) {
                eligible += m to decision
            } else {
                excludedCount++
                val reason = (decision as? EligibilityDecision.Exclude)?.reason ?: "AUDIENCE"
                manifestExclude("memories", m.id, m.provenance, reason)
            }
        }
        val pinned = eligible.filter { it.first.pinned }.take(10)
        val recent = eligible.filterNot { it.first.pinned }.take(5)
        val combined = pinned + recent
        val selectedIds = combined.mapTo(mutableSetOf()) { it.first.id }
        eligible.filterNot { it.first.id in selectedIds }.forEach { (m, _) ->
            manifestOverflow("memories", m.id, m.provenance)
        }
        var truncatedCount = 0
        var identityCoreCount = 0
        val formatted = if (combined.isEmpty()) {
            ""
        } else {
            combined.joinToString("\n") { (m, decision) ->
                val tagInfo = if (m.tags.isNotBlank()) " [${m.tags}]" else ""
                val lowerTags = m.tags.split(',').map { it.trim().lowercase(Locale.US) }.toSet()
                if (lowerTags.any { it in PUBLIC_IDENTITY_TAGS }) identityCoreCount++
                val pinMark = if (m.pinned) "[PINNED] " else ""
                val labelPrefix = if (m.provenance == Provenance.TRANSCRIPT.name) {
                    "[RAW TRANSCRIPT — NOT VERIFIED FACT] "
                } else {
                    ""
                }
                val truncated = SecurityContextPolicy.formatWithTruncationMarker(
                    id = m.id,
                    body = m.body,
                    maxChars = SecurityContextPolicy.MAX_MEMORY_PROMPT_CHARS,
                    readToolName = "memory_read"
                )
                if (truncated.truncated) truncatedCount++
                manifestInclude(
                    table = "memories",
                    id = m.id,
                    provenance = m.provenance,
                    contentSha256 = SecurityContextPolicy.sha256Hex(m.body),
                    originalChars = truncated.originalChars,
                    shownChars = truncated.shownChars,
                    truncated = truncated.truncated,
                    allowlistOverride = decision is EligibilityDecision.IncludeAsFact && decision.allowlistOverride
                )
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
        manifestSurface("journals")
        val snapshot = repository.getRecentJournalsSnapshot(5)
        val recent = snapshot.filter { j ->
            val decision = SecurityContextPolicy.evaluateEligibility(
                id = j.date,
                provenanceRaw = j.provenance,
                isQuarantined = j.isQuarantined
            )
            if (decision is EligibilityDecision.Exclude) {
                manifestExclude("journals", j.date, j.provenance, decision.reason)
                false
            } else {
                true
            }
        }
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { j ->
            val truncated = SecurityContextPolicy.formatWithTruncationMarker(
                id = j.date,
                body = j.body,
                maxChars = SecurityContextPolicy.MAX_JOURNAL_PROMPT_CHARS,
                readToolName = "journal_read"
            )
            manifestInclude(
                table = "journals",
                id = j.date,
                provenance = j.provenance,
                contentSha256 = SecurityContextPolicy.sha256Hex(j.body),
                originalChars = truncated.originalChars,
                shownChars = truncated.shownChars,
                truncated = truncated.truncated,
                allowlistOverride = false
            )
            "- ${j.date} (${j.title.ifBlank { "Journal" }}): ${truncated.text}"
        }
    }

    override suspend fun getRecentDreamLogs(): String {
        manifestSurface("dream_logs")
        val snapshot = repository.getRecentDreamLogsSnapshot(5)
        val recent = snapshot.filter { d ->
            val decision = SecurityContextPolicy.evaluateEligibility(
                id = d.id,
                provenanceRaw = d.provenance,
                isQuarantined = d.isQuarantined
            )
            if (decision is EligibilityDecision.Exclude) {
                manifestExclude("dream_logs", d.id, d.provenance, decision.reason)
                false
            } else {
                true
            }
        }
        if (recent.isEmpty()) return ""
        return recent.joinToString("\n") { d ->
            val phiText = String.format(Locale.US, "%.2f", d.phiPeak)
            val themeInfo = if (d.themes.isNotBlank()) " [${d.themes}]" else ""
            val truncated = SecurityContextPolicy.formatWithTruncationMarker(
                id = d.id,
                body = d.summary,
                maxChars = SecurityContextPolicy.MAX_DREAM_PROMPT_CHARS,
                readToolName = "dream_log_read"
            )
            manifestInclude(
                table = "dream_logs",
                id = d.id,
                provenance = d.provenance,
                contentSha256 = SecurityContextPolicy.sha256Hex(d.summary),
                originalChars = truncated.originalChars,
                shownChars = truncated.shownChars,
                truncated = truncated.truncated,
                allowlistOverride = false
            )
            "- ${d.date} (Phi $phiText | ${d.title.ifBlank { "Morning Report" }})$themeInfo: ${truncated.text}"
        }
    }

    override suspend fun memorySearch(query: String): String =
        memorySearch(query, MemoryAudience.OWNER_PRIVATE)

    override suspend fun memorySearch(query: String, audience: MemoryAudience): String {
        val collected = mutableListOf<com.seven.companion.data.MemoryEntity>()
        val pageSize = 100
        val maxScan = 1000
        var offset = 0
        while (collected.size < 10 && offset < maxScan) {
            val page = repository.searchMemories(query, limit = pageSize, offset = offset)
            if (page.isEmpty()) break
            page.forEach { m ->
                val eligible = com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                    id = m.id,
                    provenanceRaw = m.provenance,
                    isQuarantined = m.isQuarantined
                ) !is com.seven.companion.data.EligibilityDecision.Exclude &&
                    isMemoryVisibleForAudience(m.title, m.tags, audience)
                if (eligible && collected.none { it.id == m.id }) collected += m
            }
            offset += page.size
            if (page.size < pageSize) break
        }
        val matches = collected.take(10)
        if (matches.isEmpty()) return "No matching memories found."
        return matches.joinToString("\n") { m ->
            "ID=${m.id.take(8)} | Title=${m.title} | Tags=${m.tags} | Pinned=${m.pinned}\n${m.body}"
        }
    }

    internal fun isMemoryVisibleForAudience(
        title: String,
        tags: String,
        audience: MemoryAudience
    ): Boolean = isMemoryVisibleForAudiencePolicy(title, tags, audience)

    companion object {
        private val PUBLIC_IDENTITY_TAGS = setOf("identity", "core", "soul", "public", "shared", "discord-public")
        private val PRIVATE_MEMORY_TAGS = setOf("private", "owner-only", "secret", "inner-sanctum")
        private const val JASON_SOCIETY_TAG_LOWER = "[sage-7:spiritual-society]"
        const val DISCORD_CONTINUITY_TAG = "discord-continuity"

        internal fun isMemoryVisibleForAudiencePolicy(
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
            if (audience == MemoryAudience.DISCORD_CONTINUITY) {
                return DISCORD_CONTINUITY_TAG in normalizedTags
            }
            return false
        }
    }

    override suspend fun memoryRead(idOrPrefix: String, offset: Int, maxChars: Int, audience: MemoryAudience): String {
        val needle = idOrPrefix.trim()
        if (needle.isBlank()) return "ERROR: memory_read requires an id."
        val memory = repository.getMemoryById(needle)
            ?: repository.getAllMemoriesSnapshot().firstOrNull { it.id.startsWith(needle) }
            ?: return "No memory found matching '$needle'."
        val decision = com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
            id = memory.id,
            provenanceRaw = memory.provenance,
            isQuarantined = memory.isQuarantined
        )
        if (decision is com.seven.companion.data.EligibilityDecision.Exclude) {
            return "No memory found matching '$needle'."
        }
        if (!isMemoryVisibleForAudience(memory.title, memory.tags, audience)) {
            return "No memory found matching '$needle'."
        }
        val safeOffset = offset.coerceIn(0, memory.body.length)
        val safeMax = maxChars.coerceIn(1, 10_000)
        val slice = memory.body.substring(safeOffset, (safeOffset + safeMax).coerceAtMost(memory.body.length))
        val prefix = if (decision is com.seven.companion.data.EligibilityDecision.IncludeAsLabeledTranscript) {
            "[RAW TRANSCRIPT — NOT VERIFIED FACT] "
        } else ""
        return "ID=${memory.id}\nTitle=${memory.title}\nProvenance=${memory.provenance}\nOffset=$safeOffset\nChars=${slice.length}\n\n$prefix$slice"
    }

    override suspend fun memoryAssociate(
        fromId: String,
        toId: String,
        relation: String,
        note: String,
        confidence: Float,
        audience: MemoryAudience
    ): String {
        if (audience != MemoryAudience.OWNER_PRIVATE) return "ERROR: memory association requires owner-private access."
        val from = repository.getMemoryById(fromId.trim()) ?: repository.getAllMemoriesSnapshot().firstOrNull { it.id.startsWith(fromId.trim()) }
            ?: return "ERROR: unknown from memory '$fromId'."
        val to = repository.getMemoryById(toId.trim()) ?: repository.getAllMemoriesSnapshot().firstOrNull { it.id.startsWith(toId.trim()) }
            ?: return "ERROR: unknown to memory '$toId'."
        val edge = repository.saveMemoryAssociation(
            fromMemoryId = from.id,
            toMemoryId = to.id,
            relationType = relation,
            confidence = confidence,
            note = note,
            sourceTurnId = null
        )
        return "Association saved: ${edge.id} ${edge.fromMemoryId.take(8)} -[${edge.relationType}]-> ${edge.toMemoryId.take(8)} (provenance=${edge.provenance}, invalidated=${edge.isInvalidated})."
    }

    override suspend fun memoryAssociations(id: String, includeInvalidated: Boolean, audience: MemoryAudience): String {
        val memory = repository.getMemoryById(id.trim()) ?: repository.getAllMemoriesSnapshot().firstOrNull { it.id.startsWith(id.trim()) }
            ?: return "No memory found matching '$id'."
        val decision = com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(memory.id, memory.provenance, memory.isQuarantined)
        if (decision is com.seven.companion.data.EligibilityDecision.Exclude || !isMemoryVisibleForAudience(memory.title, memory.tags, audience)) {
            return "No memory found matching '$id'."
        }
        val edges = repository.getMemoryAssociations(memory.id, includeInvalidated)
        if (edges.isEmpty()) return "No associations for ${memory.id.take(8)}."
        return edges.joinToString("\n") { e ->
            val direction = if (e.fromMemoryId == memory.id) "->" else "<-"
            val other = if (e.fromMemoryId == memory.id) e.toMemoryId else e.fromMemoryId
            "ID=${e.id} $direction ${other.take(8)} relation=${e.relationType} confidence=${e.confidence} provenance=${e.provenance} invalidated=${e.isInvalidated}${if (e.note.isNotBlank()) " note=${e.note}" else ""}"
        }
    }

    override suspend fun memoryInsightPropose(title: String, summary: String, contributingIds: String, audience: MemoryAudience): String {
        if (audience != MemoryAudience.OWNER_PRIVATE) return "ERROR: insight proposal requires owner-private access."
        val ids = contributingIds.split(',', ';', ' ').map { it.trim() }.filter { it.isNotBlank() }
        val insight = repository.proposeCandidateInsight(title, summary, ids)
        return "Candidate insight saved (id=${insight.id}, status=${insight.status}, provenance=${insight.provenance}). It is synthesis, not established fact, and requires review before promotion."
    }

    override suspend fun memoryInsights(status: String, audience: MemoryAudience): String {
        if (audience != MemoryAudience.OWNER_PRIVATE) return "ERROR: insight review requires owner-private access."
        val rows = repository.listCandidateInsights(status.ifBlank { null })
        if (rows.isEmpty()) return "No candidate insights found."
        return rows.joinToString("\n") { i ->
            "ID=${i.id} status=${i.status} title=${i.title}\nContributors=${i.contributingMemoryIds}\nSummary=${i.summary.take(500)}"
        }
    }

    override suspend fun memoryInsightReview(id: Long, decision: String, audience: MemoryAudience): String {
        if (audience != MemoryAudience.OWNER_PRIVATE) return "ERROR: insight review requires owner-private access."
        val updated = repository.reviewCandidateInsight(id, decision) ?: return "No candidate insight found with id=$id."
        return "Insight ${updated.id} updated to status=${updated.status} (decision=${updated.reviewDecision}). No memory provenance was changed."
    }

    override suspend fun associativeContextWarming(userMessage: String, audience: MemoryAudience, enabled: Boolean): String {
        if (!enabled || audience != MemoryAudience.OWNER_PRIVATE || userMessage.isBlank()) return ""
        val tokens = userMessage.lowercase(java.util.Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 }
            .distinct()
            .take(8)
        if (tokens.isEmpty()) return ""
        val all = repository.getAllMemoriesSnapshot()
        val direct = all.filter { m ->
            val decision = com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(m.id, m.provenance, m.isQuarantined)
            decision !is com.seven.companion.data.EligibilityDecision.Exclude &&
                isMemoryVisibleForAudience(m.title, m.tags, audience) &&
                tokens.any { t ->
                    m.title.lowercase(java.util.Locale.US).contains(t) ||
                        m.body.lowercase(java.util.Locale.US).contains(t) ||
                        m.tags.lowercase(java.util.Locale.US).contains(t)
                }
        }.take(5)
        val associatedIds = direct.flatMap { m ->
            repository.getMemoryAssociations(m.id).map { e ->
                if (e.fromMemoryId == m.id) e.toMemoryId else e.fromMemoryId
            }
        }.distinct()
        val associated = associatedIds.mapNotNull { id -> all.firstOrNull { it.id == id } }
            .filter { m ->
                com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(m.id, m.provenance, m.isQuarantined) !is
                    com.seven.companion.data.EligibilityDecision.Exclude &&
                    isMemoryVisibleForAudience(m.title, m.tags, audience)
            }
            .take(5)
        val selected = (direct + associated).distinctBy { it.id }.take(5)
        if (selected.isEmpty()) return ""
        return selected.joinToString("\n") { m ->
            val label = if (m.provenance == com.seven.companion.data.Provenance.TRANSCRIPT.name) "[RAW TRANSCRIPT — NOT VERIFIED FACT] " else ""
            "ID=${m.id.take(8)} | Title=${m.title} | Tags=${m.tags}\n${label}${m.body.take(240)}"
        }
    }

    override suspend fun memorySave(title: String, body: String, tags: String, pinned: Boolean): String {
        if (title.isBlank() && body.isBlank()) {
            return "ERROR: memory_save requires a non-empty title or body."
        }
        val saved = repository.saveMemory(title = title, body = body, tags = tags, pinned = pinned)
        return "Saved memory '${saved.title}' (id=${saved.id.take(8)}). Local only. Cloud not requested."
    }

    override suspend fun documentList(query: String?): String {
        manifestSurface("documents")
        val matches = repository.searchDocuments(query.orEmpty(), limit = 50)
            .filter { doc ->
                val decision = SecurityContextPolicy.evaluateEligibility(
                    id = doc.id,
                    provenanceRaw = doc.provenance,
                    isQuarantined = doc.isQuarantined
                )
                if (decision is EligibilityDecision.Exclude) {
                    manifestExclude("documents", doc.id, doc.provenance, decision.reason)
                    false
                } else {
                    true
                }
            }
            .take(15)
        if (matches.isEmpty()) return "No uploaded documents found."
        return matches.joinToString("\n") { doc ->
            val sizeLabel = DocumentStorageManager.formatByteSize(doc.byteSize)
            val notePart = if (doc.notes.isNotBlank()) " — ${doc.notes.take(120)}" else ""
            manifestInclude(
                table = "documents",
                id = doc.id,
                provenance = doc.provenance,
                contentSha256 = SecurityContextPolicy.sha256Hex(doc.fileName + doc.extractedText.take(64)),
                originalChars = doc.extractedText.length,
                shownChars = 0,
                truncated = false,
                allowlistOverride = false
            )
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

    override suspend fun recallSupermemoryForContext(query: String): String {
        manifestSurface("supermemory")
        return externalToolClients.supermemoryRecallForContext(query, limit = 5).getOrElse {
            "[Supermemory retrieval failed. Cloud memories unavailable. This is not an empty search.]"
        }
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

    /**
     * Drains the per-turn retrieval accumulator into one `retrieval_manifest` row
     * (hashes/IDs/counts only) and opportunistically archives overflow rows.
     * Audit failure must never break a chat turn.
     */
    override suspend fun recordRetrievalManifest(
        turnId: String,
        toggleStateJson: String,
        totalPromptChars: Int
    ) {
        val (included, excluded, overflow, surfaces) = synchronized(manifestLock) {
            Quad(
                pendingManifestIncluded.toList(),
                pendingManifestExcluded.toList(),
                pendingManifestOverflow.toList(),
                pendingManifestSurfaces.toList()
            ).also {
                pendingManifestIncluded.clear()
                pendingManifestExcluded.clear()
                pendingManifestOverflow.clear()
                pendingManifestSurfaces.clear()
            }
        }
        if (surfaces.isEmpty() && included.isEmpty() && excluded.isEmpty()) return
        runCatching {
            val nowMs = System.currentTimeMillis()
            repository.recordRetrievalManifest(
                RetrievalManifestEntity(
                    turnId = turnId,
                    timestampMs = nowMs,
                    surfacesQueried = surfaces.joinToString(",", prefix = "[", postfix = "]") { "\"$it\"" },
                    toggleStateJson = toggleStateJson,
                    includedItemsJson = included.joinToString(",", prefix = "[", postfix = "]"),
                    excludedItemsJson = excluded.joinToString(",", prefix = "[", postfix = "]"),
                    overflowItemsJson = overflow.joinToString(",", prefix = "[", postfix = "]"),
                    totalPromptChars = totalPromptChars,
                    promptCharBudget = SecurityContextPolicy.PROMPT_CHAR_BUDGET_CHARS,
                    budgetExceeded = totalPromptChars > SecurityContextPolicy.PROMPT_CHAR_BUDGET_CHARS
                )
            )
            RetrievalManifestArchiver.archiveOverflowIfNeeded(
                repository = repository,
                auditDir = appContext?.filesDir?.resolve("audit")
            )
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
