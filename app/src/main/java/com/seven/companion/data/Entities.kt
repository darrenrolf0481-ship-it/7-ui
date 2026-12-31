package com.seven.companion.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val timestamp: Long,
    val hasSnapshotAttachment: Boolean = false
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val tags: String, // comma-separated normalized tags
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(name = "provenance")
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "is_quarantined")
    val isQuarantined: Boolean = false,
    @ColumnInfo(name = "quarantined_at")
    val quarantinedAt: Long? = null,
    @ColumnInfo(name = "quarantine_reason")
    val quarantineReason: String? = null
)

@Entity(tableName = "journals")
data class JournalEntity(
    @PrimaryKey val date: String, // YYYY-MM-DD
    val title: String,
    val body: String,
    val updatedAt: Long,
    @ColumnInfo(name = "provenance")
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "is_quarantined")
    val isQuarantined: Boolean = false,
    @ColumnInfo(name = "quarantined_at")
    val quarantinedAt: Long? = null,
    @ColumnInfo(name = "quarantine_reason")
    val quarantineReason: String? = null
)

@Entity(tableName = "dream_logs")
data class DreamLogEntity(
    @PrimaryKey val id: String,
    val date: String, // YYYY-MM-DD
    val title: String,
    val summary: String,
    val themes: String, // comma-separated normalized themes
    val phiPeak: Float, // 0f..1f resonance level during synthesis
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(name = "provenance")
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "is_quarantined")
    val isQuarantined: Boolean = false,
    @ColumnInfo(name = "quarantined_at")
    val quarantinedAt: Long? = null,
    @ColumnInfo(name = "quarantine_reason")
    val quarantineReason: String? = null
)

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val mimeType: String,
    val category: String, // TEXT | PDF | IMAGE | AUDIO | VIDEO | FILE
    val byteSize: Long,
    val notes: String = "",
    val tags: String = "",
    val extractedText: String = "",
    val storageFileName: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(name = "provenance")
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "is_quarantined")
    val isQuarantined: Boolean = false,
    @ColumnInfo(name = "quarantined_at")
    val quarantinedAt: Long? = null,
    @ColumnInfo(name = "quarantine_reason")
    val quarantineReason: String? = null
)

/**
 * Per-turn retrieval audit manifest. Stores hashes, IDs, scores, char counts, and toggle state
 * ONLY — never raw body text.
 */
@Entity(
    tableName = "retrieval_manifest",
    indices = [Index(value = ["timestamp_ms"])]
)
data class RetrievalManifestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "turn_id") val turnId: String,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "surfaces_queried") val surfacesQueried: String,
    @ColumnInfo(name = "toggle_state_json") val toggleStateJson: String,
    @ColumnInfo(name = "included_items_json") val includedItemsJson: String,
    @ColumnInfo(name = "excluded_items_json") val excludedItemsJson: String,
    @ColumnInfo(name = "overflow_items_json") val overflowItemsJson: String,
    @ColumnInfo(name = "total_prompt_chars") val totalPromptChars: Int,
    @ColumnInfo(name = "prompt_char_budget") val promptCharBudget: Int,
    @ColumnInfo(name = "budget_exceeded") val budgetExceeded: Boolean = false
)

/**
 * Singleton row (`id = 1`) holding persistent archive/eviction counters and warning flag.
 */
@Entity(tableName = "audit_meta")
data class AuditMetaEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "retrieval_manifest_archived_count") val retrievalManifestArchivedCount: Long = 0L,
    @ColumnInfo(name = "retrieval_manifest_archive_failures") val retrievalManifestArchiveFailures: Long = 0L,
    @ColumnInfo(name = "retrieval_manifest_unarchived_evictions") val retrievalManifestUnarchivedEvictions: Long = 0L,
    @ColumnInfo(name = "diagnostic_log_archived_count") val diagnosticLogArchivedCount: Long = 0L,
    @ColumnInfo(name = "diagnostic_log_archive_failures") val diagnosticLogArchiveFailures: Long = 0L,
    @ColumnInfo(name = "diagnostic_log_evicted_count") val diagnosticLogEvictedCount: Long = 0L,
    @ColumnInfo(name = "resonance_buffer_archived_count") val resonanceBufferArchivedCount: Long = 0L,
    @ColumnInfo(name = "resonance_buffer_archive_failures") val resonanceBufferArchiveFailures: Long = 0L,
    @ColumnInfo(name = "resonance_buffer_evicted_count") val resonanceBufferEvictedCount: Long = 0L,
    @ColumnInfo(name = "archive_warning_flag") val archiveWarningFlag: Boolean = false,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long = 0L
)

/**
 * Private local audit trail for Phase 2 Memory Review Center decisions and bulk-batch undo.
 * Stores metadata and classification transitions ONLY — never titles, bodies, tags, or secrets.
 */
@Entity(
    tableName = "memory_review_history",
    indices = [
        Index(value = ["batch_id"]),
        Index(value = ["record_id"]),
        Index(value = ["timestamp_ms"])
    ]
)
data class MemoryReviewHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    @ColumnInfo(name = "batch_id")
    val batchId: String? = null,
    @ColumnInfo(name = "record_id")
    val recordId: String,
    @ColumnInfo(name = "version_at_decision")
    val versionAtDecision: Long,
    val action: String,
    @ColumnInfo(name = "previous_provenance")
    val previousProvenance: String,
    @ColumnInfo(name = "new_provenance")
    val newProvenance: String,
    @ColumnInfo(name = "previous_quarantined")
    val previousQuarantined: Boolean,
    @ColumnInfo(name = "new_quarantined")
    val newQuarantined: Boolean,
    val actor: String = "owner_local",
    @ColumnInfo(name = "undone_by_batch_id")
    val undoneByBatchId: String? = null
)

/**
 * Additive Phase 2 associative-memory edge.
 *
 * Edges are unidirectional but dual-linkable: a query may traverse either direction.
 * They never mutate the underlying memory records and never promote provenance.
 * Edges that touch unverified memories remain belief-level metadata only.
 */
@Entity(
    tableName = "memory_associations",
    indices = [
        Index(value = ["from_memory_id"]),
        Index(value = ["to_memory_id"]),
        Index(value = ["relation_type"]),
        Index(value = ["created_at_ms"])
    ]
)
data class MemoryAssociationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "from_memory_id") val fromMemoryId: String,
    @ColumnInfo(name = "to_memory_id") val toMemoryId: String,
    @ColumnInfo(name = "relation_type") val relationType: String,
    val confidence: Float = 0.5f,
    @ColumnInfo(name = "source_turn_id") val sourceTurnId: String? = null,
    val note: String = "",
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "is_invalidated") val isInvalidated: Boolean = false,
    @ColumnInfo(name = "invalidated_at_ms") val invalidatedAtMs: Long? = null,
    @ColumnInfo(name = "invalidation_reason") val invalidationReason: String? = null
)

/**
 * Additive Phase 4 candidate higher-order insight.
 *
 * These are explicitly labeled as synthesis, not established fact, and require
 * review before any durable belief promotion. Contributing memory IDs are retained
 * for traceability.
 */
@Entity(
    tableName = "candidate_insights",
    indices = [
        Index(value = ["status"]),
        Index(value = ["created_at_ms"])
    ]
)
data class CandidateInsightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val summary: String,
    @ColumnInfo(name = "contributing_memory_ids") val contributingMemoryIds: String,
    val status: String = "CANDIDATE",
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    val provenance: String = Provenance.PRESENTED_UNVERIFIED.name,
    @ColumnInfo(name = "reviewed_at_ms") val reviewedAtMs: Long? = null,
    @ColumnInfo(name = "review_decision") val reviewDecision: String? = null
)
