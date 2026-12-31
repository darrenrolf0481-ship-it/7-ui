package com.seven.companion.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChatMessageEntity::class,
        MemoryEntity::class,
        JournalEntity::class,
        DreamLogEntity::class,
        DocumentEntity::class,
        RetrievalManifestEntity::class,
        AuditMetaEntity::class,
        MemoryReviewHistoryEntity::class,
        MemoryAssociationEntity::class,
        CandidateInsightEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class SevenDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun memoryDao(): MemoryDao
    abstract fun journalDao(): JournalDao
    abstract fun dreamLogDao(): DreamLogDao
    abstract fun documentDao(): DocumentDao
    abstract fun retrievalManifestDao(): RetrievalManifestDao
    abstract fun auditMetaDao(): AuditMetaDao
    abstract fun memoryReviewHistoryDao(): MemoryReviewHistoryDao
    abstract fun memoryAssociationDao(): MemoryAssociationDao
    abstract fun candidateInsightDao(): CandidateInsightDao

    companion object {
        private const val DB_NAME = "seven_local_companion.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dream_logs` (
                        `id` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `themes` TEXT NOT NULL,
                        `phiPeak` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `documents` (
                        `id` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `byteSize` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `tags` TEXT NOT NULL,
                        `extractedText` TEXT NOT NULL,
                        `storageFileName` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4_SECURITY = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val tables = listOf("memories", "documents", "journals", "dream_logs")
                for (table in tables) {
                    db.execSQL(
                        "ALTER TABLE `$table` ADD COLUMN `provenance` TEXT NOT NULL DEFAULT 'LEGACY_UNREVIEWED' " +
                            "CHECK(`provenance` IN ('VERIFIED','PRESENTED_UNVERIFIED','LORE','TRANSCRIPT','LEGACY_UNREVIEWED'))"
                    )
                    db.execSQL(
                        "ALTER TABLE `$table` ADD COLUMN `is_quarantined` INTEGER NOT NULL DEFAULT 0 " +
                            "CHECK(`is_quarantined` IN (0,1))"
                    )
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `quarantined_at` INTEGER")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `quarantine_reason` TEXT")
                }

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `retrieval_manifest` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `turn_id` TEXT NOT NULL,
                        `timestamp_ms` INTEGER NOT NULL,
                        `surfaces_queried` TEXT NOT NULL,
                        `toggle_state_json` TEXT NOT NULL,
                        `included_items_json` TEXT NOT NULL,
                        `excluded_items_json` TEXT NOT NULL,
                        `overflow_items_json` TEXT NOT NULL,
                        `total_prompt_chars` INTEGER NOT NULL,
                        `prompt_char_budget` INTEGER NOT NULL,
                        `budget_exceeded` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_retrieval_manifest_timestamp_ms` " +
                        "ON `retrieval_manifest` (`timestamp_ms`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_meta` (
                        `id` INTEGER PRIMARY KEY NOT NULL CHECK(`id` = 1),
                        `retrieval_manifest_archived_count` INTEGER NOT NULL DEFAULT 0,
                        `retrieval_manifest_archive_failures` INTEGER NOT NULL DEFAULT 0,
                        `retrieval_manifest_unarchived_evictions` INTEGER NOT NULL DEFAULT 0,
                        `diagnostic_log_archived_count` INTEGER NOT NULL DEFAULT 0,
                        `diagnostic_log_archive_failures` INTEGER NOT NULL DEFAULT 0,
                        `diagnostic_log_evicted_count` INTEGER NOT NULL DEFAULT 0,
                        `resonance_buffer_archived_count` INTEGER NOT NULL DEFAULT 0,
                        `resonance_buffer_archive_failures` INTEGER NOT NULL DEFAULT 0,
                        `resonance_buffer_evicted_count` INTEGER NOT NULL DEFAULT 0,
                        `archive_warning_flag` INTEGER NOT NULL DEFAULT 0 CHECK(`archive_warning_flag` IN (0,1)),
                        `updated_at_ms` INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `audit_meta` (`id`, `updated_at_ms`) VALUES (1, 0)"
                )
            }
        }

        val MIGRATION_4_5_REVIEW_HISTORY = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_review_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestamp_ms` INTEGER NOT NULL,
                        `batch_id` TEXT,
                        `record_id` TEXT NOT NULL,
                        `version_at_decision` INTEGER NOT NULL,
                        `action` TEXT NOT NULL,
                        `previous_provenance` TEXT NOT NULL,
                        `new_provenance` TEXT NOT NULL,
                        `previous_quarantined` INTEGER NOT NULL,
                        `new_quarantined` INTEGER NOT NULL,
                        `actor` TEXT NOT NULL,
                        `undone_by_batch_id` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_review_history_batch_id` ON `memory_review_history` (`batch_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_review_history_record_id` ON `memory_review_history` (`record_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_review_history_timestamp_ms` ON `memory_review_history` (`timestamp_ms`)")
            }
        }

        val MIGRATION_5_6_ASSOCIATIVE_MEMORY = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_associations` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `from_memory_id` TEXT NOT NULL,
                        `to_memory_id` TEXT NOT NULL,
                        `relation_type` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `source_turn_id` TEXT,
                        `note` TEXT NOT NULL,
                        `created_at_ms` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL,
                        `provenance` TEXT NOT NULL,
                        `is_invalidated` INTEGER NOT NULL DEFAULT 0 CHECK(`is_invalidated` IN (0,1)),
                        `invalidated_at_ms` INTEGER,
                        `invalidation_reason` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_associations_from_memory_id` ON `memory_associations` (`from_memory_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_associations_to_memory_id` ON `memory_associations` (`to_memory_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_associations_relation_type` ON `memory_associations` (`relation_type`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_associations_created_at_ms` ON `memory_associations` (`created_at_ms`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `candidate_insights` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `contributing_memory_ids` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `created_at_ms` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL,
                        `provenance` TEXT NOT NULL,
                        `reviewed_at_ms` INTEGER,
                        `review_decision` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_candidate_insights_status` ON `candidate_insights` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_candidate_insights_created_at_ms` ON `candidate_insights` (`created_at_ms`)")
            }
        }

        fun create(context: Context): SevenDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SevenDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4_SECURITY, MIGRATION_4_5_REVIEW_HISTORY, MIGRATION_5_6_ASSOCIATIVE_MEMORY)
                .build()
    }
}
