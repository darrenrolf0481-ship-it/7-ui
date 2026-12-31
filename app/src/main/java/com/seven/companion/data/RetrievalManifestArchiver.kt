package com.seven.companion.data

import java.io.File

/**
 * Archives retrieval-manifest rows that fall outside the retained recent window.
 * Mirrors the diagnostic-log archive pattern: gzipped JSONL under `filesDir/audit/`,
 * counters in `audit_meta`, delete only after the archive is durably on disk.
 * Manifest rows already store hashes/IDs/counts only — never raw content.
 */
object RetrievalManifestArchiver {

    private const val ARCHIVE_BATCH_LIMIT = 5_000

    suspend fun archiveOverflowIfNeeded(
        repository: SevenRepository,
        auditDir: File?,
        writer: AuditArchiveWriter = AtomicGzipArchiveWriter,
        keepCount: Int = SecurityContextPolicy.MAX_RETRIEVAL_MANIFEST_ROWS
    ) {
        if (auditDir == null) return
        val count = repository.getRetrievalManifestCount()
        if (count <= keepCount) return
        val older = repository.getRetrievalManifestsOlderThanLatest(keepCount)
            .take(ARCHIVE_BATCH_LIMIT)
        if (older.isEmpty()) return

        val fileName = "retrieval-manifest-${System.currentTimeMillis()}.jsonl.gz"
        val lines = older.map { it.toJsonLine() }
        val ok = writer.writeCompressedJsonl(auditDir, fileName, lines)
        if (ok) {
            repository.deleteRetrievalManifests(older.map { it.id })
            repository.recordManifestArchiveOutcome(archived = older.size, failures = 0)
        } else {
            repository.recordManifestArchiveOutcome(archived = 0, failures = older.size)
        }
    }

    private fun RetrievalManifestEntity.toJsonLine(): String = buildString {
        append("{")
        append("\"id\":$id,")
        append("\"turn_id\":${SecurityContextPolicy.jsonEscape(turnId)},")
        append("\"timestamp_ms\":$timestampMs,")
        append("\"surfaces_queried\":${SecurityContextPolicy.jsonEscape(surfacesQueried)},")
        append("\"toggle_state_json\":${SecurityContextPolicy.jsonEscape(toggleStateJson)},")
        append("\"included_items_json\":${SecurityContextPolicy.jsonEscape(includedItemsJson)},")
        append("\"excluded_items_json\":${SecurityContextPolicy.jsonEscape(excludedItemsJson)},")
        append("\"overflow_items_json\":${SecurityContextPolicy.jsonEscape(overflowItemsJson)},")
        append("\"total_prompt_chars\":$totalPromptChars,")
        append("\"prompt_char_budget\":$promptCharBudget,")
        append("\"budget_exceeded\":$budgetExceeded")
        append("}")
    }
}
