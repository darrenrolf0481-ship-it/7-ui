package com.seven.companion.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

class SevenRepository(private val database: SevenDatabase) {
    private val chatDao = database.chatDao()
    private val memoryDao = database.memoryDao()
    private val journalDao = database.journalDao()
    private val dreamLogDao = database.dreamLogDao()
    private val documentDao = database.documentDao()
    private val retrievalManifestDao = database.retrievalManifestDao()
    private val auditMetaDao = database.auditMetaDao()
    private val memoryAssociationDao = database.memoryAssociationDao()
    private val candidateInsightDao = database.candidateInsightDao()

    val chatMessages: Flow<List<ChatMessageEntity>> = chatDao.observeAll()
    val memories: Flow<List<MemoryEntity>> = memoryDao.observeAll()
    val memoryReviewHistory: Flow<List<MemoryReviewHistoryEntity>> =
        database.memoryReviewHistoryDao().observeRecent(100)
    val journals: Flow<List<JournalEntity>> = journalDao.observeAll()
    val dreamLogs: Flow<List<DreamLogEntity>> = dreamLogDao.observeAll()
    val documents: Flow<List<DocumentEntity>> = documentDao.observeAll()

    val memoryCount: Flow<Int> = memoryDao.observeCount()
    val pinnedMemoryCount: Flow<Int> = memoryDao.observePinnedCount()
    val journalCount: Flow<Int> = journalDao.observeCount()
    val dreamLogCount: Flow<Int> = dreamLogDao.observeCount()
    val documentCount: Flow<Int> = documentDao.observeCount()

    suspend fun appendChatMessage(
        role: String,
        content: String,
        hasSnapshotAttachment: Boolean = false,
        timestamp: Long = System.currentTimeMillis()
    ): Long = chatDao.insert(
        ChatMessageEntity(
            role = role,
            content = content,
            timestamp = timestamp,
            hasSnapshotAttachment = hasSnapshotAttachment
        )
    )

    suspend fun getChatSnapshot(): List<ChatMessageEntity> = chatDao.getAllSnapshot()

    suspend fun clearChatHistory() = chatDao.clearAll()

    suspend fun deleteChatMessage(id: Long) = chatDao.deleteById(id)

    suspend fun saveMemory(
        id: String? = null,
        title: String,
        body: String,
        tags: String,
        pinned: Boolean,
        createdAt: Long? = null
    ): MemoryEntity {
        val now = System.currentTimeMillis()
        val entity = MemoryEntity(
            id = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            title = title.trim(),
            body = body.trim(),
            tags = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", "),
            pinned = pinned,
            createdAt = createdAt ?: now,
            updatedAt = now
        )
        memoryDao.upsert(entity)
        return entity
    }

    suspend fun deleteMemory(id: String) = memoryDao.deleteById(id)

    suspend fun getMemoryById(id: String): MemoryEntity? = memoryDao.getById(id)

    suspend fun setMemoryProvenance(id: String, provenance: Provenance): Boolean =
        memoryDao.updateProvenance(id.trim(), provenance.name) > 0

    suspend fun promoteMemoryToVerified(id: String): Boolean =
        setMemoryProvenance(id, Provenance.VERIFIED)

    suspend fun quarantineMemory(
        id: String,
        reason: String,
        quarantinedAt: Long = System.currentTimeMillis()
    ): Boolean = memoryDao.quarantineById(id.trim(), quarantinedAt, reason.trim()) > 0

    suspend fun liftMemoryQuarantine(id: String): Boolean =
        memoryDao.liftQuarantineById(id.trim()) > 0

    suspend fun getAllMemoriesSnapshot(): List<MemoryEntity> = memoryDao.getAllSnapshot()
    suspend fun getAllMemoryAssociationsSnapshot(): List<MemoryAssociationEntity> = memoryAssociationDao.getAllSnapshot()
    suspend fun getAllCandidateInsightsSnapshot(): List<CandidateInsightEntity> = candidateInsightDao.getAllSnapshot()

    /**
     * Phase 1 local, read-only, counts-only inventory of the `memories` table.
     * Single consistent Room projection read; zero writes, zero network calls, zero IDs returned.
     */
    suspend fun runMemoryAudit(): MemoryAuditState = MemoryAuditRunner.run(
        readRows = { memoryDao.getAuditProjection() },
        legacyCoreAllowlist = SecurityContextPolicy.LEGACY_CORE_ALLOWLIST
    )

    suspend fun applySingleMemoryReview(
        memory: MemoryEntity,
        action: MemoryReviewAction,
        onUpdateAllowlist: (Set<String>) -> Unit
    ): ReviewDecisionResult {
        val now = System.currentTimeMillis()
        return database.withTransaction {
            val current = memoryDao.getById(memory.id)
                ?: return@withTransaction ReviewDecisionResult(false, "Memory no longer exists.")
            if (current.updatedAt != memory.updatedAt) {
                return@withTransaction ReviewDecisionResult(false, "Skipped stale memory (modified since load).")
            }
            when (action) {
                MemoryReviewAction.ALLOW_RECALL_EXCEPTION -> {
                    if (current.isQuarantined) {
                        return@withTransaction ReviewDecisionResult(false, "Quarantined memory must be released separately.")
                    }
                    if (MemoryAuditRunner.classifyRaw(current.provenance) != MemoryAuditCategory.LEGACY_UNREVIEWED) {
                        return@withTransaction ReviewDecisionResult(false, "Allowlist exception applies only to LEGACY_UNREVIEWED rows.")
                    }
                    onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST + current.id)
                    database.memoryReviewHistoryDao().insert(
                        MemoryReviewHistoryEntity(
                            timestampMs = now,
                            recordId = current.id,
                            versionAtDecision = current.updatedAt,
                            action = action.historyCode,
                            previousProvenance = current.provenance,
                            newProvenance = current.provenance,
                            previousQuarantined = current.isQuarantined,
                            newQuarantined = current.isQuarantined,
                            actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                        )
                    )
                    ReviewDecisionResult(true, "Recall exception added (original label preserved).")
                }
                MemoryReviewAction.REMOVE_RECALL_EXCEPTION -> {
                    onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST - current.id)
                    database.memoryReviewHistoryDao().insert(
                        MemoryReviewHistoryEntity(
                            timestampMs = now,
                            recordId = current.id,
                            versionAtDecision = current.updatedAt,
                            action = action.historyCode,
                            previousProvenance = current.provenance,
                            newProvenance = current.provenance,
                            previousQuarantined = current.isQuarantined,
                            newQuarantined = current.isQuarantined,
                            actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                        )
                    )
                    ReviewDecisionResult(true, "Recall exception removed.")
                }
                MemoryReviewAction.RELEASE_QUARANTINE -> {
                    val updated = memoryDao.releaseQuarantineIfVersionMatches(current.id, current.updatedAt)
                    if (updated == 0) {
                        return@withTransaction ReviewDecisionResult(false, "Skipped stale memory.")
                    }
                    database.memoryReviewHistoryDao().insert(
                        MemoryReviewHistoryEntity(
                            timestampMs = now,
                            recordId = current.id,
                            versionAtDecision = current.updatedAt,
                            action = action.historyCode,
                            previousProvenance = current.provenance,
                            newProvenance = current.provenance,
                            previousQuarantined = true,
                            newQuarantined = false,
                            actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                        )
                    )
                    ReviewDecisionResult(true, "Quarantine released (label unchanged).")
                }
                MemoryReviewAction.DEFER,
                MemoryReviewAction.REJECT -> {
                    database.memoryReviewHistoryDao().insert(
                        MemoryReviewHistoryEntity(
                            timestampMs = now,
                            recordId = current.id,
                            versionAtDecision = current.updatedAt,
                            action = action.historyCode,
                            previousProvenance = current.provenance,
                            newProvenance = current.provenance,
                            previousQuarantined = current.isQuarantined,
                            newQuarantined = current.isQuarantined,
                            actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                        )
                    )
                    ReviewDecisionResult(true, "Recorded ${action.label.lowercase()}.")
                }
                MemoryReviewAction.VERIFY_FACT,
                MemoryReviewAction.MARK_EXPERIENCE_TRANSCRIPT,
                MemoryReviewAction.CLASSIFY_LORE,
                MemoryReviewAction.RECLASSIFY_PRESENTED -> {
                    if (current.isQuarantined) {
                        return@withTransaction ReviewDecisionResult(false, "Quarantined memory must be released separately.")
                    }
                    val target = MemoryReviewEngine.targetProvenanceFor(action, current.provenance)
                    val updated = memoryDao.updateProvenanceIfVersionMatches(current.id, current.updatedAt, target)
                    if (updated == 0) {
                        return@withTransaction ReviewDecisionResult(false, "Skipped stale memory.")
                    }
                    database.memoryReviewHistoryDao().insert(
                        MemoryReviewHistoryEntity(
                            timestampMs = now,
                            recordId = current.id,
                            versionAtDecision = current.updatedAt,
                            action = action.historyCode,
                            previousProvenance = current.provenance,
                            newProvenance = target,
                            previousQuarantined = current.isQuarantined,
                            newQuarantined = current.isQuarantined,
                            actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                        )
                    )
                    ReviewDecisionResult(true, "Updated label: ${current.provenance} -> $target.")
                }
            }
        }
    }

    suspend fun applyBulkMemoryReview(
        preview: BulkReviewPreview,
        onUpdateAllowlist: (Set<String>) -> Unit
    ): BulkReviewResult {
        val now = System.currentTimeMillis()
        var applied = 0
        var skippedStale = 0
        val allowlistToAdd = mutableSetOf<String>()
        val historyEntries = mutableListOf<MemoryReviewHistoryEntity>()

        database.withTransaction {
            for (cand in preview.candidates) {
                val current = memoryDao.getById(cand.recordId)
                if (current == null || current.updatedAt != cand.versionAtPreview || current.isQuarantined) {
                    skippedStale += 1
                    continue
                }
                val rawCat = MemoryAuditRunner.classifyRaw(current.provenance)
                if (rawCat == MemoryAuditCategory.UNKNOWN) {
                    skippedStale += 1
                    continue
                }
                when (preview.action) {
                    MemoryReviewAction.ALLOW_RECALL_EXCEPTION -> {
                        if (rawCat != MemoryAuditCategory.LEGACY_UNREVIEWED) {
                            skippedStale += 1
                            continue
                        }
                        allowlistToAdd.add(current.id)
                        historyEntries.add(
                            MemoryReviewHistoryEntity(
                                timestampMs = now,
                                batchId = preview.batchId,
                                recordId = current.id,
                                versionAtDecision = current.updatedAt,
                                action = "BULK_${preview.action.historyCode}",
                                previousProvenance = current.provenance,
                                newProvenance = current.provenance,
                                previousQuarantined = false,
                                newQuarantined = false,
                                actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                            )
                        )
                        applied += 1
                    }
                    MemoryReviewAction.MARK_EXPERIENCE_TRANSCRIPT,
                    MemoryReviewAction.VERIFY_FACT -> {
                        val target = MemoryReviewEngine.targetProvenanceFor(preview.action, current.provenance)
                        val rowsUpdated = memoryDao.updateProvenanceIfVersionMatches(current.id, current.updatedAt, target)
                        if (rowsUpdated == 0) {
                            skippedStale += 1
                            continue
                        }
                        historyEntries.add(
                            MemoryReviewHistoryEntity(
                                timestampMs = now,
                                batchId = preview.batchId,
                                recordId = current.id,
                                versionAtDecision = current.updatedAt,
                                action = "BULK_${preview.action.historyCode}",
                                previousProvenance = current.provenance,
                                newProvenance = target,
                                previousQuarantined = false,
                                newQuarantined = false,
                                actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                            )
                        )
                        applied += 1
                    }
                    else -> skippedStale += 1
                }
            }
            if (historyEntries.isNotEmpty()) {
                database.memoryReviewHistoryDao().insertAll(historyEntries)
            }
        }
        if (allowlistToAdd.isNotEmpty()) {
            onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST + allowlistToAdd)
        }
        return BulkReviewResult(
            batchId = preview.batchId,
            appliedCount = applied,
            skippedStaleCount = skippedStale,
            skippedQuarantinedCount = preview.skippedQuarantined,
            skippedUnknownCount = preview.skippedUnknown
        )
    }

    suspend fun undoReviewBatch(
        batchId: String,
        onUpdateAllowlist: (Set<String>) -> Unit
    ): Int {
        val undoId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        var reverted = 0
        val allowlistToRemove = mutableSetOf<String>()

        database.withTransaction {
            val entries = database.memoryReviewHistoryDao().getByBatchId(batchId)
                .filter { it.undoneByBatchId == null && it.action != "UNDO_BATCH" }
            for (entry in entries.asReversed()) {
                if (entry.action.contains("ALLOW_RECALL_EXCEPTION")) {
                    allowlistToRemove.add(entry.recordId)
                } else {
                    memoryDao.updateProvenance(entry.recordId, entry.previousProvenance)
                    if (entry.previousQuarantined != entry.newQuarantined) {
                        memoryDao.restoreQuarantine(entry.recordId, entry.previousQuarantined)
                    }
                }
                database.memoryReviewHistoryDao().insert(
                    MemoryReviewHistoryEntity(
                        timestampMs = now,
                        batchId = undoId,
                        recordId = entry.recordId,
                        versionAtDecision = entry.versionAtDecision,
                        action = "UNDO_BATCH",
                        previousProvenance = entry.newProvenance,
                        newProvenance = entry.previousProvenance,
                        previousQuarantined = entry.newQuarantined,
                        newQuarantined = entry.previousQuarantined,
                        actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                    )
                )
                reverted += 1
            }
            if (reverted > 0) {
                database.memoryReviewHistoryDao().markBatchUndone(batchId, undoId)
            }
        }
        if (allowlistToRemove.isNotEmpty()) {
            onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST - allowlistToRemove)
        }
        return reverted
    }

    suspend fun undoSingleReviewEntry(
        entry: MemoryReviewHistoryEntity,
        onUpdateAllowlist: (Set<String>) -> Unit
    ): Boolean {
        if (entry.undoneByBatchId != null || entry.action == "UNDO_BATCH") return false
        val undoId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        var removeFromAllowlist = false
        var addToAllowlist = false

        database.withTransaction {
            when (entry.action) {
                "ALLOW_RECALL_EXCEPTION" -> removeFromAllowlist = true
                "REMOVE_RECALL_EXCEPTION" -> addToAllowlist = true
                "RELEASE_QUARANTINE" -> memoryDao.restoreQuarantine(entry.recordId, true)
                else -> memoryDao.updateProvenance(entry.recordId, entry.previousProvenance)
            }
            database.memoryReviewHistoryDao().markEntryUndone(entry.id, undoId)
            database.memoryReviewHistoryDao().insert(
                MemoryReviewHistoryEntity(
                    timestampMs = now,
                    batchId = undoId,
                    recordId = entry.recordId,
                    versionAtDecision = entry.versionAtDecision,
                    action = "UNDO_BATCH",
                    previousProvenance = entry.newProvenance,
                    newProvenance = entry.previousProvenance,
                    previousQuarantined = entry.newQuarantined,
                    newQuarantined = entry.previousQuarantined,
                    actor = MemoryReviewEngine.ACTOR_OWNER_LOCAL
                )
            )
        }
        if (removeFromAllowlist) {
            onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST - entry.recordId)
        } else if (addToAllowlist) {
            onUpdateAllowlist(SecurityContextPolicy.LEGACY_CORE_ALLOWLIST + entry.recordId)
        }
        return true
    }

    suspend fun getPinnedMemoriesSnapshot(): List<MemoryEntity> = memoryDao.getPinnedSnapshot()

    suspend fun searchMemories(query: String, limit: Int = 20): List<MemoryEntity> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            memoryDao.getAllSnapshot().take(limit)
        } else {
            memoryDao.search(SqlLike.escape(trimmed), limit)
        }
    }

    suspend fun searchMemories(query: String, limit: Int = 20, offset: Int = 0): List<MemoryEntity> {
        val trimmed = query.trim()
        val safeOffset = offset.coerceAtLeast(0)
        return if (trimmed.isEmpty()) {
            memoryDao.getAllSnapshotPage(limit.coerceAtLeast(1), safeOffset)
        } else {
            memoryDao.searchPage(SqlLike.escape(trimmed), limit.coerceAtLeast(1), safeOffset)
        }
    }

    suspend fun saveMemoryAssociation(
        fromMemoryId: String,
        toMemoryId: String,
        relationType: String,
        confidence: Float = 0.5f,
        note: String = "",
        sourceTurnId: String? = null
    ): MemoryAssociationEntity {
        val from = memoryDao.getById(fromMemoryId) ?: throw IllegalArgumentException("Unknown from memory: $fromMemoryId")
        val to = memoryDao.getById(toMemoryId) ?: throw IllegalArgumentException("Unknown to memory: $toMemoryId")
        val normalizedRelation = relationType.trim().uppercase()
        val allowed = setOf("RELATED", "TEMPORAL_BEFORE", "TEMPORAL_AFTER", "BELIEF_SUPERSEDES", "SUPPORTS", "CONTRADICTS")
        require(normalizedRelation in allowed) { "Unsupported association relation: $relationType" }
        val now = System.currentTimeMillis()
        // Edge provenance can never exceed the lower of the two endpoint provenances.
        val edgeProvenance = if (from.provenance == Provenance.VERIFIED.name && to.provenance == Provenance.VERIFIED.name) {
            Provenance.VERIFIED.name
        } else {
            Provenance.PRESENTED_UNVERIFIED.name
        }
        val existing = memoryAssociationDao.findExact(fromMemoryId, toMemoryId, normalizedRelation)
        val entity = MemoryAssociationEntity(
            id = existing?.id ?: 0L,
            fromMemoryId = fromMemoryId,
            toMemoryId = toMemoryId,
            relationType = normalizedRelation,
            confidence = confidence.coerceIn(0f, 1f),
            sourceTurnId = sourceTurnId,
            note = note.trim(),
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now,
            provenance = edgeProvenance,
            isInvalidated = existing?.isInvalidated ?: false,
            invalidatedAtMs = existing?.invalidatedAtMs,
            invalidationReason = existing?.invalidationReason
        )
        val id = memoryAssociationDao.insert(entity)
        return entity.copy(id = if (entity.id == 0L) id else entity.id)
    }

    suspend fun getMemoryAssociations(memoryId: String, includeInvalidated: Boolean = false): List<MemoryAssociationEntity> =
        memoryAssociationDao.getForMemory(memoryId).filter { includeInvalidated || !it.isInvalidated }

    suspend fun invalidateMemoryAssociation(id: Long, reason: String): Boolean =
        memoryAssociationDao.invalidateById(id, System.currentTimeMillis(), reason.trim().ifBlank { "invalidated" }, System.currentTimeMillis()) > 0

    suspend fun proposeCandidateInsight(
        title: String,
        summary: String,
        contributingMemoryIds: List<String>
    ): CandidateInsightEntity {
        require(title.isNotBlank()) { "Insight title is required." }
        require(summary.isNotBlank()) { "Insight summary is required." }
        require(contributingMemoryIds.isNotEmpty()) { "At least one contributing memory is required." }
        val distinctIds = contributingMemoryIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        require(distinctIds.isNotEmpty()) { "At least one contributing memory is required." }
        val memories = distinctIds.map { memoryDao.getById(it) ?: throw IllegalArgumentException("Unknown memory: $it") }
        require(memories.all { it.provenance == Provenance.VERIFIED.name && !it.isQuarantined }) {
            "Candidate insights may only synthesize verified, non-quarantined memories."
        }
        val now = System.currentTimeMillis()
        val entity = CandidateInsightEntity(
            title = title.trim(),
            summary = summary.trim(),
            contributingMemoryIds = distinctIds.joinToString(","),
            status = "CANDIDATE",
            createdAtMs = now,
            updatedAtMs = now,
            provenance = Provenance.PRESENTED_UNVERIFIED.name
        )
        val id = candidateInsightDao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun listCandidateInsights(status: String? = null): List<CandidateInsightEntity> =
        if (status.isNullOrBlank()) candidateInsightDao.getAllSnapshot() else candidateInsightDao.getByStatus(status)

    suspend fun reviewCandidateInsight(id: Long, decision: String): CandidateInsightEntity? {
        val normalized = decision.trim().uppercase()
        val allowed = setOf("APPROVE", "REJECT", "DEFER")
        require(normalized in allowed) { "Unsupported insight review decision: $decision" }
        val status = when (normalized) {
            "APPROVE" -> "APPROVED"
            "REJECT" -> "REJECTED"
            else -> "DEFERRED"
        }
        val now = System.currentTimeMillis()
        candidateInsightDao.reviewById(id, status, normalized, now, now)
        return candidateInsightDao.getById(id)
    }

    suspend fun saveJournal(
        date: String = LocalDate.now().toString(),
        title: String,
        body: String
    ): JournalEntity {
        val cleanDate = date.trim()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        val existing = journalDao.getByDate(cleanDate)
        // Guard against accidental empty-body overwrites wiping an existing journal day
        if (existing != null && cleanBody.isEmpty() && existing.body.isNotBlank()) {
            return existing
        }
        val entity = JournalEntity(
            date = cleanDate,
            title = cleanTitle.ifEmpty { existing?.title.orEmpty() },
            body = cleanBody,
            updatedAt = System.currentTimeMillis(),
            provenance = existing?.provenance ?: Provenance.PRESENTED_UNVERIFIED.name,
            isQuarantined = existing?.isQuarantined ?: false,
            quarantinedAt = existing?.quarantinedAt,
            quarantineReason = existing?.quarantineReason
        )
        journalDao.upsert(entity)
        return entity
    }

    /**
     * Append-or-create helper for assistant tool writes so calling `journal_write` multiple times
     * on the same day never wipes earlier reflections or overwrites with empty text.
     */
    suspend fun appendOrCreateJournal(
        date: String = LocalDate.now().toString(),
        title: String,
        body: String
    ): Pair<JournalEntity, Boolean> {
        val cleanDate = date.trim()
        val cleanTitle = title.trim()
        val cleanBody = body.trim()
        val existing = journalDao.getByDate(cleanDate)
        if (existing == null) {
            val created = JournalEntity(
                date = cleanDate,
                title = cleanTitle.ifEmpty { "Entry $cleanDate" },
                body = cleanBody,
                updatedAt = System.currentTimeMillis()
            )
            journalDao.upsert(created)
            return created to true
        }
        if (cleanBody.isEmpty()) {
            return existing to false
        }
        if (existing.body.contains(cleanBody, ignoreCase = false)) {
            return existing to false
        }
        val mergedBody = if (existing.body.isBlank()) {
            cleanBody
        } else {
            val heading = if (cleanTitle.isNotBlank() && !cleanTitle.equals(existing.title, ignoreCase = true)) {
                "### $cleanTitle\n$cleanBody"
            } else {
                cleanBody
            }
            "${existing.body.trimEnd()}\n\n$heading"
        }
        val updated = existing.copy(
            title = existing.title.ifBlank { cleanTitle.ifEmpty { "Entry $cleanDate" } },
            body = mergedBody,
            updatedAt = System.currentTimeMillis()
        )
        journalDao.upsert(updated)
        return updated to true
    }

    suspend fun deleteJournal(date: String) = journalDao.deleteByDate(date)

    suspend fun setJournalProvenance(date: String, provenance: Provenance): Boolean =
        journalDao.updateProvenance(date.trim(), provenance.name) > 0

    suspend fun promoteJournalToVerified(date: String): Boolean =
        setJournalProvenance(date, Provenance.VERIFIED)

    suspend fun quarantineJournal(
        date: String,
        reason: String,
        quarantinedAt: Long = System.currentTimeMillis()
    ): Boolean = journalDao.quarantineByDate(date.trim(), quarantinedAt, reason.trim()) > 0

    suspend fun liftJournalQuarantine(date: String): Boolean =
        journalDao.liftQuarantineByDate(date.trim()) > 0

    suspend fun getJournalByDate(date: String): JournalEntity? = journalDao.getByDate(date)

    suspend fun getAllJournalsSnapshot(): List<JournalEntity> = journalDao.getAllSnapshot()

    suspend fun getRecentJournalsSnapshot(limit: Int = 7): List<JournalEntity> =
        journalDao.getRecentSnapshot(limit)

    suspend fun searchJournals(query: String, limit: Int = 20): List<JournalEntity> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            journalDao.getRecentSnapshot(limit)
        } else {
            journalDao.search(SqlLike.escape(trimmed), limit)
        }
    }

    suspend fun saveDreamLog(
        id: String? = null,
        date: String = LocalDate.now().toString(),
        title: String,
        summary: String,
        themes: String,
        phiPeak: Float = 0.75f,
        createdAt: Long? = null
    ): DreamLogEntity {
        val now = System.currentTimeMillis()
        val entity = DreamLogEntity(
            id = id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            date = date.trim().ifEmpty { LocalDate.now().toString() },
            title = title.trim().ifEmpty { "Morning Report ${date.trim()}" },
            summary = summary.trim(),
            themes = themes.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", "),
            phiPeak = if (phiPeak.isFinite()) phiPeak.coerceIn(0f, 1f) else 0.75f,
            createdAt = createdAt ?: now,
            updatedAt = now
        )
        dreamLogDao.upsert(entity)
        return entity
    }

    suspend fun deleteDreamLog(id: String) = dreamLogDao.deleteById(id)

    suspend fun setDreamLogProvenance(id: String, provenance: Provenance): Boolean =
        dreamLogDao.updateProvenance(id.trim(), provenance.name) > 0

    suspend fun promoteDreamLogToVerified(id: String): Boolean =
        setDreamLogProvenance(id, Provenance.VERIFIED)

    suspend fun quarantineDreamLog(
        id: String,
        reason: String,
        quarantinedAt: Long = System.currentTimeMillis()
    ): Boolean = dreamLogDao.quarantineById(id.trim(), quarantinedAt, reason.trim()) > 0

    suspend fun liftDreamLogQuarantine(id: String): Boolean =
        dreamLogDao.liftQuarantineById(id.trim()) > 0

    suspend fun saveDocument(document: DocumentEntity): DocumentEntity {
        documentDao.upsert(document)
        return document
    }

    suspend fun updateDocumentMetadata(document: DocumentEntity, notes: String, tags: String): DocumentEntity {
        val normalizedTags = tags
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(", ")
        val updated = document.copy(
            notes = notes.trim(),
            tags = normalizedTags,
            updatedAt = System.currentTimeMillis()
        )
        documentDao.upsert(updated)
        return updated
    }

    suspend fun deleteDocument(id: String) = documentDao.deleteById(id)

    suspend fun setDocumentProvenance(id: String, provenance: Provenance): Boolean =
        documentDao.updateProvenance(id.trim(), provenance.name) > 0

    suspend fun promoteDocumentToVerified(id: String): Boolean =
        setDocumentProvenance(id, Provenance.VERIFIED)

    suspend fun quarantineDocument(
        id: String,
        reason: String,
        quarantinedAt: Long = System.currentTimeMillis()
    ): Boolean = documentDao.quarantineById(id.trim(), quarantinedAt, reason.trim()) > 0

    suspend fun liftDocumentQuarantine(id: String): Boolean =
        documentDao.liftQuarantineById(id.trim()) > 0

    suspend fun getAllDocumentsSnapshot(): List<DocumentEntity> = documentDao.getAllSnapshot()

    suspend fun searchDocuments(query: String, limit: Int = 20): List<DocumentEntity> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            documentDao.getAllSnapshot().take(limit)
        } else {
            documentDao.search(SqlLike.escape(trimmed), limit)
        }
    }

    suspend fun findDocumentByIdOrName(idOrName: String): DocumentEntity? {
        val needle = idOrName.trim()
        if (needle.isEmpty()) return null
        val all = documentDao.getAllSnapshot()
        return all.firstOrNull {
            it.id.equals(needle, ignoreCase = true) ||
                it.id.startsWith(needle, ignoreCase = true) ||
                it.fileName.equals(needle, ignoreCase = true) ||
                it.fileName.contains(needle, ignoreCase = true)
        }
    }

    suspend fun getAllDreamLogsSnapshot(): List<DreamLogEntity> = dreamLogDao.getAllSnapshot()

    // --- Retrieval manifest audit (hashes/IDs/counts only, never raw content) ---

    suspend fun recordRetrievalManifest(entry: RetrievalManifestEntity): Long =
        retrievalManifestDao.insert(entry)

    suspend fun getRetrievalManifestCount(): Int = retrievalManifestDao.count()

    suspend fun getRetrievalManifestsOlderThanLatest(keepCount: Int): List<RetrievalManifestEntity> =
        retrievalManifestDao.getOlderThanLatest(keepCount)

    suspend fun deleteRetrievalManifests(ids: List<Long>) {
        if (ids.isNotEmpty()) retrievalManifestDao.deleteByIds(ids)
    }

    suspend fun recordManifestArchiveOutcome(archived: Int, failures: Int) = database.withTransaction {
        val meta = auditMetaDao.get() ?: AuditMetaEntity(updatedAtMs = System.currentTimeMillis())
        auditMetaDao.upsert(
            meta.copy(
                retrievalManifestArchivedCount = meta.retrievalManifestArchivedCount + archived,
                retrievalManifestArchiveFailures = meta.retrievalManifestArchiveFailures + failures,
                archiveWarningFlag = meta.archiveWarningFlag || failures > 0,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun getRecentDreamLogsSnapshot(limit: Int = 7): List<DreamLogEntity> =
        dreamLogDao.getRecentSnapshot(limit)

    suspend fun searchDreamLogs(query: String, limit: Int = 20): List<DreamLogEntity> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            dreamLogDao.getRecentSnapshot(limit)
        } else {
            dreamLogDao.search(SqlLike.escape(trimmed), limit)
        }
    }

    internal suspend fun importBundleNonDestructive(
        bundle: SevenBackupBundle,
        restoredDocuments: List<DocumentEntity>
    ): ImportReport = database.withTransaction {
        val memBefore = memoryDao.count()
        val jrnBefore = journalDao.count()
        val drmBefore = dreamLogDao.count()
        val docBefore = documentDao.count()

        val existingMemoriesById = memoryDao.getAllSnapshot().associateBy { it.id }
        val existingJournalsByDate = journalDao.getAllSnapshot().associateBy { it.date }
        val existingDreamsById = dreamLogDao.getAllSnapshot().associateBy { it.id }

        // Schema v2: bundles may carry provenance/quarantine state. Live rows win on
        // collision (non-destructive); new rows restore the bundle's state when present,
        // otherwise fall back to the recall-ineligible PRESENTED_UNVERIFIED default.
        fun backupProvenance(raw: String?, existing: String?): String =
            existing ?: raw?.let { Provenance.parseOrLegacy(it).name }
                ?: Provenance.PRESENTED_UNVERIFIED.name

        val memories = bundle.memories.map {
            val existing = existingMemoriesById[it.id]
            MemoryEntity(
                id = it.id,
                title = it.title,
                body = it.body,
                tags = it.tags,
                pinned = it.pinned,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt,
                provenance = backupProvenance(it.provenance, existing?.provenance),
                isQuarantined = existing?.isQuarantined ?: it.isQuarantined,
                quarantinedAt = existing?.quarantinedAt ?: it.quarantinedAt,
                quarantineReason = existing?.quarantineReason ?: it.quarantineReason
            )
        }
        val journals = bundle.journals.map {
            val existing = existingJournalsByDate[it.date]
            JournalEntity(
                date = it.date,
                title = it.title,
                body = it.body,
                updatedAt = it.updatedAt,
                provenance = backupProvenance(it.provenance, existing?.provenance),
                isQuarantined = existing?.isQuarantined ?: it.isQuarantined,
                quarantinedAt = existing?.quarantinedAt ?: it.quarantinedAt,
                quarantineReason = existing?.quarantineReason ?: it.quarantineReason
            )
        }
        val dreams = bundle.dreamLogs.map {
            val existing = existingDreamsById[it.id]
            DreamLogEntity(
                id = it.id,
                date = it.date,
                title = it.title,
                summary = it.summary,
                themes = it.themes,
                phiPeak = if (it.phiPeak.isFinite()) it.phiPeak.coerceIn(0f, 1f) else 0.75f,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt,
                provenance = backupProvenance(it.provenance, existing?.provenance),
                isQuarantined = existing?.isQuarantined ?: it.isQuarantined,
                quarantinedAt = existing?.quarantinedAt ?: it.quarantinedAt,
                quarantineReason = existing?.quarantineReason ?: it.quarantineReason
            )
        }
        if (memories.isNotEmpty()) memoryDao.upsertAll(memories)
        if (journals.isNotEmpty()) journalDao.upsertAll(journals)
        if (dreams.isNotEmpty()) dreamLogDao.upsertAll(dreams)
        if (restoredDocuments.isNotEmpty()) {
            // Documents are staged before this transaction; merge with live rows so a
            // colliding ID keeps its review state instead of being reset by the bundle.
            val existingDocsById = documentDao.getAllSnapshot().associateBy { it.id }
            documentDao.upsertAll(restoredDocuments.map { doc ->
                val existing = existingDocsById[doc.id]
                doc.copy(
                    provenance = backupProvenance(doc.provenance, existing?.provenance),
                    isQuarantined = existing?.isQuarantined ?: doc.isQuarantined,
                    quarantinedAt = existing?.quarantinedAt ?: doc.quarantinedAt,
                    quarantineReason = existing?.quarantineReason ?: doc.quarantineReason
                )
            })
        }

        // Schema v3: restore associative edges and candidate insights (non-destructive upsert).
        if (bundle.memoryAssociations.isNotEmpty()) {
            val existingAssocById = memoryAssociationDao.getAllSnapshot().associateBy { it.id }
            memoryAssociationDao.insertAll(bundle.memoryAssociations.map { rec ->
                val existing = existingAssocById[rec.id]
                MemoryAssociationEntity(
                    id = rec.id,
                    fromMemoryId = rec.fromMemoryId,
                    toMemoryId = rec.toMemoryId,
                    relationType = rec.relationType,
                    confidence = rec.confidence,
                    sourceTurnId = rec.sourceTurnId,
                    note = rec.note,
                    createdAtMs = rec.createdAtMs,
                    updatedAtMs = rec.updatedAtMs,
                    provenance = backupProvenance(rec.provenance, existing?.provenance),
                    isInvalidated = existing?.isInvalidated ?: rec.isInvalidated,
                    invalidatedAtMs = existing?.invalidatedAtMs ?: rec.invalidatedAtMs,
                    invalidationReason = existing?.invalidationReason ?: rec.invalidationReason
                )
            })
        }
        if (bundle.candidateInsights.isNotEmpty()) {
            val existingInsightById = candidateInsightDao.getAllSnapshot().associateBy { it.id }
            candidateInsightDao.insertAll(bundle.candidateInsights.map { rec ->
                val existing = existingInsightById[rec.id]
                CandidateInsightEntity(
                    id = rec.id,
                    title = rec.title,
                    summary = rec.summary,
                    contributingMemoryIds = rec.contributingMemoryIds,
                    status = rec.status,
                    createdAtMs = rec.createdAtMs,
                    updatedAtMs = rec.updatedAtMs,
                    provenance = backupProvenance(rec.provenance, existing?.provenance),
                    reviewedAtMs = existing?.reviewedAtMs ?: rec.reviewedAtMs,
                    reviewDecision = existing?.reviewDecision ?: rec.reviewDecision
                )
            })
        }

        ImportReport(
            memoriesBefore = memBefore,
            memoriesAfter = memoryDao.count(),
            journalsBefore = jrnBefore,
            journalsAfter = journalDao.count(),
            dreamLogsBefore = drmBefore,
            dreamLogsAfter = dreamLogDao.count(),
            documentsBefore = docBefore,
            documentsAfter = documentDao.count()
        )
    }
}
