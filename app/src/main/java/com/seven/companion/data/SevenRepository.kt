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

    val chatMessages: Flow<List<ChatMessageEntity>> = chatDao.observeAll()
    val memories: Flow<List<MemoryEntity>> = memoryDao.observeAll()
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

    /**
     * Phase 1 local, read-only, counts-only inventory of the `memories` table.
     * Single consistent Room projection read; zero writes, zero network calls, zero IDs returned.
     */
    suspend fun runMemoryAudit(): MemoryAuditState = MemoryAuditRunner.run(
        readRows = { memoryDao.getAuditProjection() },
        legacyCoreAllowlist = SecurityContextPolicy.LEGACY_CORE_ALLOWLIST
    )

    suspend fun getPinnedMemoriesSnapshot(): List<MemoryEntity> = memoryDao.getPinnedSnapshot()

    suspend fun searchMemories(query: String, limit: Int = 20): List<MemoryEntity> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            memoryDao.getAllSnapshot().take(limit)
        } else {
            memoryDao.search(SqlLike.escape(trimmed), limit)
        }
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
                provenance = existing?.provenance ?: Provenance.PRESENTED_UNVERIFIED.name,
                isQuarantined = existing?.isQuarantined ?: false,
                quarantinedAt = existing?.quarantinedAt,
                quarantineReason = existing?.quarantineReason
            )
        }
        val journals = bundle.journals.map {
            val existing = existingJournalsByDate[it.date]
            JournalEntity(
                date = it.date,
                title = it.title,
                body = it.body,
                updatedAt = it.updatedAt,
                provenance = existing?.provenance ?: Provenance.PRESENTED_UNVERIFIED.name,
                isQuarantined = existing?.isQuarantined ?: false,
                quarantinedAt = existing?.quarantinedAt,
                quarantineReason = existing?.quarantineReason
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
                provenance = existing?.provenance ?: Provenance.PRESENTED_UNVERIFIED.name,
                isQuarantined = existing?.isQuarantined ?: false,
                quarantinedAt = existing?.quarantinedAt,
                quarantineReason = existing?.quarantineReason
            )
        }
        if (memories.isNotEmpty()) memoryDao.upsertAll(memories)
        if (journals.isNotEmpty()) journalDao.upsertAll(journals)
        if (dreams.isNotEmpty()) dreamLogDao.upsertAll(dreams)
        if (restoredDocuments.isNotEmpty()) documentDao.upsertAll(restoredDocuments)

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
