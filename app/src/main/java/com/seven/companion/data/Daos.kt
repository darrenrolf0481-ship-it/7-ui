package com.seven.companion.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    fun observeAll(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    suspend fun getAllSnapshot(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearAll()

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun deleteById(id: Long)
}

/**
 * Minimal non-content projection for Phase 1 read-only memory inventory.
 * Note: The Room column name is `is_quarantined` (correcting the handoff SQL typo `isQuarantined`).
 * Never selects title, body, tags, quarantined_at, or quarantine_reason.
 */
data class MemoryAuditProjection(
    val id: String,
    val provenance: String?,
    @ColumnInfo(name = "is_quarantined")
    val isQuarantined: Boolean,
    val pinned: Boolean
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY pinned DESC, updatedAt DESC")
    fun observeAll(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM memories ORDER BY pinned DESC, updatedAt DESC")
    suspend fun getAllSnapshot(): List<MemoryEntity>

    /**
     * Single consistent read-only projection for Phase 1 memory inventory.
     * Reference aggregate SQL uses `is_quarantined` (not `isQuarantined`):
     *   SELECT CASE WHEN provenance IN ('VERIFIED','PRESENTED_UNVERIFIED','TRANSCRIPT','LORE','LEGACY_UNREVIEWED')
     *               THEN provenance ELSE 'UNKNOWN' END AS category,
     *          COUNT(*) AS total,
     *          SUM(CASE WHEN is_quarantined = 1 THEN 1 ELSE 0 END) AS quarantined,
     *          SUM(CASE WHEN pinned = 1 THEN 1 ELSE 0 END) AS pinned_count
     *   FROM memories GROUP BY category;
     */
    @Query("SELECT id, provenance, is_quarantined, pinned FROM memories")
    suspend fun getAuditProjection(): List<MemoryAuditProjection>

    @Query("SELECT * FROM memories WHERE pinned = 1 ORDER BY updatedAt DESC")
    suspend fun getPinnedSnapshot(): List<MemoryEntity>

    @Query(
        "SELECT * FROM memories WHERE title LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR body LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR tags LIKE '%' || :query || '%' ESCAPE '\\' " +
            "ORDER BY pinned DESC, updatedAt DESC LIMIT :limit"
    )
    suspend fun search(query: String, limit: Int = 20): List<MemoryEntity>

    @Query("SELECT COUNT(*) FROM memories")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM memories")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM memories WHERE pinned = 1")
    fun observePinnedCount(): Flow<Int>

    @Upsert
    suspend fun upsert(memory: MemoryEntity)

    @Upsert
    suspend fun upsertAll(memories: List<MemoryEntity>)

    @Query("SELECT * FROM memories WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MemoryEntity?

    @Query("SELECT * FROM memories ORDER BY pinned DESC, updatedAt DESC LIMIT :limit OFFSET :offset")
    suspend fun getAllSnapshotPage(limit: Int, offset: Int): List<MemoryEntity>

    @Query(
        "SELECT * FROM memories WHERE title LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR body LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR tags LIKE '%' || :query || '%' ESCAPE '\\' " +
            "ORDER BY pinned DESC, updatedAt DESC LIMIT :limit OFFSET :offset"
    )
    suspend fun searchPage(query: String, limit: Int, offset: Int): List<MemoryEntity>

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE memories SET provenance = :provenance WHERE id = :id")
    suspend fun updateProvenance(id: String, provenance: String): Int

    @Query(
        "UPDATE memories SET is_quarantined = 1, quarantined_at = :quarantinedAt, " +
            "quarantine_reason = :reason WHERE id = :id"
    )
    suspend fun quarantineById(id: String, quarantinedAt: Long, reason: String): Int

    @Query(
        "UPDATE memories SET is_quarantined = 0, quarantined_at = NULL, " +
            "quarantine_reason = NULL WHERE id = :id"
    )
    suspend fun liftQuarantineById(id: String): Int

    @Query(
        "UPDATE memories SET provenance = :newProvenance " +
            "WHERE id = :id AND updatedAt = :expectedUpdatedAt AND is_quarantined = 0"
    )
    suspend fun updateProvenanceIfVersionMatches(
        id: String,
        expectedUpdatedAt: Long,
        newProvenance: String
    ): Int

    @Query(
        "UPDATE memories SET is_quarantined = 0, quarantined_at = NULL, quarantine_reason = NULL " +
            "WHERE id = :id AND updatedAt = :expectedUpdatedAt"
    )
    suspend fun releaseQuarantineIfVersionMatches(
        id: String,
        expectedUpdatedAt: Long
    ): Int

    @Query("UPDATE memories SET is_quarantined = :isQuarantined WHERE id = :id")
    suspend fun restoreQuarantine(id: String, isQuarantined: Boolean): Int
}

@Dao
interface MemoryReviewHistoryDao {
    @Query("SELECT * FROM memory_review_history ORDER BY timestamp_ms DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<MemoryReviewHistoryEntity>>

    @Query("SELECT * FROM memory_review_history WHERE batch_id = :batchId ORDER BY id ASC")
    suspend fun getByBatchId(batchId: String): List<MemoryReviewHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: MemoryReviewHistoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<MemoryReviewHistoryEntity>)

    @Query(
        "UPDATE memory_review_history SET undone_by_batch_id = :undoneByBatchId " +
            "WHERE batch_id = :batchId AND undone_by_batch_id IS NULL"
    )
    suspend fun markBatchUndone(batchId: String, undoneByBatchId: String)

    @Query(
        "UPDATE memory_review_history SET undone_by_batch_id = :undoneByBatchId " +
            "WHERE id = :entryId AND undone_by_batch_id IS NULL"
    )
    suspend fun markEntryUndone(entryId: Long, undoneByBatchId: String)
}

@Dao
interface JournalDao {
    @Query("SELECT * FROM journals ORDER BY date DESC")
    fun observeAll(): Flow<List<JournalEntity>>

    @Query("SELECT * FROM journals ORDER BY date DESC")
    suspend fun getAllSnapshot(): List<JournalEntity>

    @Query("SELECT * FROM journals ORDER BY date DESC LIMIT :limit")
    suspend fun getRecentSnapshot(limit: Int = 7): List<JournalEntity>

    @Query("SELECT * FROM journals WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): JournalEntity?

    @Query(
        "SELECT * FROM journals WHERE date LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR title LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR body LIKE '%' || :query || '%' ESCAPE '\\' " +
            "ORDER BY date DESC LIMIT :limit"
    )
    suspend fun search(query: String, limit: Int = 20): List<JournalEntity>

    @Query("SELECT COUNT(*) FROM journals")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM journals")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(journal: JournalEntity)

    @Upsert
    suspend fun upsertAll(journals: List<JournalEntity>)

    @Query("DELETE FROM journals WHERE date = :date")
    suspend fun deleteByDate(date: String)

    @Query("UPDATE journals SET provenance = :provenance WHERE date = :date")
    suspend fun updateProvenance(date: String, provenance: String): Int

    @Query(
        "UPDATE journals SET is_quarantined = 1, quarantined_at = :quarantinedAt, " +
            "quarantine_reason = :reason WHERE date = :date"
    )
    suspend fun quarantineByDate(date: String, quarantinedAt: Long, reason: String): Int

    @Query(
        "UPDATE journals SET is_quarantined = 0, quarantined_at = NULL, " +
            "quarantine_reason = NULL WHERE date = :date"
    )
    suspend fun liftQuarantineByDate(date: String): Int
}

@Dao
interface DreamLogDao {
    @Query("SELECT * FROM dream_logs ORDER BY date DESC, updatedAt DESC")
    fun observeAll(): Flow<List<DreamLogEntity>>

    @Query("SELECT * FROM dream_logs ORDER BY date DESC, updatedAt DESC")
    suspend fun getAllSnapshot(): List<DreamLogEntity>

    @Query("SELECT * FROM dream_logs ORDER BY date DESC, updatedAt DESC LIMIT :limit")
    suspend fun getRecentSnapshot(limit: Int = 7): List<DreamLogEntity>

    @Query(
        "SELECT * FROM dream_logs WHERE date LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR title LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR summary LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR themes LIKE '%' || :query || '%' ESCAPE '\\' " +
            "ORDER BY date DESC, updatedAt DESC LIMIT :limit"
    )
    suspend fun search(query: String, limit: Int = 20): List<DreamLogEntity>

    @Query("SELECT COUNT(*) FROM dream_logs")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dream_logs")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(entry: DreamLogEntity)

    @Upsert
    suspend fun upsertAll(entries: List<DreamLogEntity>)

    @Query("DELETE FROM dream_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE dream_logs SET provenance = :provenance WHERE id = :id")
    suspend fun updateProvenance(id: String, provenance: String): Int

    @Query(
        "UPDATE dream_logs SET is_quarantined = 1, quarantined_at = :quarantinedAt, " +
            "quarantine_reason = :reason WHERE id = :id"
    )
    suspend fun quarantineById(id: String, quarantinedAt: Long, reason: String): Int

    @Query(
        "UPDATE dream_logs SET is_quarantined = 0, quarantined_at = NULL, " +
            "quarantine_reason = NULL WHERE id = :id"
    )
    suspend fun liftQuarantineById(id: String): Int
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllSnapshot(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DocumentEntity?

    @Query(
        "SELECT * FROM documents WHERE fileName LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR category LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR mimeType LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR notes LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR tags LIKE '%' || :query || '%' ESCAPE '\\' " +
            "OR extractedText LIKE '%' || :query || '%' ESCAPE '\\' " +
            "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun search(query: String, limit: Int = 20): List<DocumentEntity>

    @Query("SELECT COUNT(*) FROM documents")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(document: DocumentEntity)

    @Upsert
    suspend fun upsertAll(documents: List<DocumentEntity>)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE documents SET provenance = :provenance WHERE id = :id")
    suspend fun updateProvenance(id: String, provenance: String): Int

    @Query(
        "UPDATE documents SET is_quarantined = 1, quarantined_at = :quarantinedAt, " +
            "quarantine_reason = :reason WHERE id = :id"
    )
    suspend fun quarantineById(id: String, quarantinedAt: Long, reason: String): Int

    @Query(
        "UPDATE documents SET is_quarantined = 0, quarantined_at = NULL, " +
            "quarantine_reason = NULL WHERE id = :id"
    )
    suspend fun liftQuarantineById(id: String): Int
}

@Dao
interface RetrievalManifestDao {
    @Insert
    suspend fun insert(entry: RetrievalManifestEntity): Long

    @Query("SELECT * FROM retrieval_manifest ORDER BY timestamp_ms DESC, id DESC LIMIT :limit")
    suspend fun getLatest(limit: Int = 50): List<RetrievalManifestEntity>

    @Query("SELECT COUNT(*) FROM retrieval_manifest")
    suspend fun count(): Int

    @Query(
        "SELECT * FROM retrieval_manifest WHERE id NOT IN " +
            "(SELECT id FROM retrieval_manifest ORDER BY timestamp_ms DESC, id DESC LIMIT :keepCount) " +
            "ORDER BY timestamp_ms ASC, id ASC"
    )
    suspend fun getOlderThanLatest(keepCount: Int = SecurityContextPolicy.MAX_RETRIEVAL_MANIFEST_ROWS): List<RetrievalManifestEntity>

    @Query("DELETE FROM retrieval_manifest WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

@Dao
interface AuditMetaDao {
    @Query("SELECT * FROM audit_meta WHERE id = 1 LIMIT 1")
    suspend fun get(): AuditMetaEntity?

    @Query("SELECT * FROM audit_meta WHERE id = 1 LIMIT 1")
    fun observe(): Flow<AuditMetaEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: AuditMetaEntity)
}

@Dao
interface MemoryAssociationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(association: MemoryAssociationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(associations: List<MemoryAssociationEntity>)

    @Query("SELECT * FROM memory_associations WHERE from_memory_id = :memoryId OR to_memory_id = :memoryId ORDER BY created_at_ms DESC, id DESC")
    suspend fun getForMemory(memoryId: String): List<MemoryAssociationEntity>

    @Query("SELECT * FROM memory_associations WHERE from_memory_id = :fromId AND to_memory_id = :toId AND relation_type = :relationType LIMIT 1")
    suspend fun findExact(fromId: String, toId: String, relationType: String): MemoryAssociationEntity?

    @Query("SELECT * FROM memory_associations ORDER BY created_at_ms DESC, id DESC LIMIT :limit")
    suspend fun getLatest(limit: Int = 100): List<MemoryAssociationEntity>

    @Query("SELECT * FROM memory_associations ORDER BY created_at_ms DESC, id DESC")
    suspend fun getAllSnapshot(): List<MemoryAssociationEntity>

    @Query("SELECT COUNT(*) FROM memory_associations")
    suspend fun count(): Int

    @Query(
        "UPDATE memory_associations SET is_invalidated = 1, invalidated_at_ms = :invalidatedAtMs, " +
            "invalidation_reason = :reason, updated_at_ms = :updatedAtMs WHERE id = :id"
    )
    suspend fun invalidateById(id: Long, invalidatedAtMs: Long, reason: String, updatedAtMs: Long): Int
}

@Dao
interface CandidateInsightDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(insight: CandidateInsightEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(insights: List<CandidateInsightEntity>)

    @Query("SELECT * FROM candidate_insights ORDER BY created_at_ms DESC, id DESC")
    suspend fun getAllSnapshot(): List<CandidateInsightEntity>

    @Query("SELECT * FROM candidate_insights WHERE status = :status ORDER BY created_at_ms DESC, id DESC")
    suspend fun getByStatus(status: String): List<CandidateInsightEntity>

    @Query("SELECT * FROM candidate_insights WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CandidateInsightEntity?

    @Query("UPDATE candidate_insights SET status = :status, review_decision = :decision, reviewed_at_ms = :reviewedAtMs, updated_at_ms = :updatedAtMs WHERE id = :id")
    suspend fun reviewById(id: Long, status: String, decision: String, reviewedAtMs: Long, updatedAtMs: Long): Int

    @Query("SELECT COUNT(*) FROM candidate_insights")
    suspend fun count(): Int
}
