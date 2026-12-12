package com.seven.companion.data

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

class SevenRepository(
    private val chatDao: ChatDao,
    private val memoryDao: MemoryDao,
    private val journalDao: JournalDao,
    private val dreamLogDao: DreamLogDao
) {
    val chatMessages: Flow<List<ChatMessageEntity>> = chatDao.observeAll()
    val memories: Flow<List<MemoryEntity>> = memoryDao.observeAll()
    val journals: Flow<List<JournalEntity>> = journalDao.observeAll()
    val dreamLogs: Flow<List<DreamLogEntity>> = dreamLogDao.observeAll()

    val memoryCount: Flow<Int> = memoryDao.observeCount()
    val pinnedMemoryCount: Flow<Int> = memoryDao.observePinnedCount()
    val journalCount: Flow<Int> = journalDao.observeCount()
    val dreamLogCount: Flow<Int> = dreamLogDao.observeCount()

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

    suspend fun getAllMemoriesSnapshot(): List<MemoryEntity> = memoryDao.getAllSnapshot()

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
        val entity = JournalEntity(
            date = date.trim(),
            title = title.trim(),
            body = body.trim(),
            updatedAt = System.currentTimeMillis()
        )
        journalDao.upsert(entity)
        return entity
    }

    suspend fun deleteJournal(date: String) = journalDao.deleteByDate(date)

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
            phiPeak = phiPeak.coerceIn(0f, 1f),
            createdAt = createdAt ?: now,
            updatedAt = now
        )
        dreamLogDao.upsert(entity)
        return entity
    }

    suspend fun deleteDreamLog(id: String) = dreamLogDao.deleteById(id)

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

    suspend fun importBundleNonDestructive(bundle: SevenBackupBundle): ImportReport {
        val memBefore = memoryDao.count()
        val jrnBefore = journalDao.count()
        val drmBefore = dreamLogDao.count()

        val memories = bundle.memories.map {
            MemoryEntity(
                id = it.id,
                title = it.title,
                body = it.body,
                tags = it.tags,
                pinned = it.pinned,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }
        val journals = bundle.journals.map {
            JournalEntity(
                date = it.date,
                title = it.title,
                body = it.body,
                updatedAt = it.updatedAt
            )
        }
        val dreams = bundle.dreamLogs.map {
            DreamLogEntity(
                id = it.id,
                date = it.date,
                title = it.title,
                summary = it.summary,
                themes = it.themes,
                phiPeak = it.phiPeak.coerceIn(0f, 1f),
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }
        if (memories.isNotEmpty()) memoryDao.upsertAll(memories)
        if (journals.isNotEmpty()) journalDao.upsertAll(journals)
        if (dreams.isNotEmpty()) dreamLogDao.upsertAll(dreams)

        return ImportReport(
            memoriesBefore = memBefore,
            memoriesAfter = memoryDao.count(),
            journalsBefore = jrnBefore,
            journalsAfter = journalDao.count(),
            dreamLogsBefore = drmBefore,
            dreamLogsAfter = dreamLogDao.count()
        )
    }
}
