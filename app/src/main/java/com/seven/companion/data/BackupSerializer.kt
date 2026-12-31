package com.seven.companion.data

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okio.utf8Size
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64

data class BackupMemoryRecord(
    val id: String,
    val title: String,
    val body: String,
    val tags: String,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    // Schema v2: provenance/quarantine state. Absent (null/false) in v1 bundles.
    val provenance: String? = null,
    val isQuarantined: Boolean = false,
    val quarantinedAt: Long? = null,
    val quarantineReason: String? = null
)

data class BackupJournalRecord(
    val date: String,
    val title: String,
    val body: String,
    val updatedAt: Long,
    val provenance: String? = null,
    val isQuarantined: Boolean = false,
    val quarantinedAt: Long? = null,
    val quarantineReason: String? = null
)

data class BackupDreamLogRecord(
    val id: String,
    val date: String,
    val title: String,
    val summary: String,
    val themes: String,
    val phiPeak: Float,
    val createdAt: Long,
    val updatedAt: Long,
    val provenance: String? = null,
    val isQuarantined: Boolean = false,
    val quarantinedAt: Long? = null,
    val quarantineReason: String? = null
)

data class BackupMemoryAssociationRecord(
    val id: Long = 0L,
    val fromMemoryId: String,
    val toMemoryId: String,
    val relationType: String,
    val confidence: Float = 0.5f,
    val sourceTurnId: String? = null,
    val note: String = "",
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val provenance: String? = null,
    val isInvalidated: Boolean = false,
    val invalidatedAtMs: Long? = null,
    val invalidationReason: String? = null
)

data class BackupCandidateInsightRecord(
    val id: Long = 0L,
    val title: String,
    val summary: String,
    val contributingMemoryIds: String,
    val status: String = "CANDIDATE",
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val provenance: String? = null,
    val reviewedAtMs: Long? = null,
    val reviewDecision: String? = null
)

data class BackupDocumentRecord(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val category: String,
    val byteSize: Long,
    val notes: String = "",
    val tags: String = "",
    val extractedText: String = "",
    val storageFileName: String = "",
    val contentBase64: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val provenance: String? = null,
    val isQuarantined: Boolean = false,
    val quarantinedAt: Long? = null,
    val quarantineReason: String? = null
)

data class SevenBackupBundle(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtIso: String,
    val memories: List<BackupMemoryRecord>,
    val journals: List<BackupJournalRecord>,
    val dreamLogs: List<BackupDreamLogRecord> = emptyList(),
    val documents: List<BackupDocumentRecord> = emptyList(),
    // Schema v3: associative memory edges and candidate insights.
    val memoryAssociations: List<BackupMemoryAssociationRecord> = emptyList(),
    val candidateInsights: List<BackupCandidateInsightRecord> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 3
        const val MIN_SUPPORTED_SCHEMA_VERSION = 1
    }
}

data class ImportReport(
    val memoriesBefore: Int,
    val memoriesAfter: Int,
    val journalsBefore: Int,
    val journalsAfter: Int,
    val dreamLogsBefore: Int = 0,
    val dreamLogsAfter: Int = 0,
    val documentsBefore: Int = 0,
    val documentsAfter: Int = 0
)

data class ObsidianExportTree(
    val jsonFileName: String,
    val jsonContent: String,
    val journalMarkdownFiles: Map<String, String>, // filename -> markdown
    val memoryIndexMarkdown: String,
    val memoryMarkdownFiles: Map<String, String>, // filename -> markdown
    val dreamLogMarkdownFiles: Map<String, String> = emptyMap(), // filename -> markdown
    val documentsIndexMarkdown: String? = null,
    val needsDocumentFolder: Boolean = false
)

object BackupSerializer {

    const val MAX_IMPORT_BYTES: Long = 10L * 1024L * 1024L // 10 MB hard cap
    const val OVERSIZE_ERROR_MESSAGE = "Backup file exceeds maximum allowed size (10 MB)."
    private const val MAX_INLINE_JSON_BYTES = MAX_IMPORT_BYTES - 512L * 1024L
    private const val CHUNK_SIZE = 8 * 1024

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val bundleAdapter = moshi.adapter(SevenBackupBundle::class.java).indent("  ")

    private val fileTimestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)

    fun createBundle(
        memories: List<MemoryEntity>,
        journals: List<JournalEntity>,
        now: Instant = Instant.now(),
        dreamLogs: List<DreamLogEntity> = emptyList(),
        documents: List<Pair<DocumentEntity, ByteArray?>> = emptyList(),
        memoryAssociations: List<MemoryAssociationEntity> = emptyList(),
        candidateInsights: List<CandidateInsightEntity> = emptyList()
    ): SevenBackupBundle = SevenBackupBundle(
        schemaVersion = SevenBackupBundle.CURRENT_SCHEMA_VERSION,
        exportedAtIso = now.toString(),
        memories = memories.map {
            BackupMemoryRecord(
                id = it.id,
                title = it.title,
                body = it.body,
                tags = it.tags,
                pinned = it.pinned,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt,
                provenance = it.provenance,
                isQuarantined = it.isQuarantined,
                quarantinedAt = it.quarantinedAt,
                quarantineReason = it.quarantineReason
            )
        },
        journals = journals.map {
            BackupJournalRecord(
                date = it.date,
                title = it.title,
                body = it.body,
                updatedAt = it.updatedAt,
                provenance = it.provenance,
                isQuarantined = it.isQuarantined,
                quarantinedAt = it.quarantinedAt,
                quarantineReason = it.quarantineReason
            )
        },
        dreamLogs = dreamLogs.map {
            BackupDreamLogRecord(
                id = it.id,
                date = it.date,
                title = it.title,
                summary = it.summary,
                themes = it.themes,
                phiPeak = it.phiPeak.coerceIn(0f, 1f),
                createdAt = it.createdAt,
                updatedAt = it.updatedAt,
                provenance = it.provenance,
                isQuarantined = it.isQuarantined,
                quarantinedAt = it.quarantinedAt,
                quarantineReason = it.quarantineReason
            )
        },
        documents = documents.map { (doc, bytes) ->
            BackupDocumentRecord(
                id = doc.id,
                fileName = doc.fileName,
                mimeType = doc.mimeType,
                category = doc.category,
                byteSize = doc.byteSize,
                notes = doc.notes,
                tags = doc.tags,
                extractedText = doc.extractedText,
                storageFileName = doc.storageFileName,
                contentBase64 = bytes?.let { Base64.getEncoder().encodeToString(it) },
                createdAt = doc.createdAt,
                updatedAt = doc.updatedAt,
                provenance = doc.provenance,
                isQuarantined = doc.isQuarantined,
                quarantinedAt = doc.quarantinedAt,
                quarantineReason = doc.quarantineReason
            )
        },
        memoryAssociations = memoryAssociations.map {
            BackupMemoryAssociationRecord(
                id = it.id,
                fromMemoryId = it.fromMemoryId,
                toMemoryId = it.toMemoryId,
                relationType = it.relationType,
                confidence = it.confidence,
                sourceTurnId = it.sourceTurnId,
                note = it.note,
                createdAtMs = it.createdAtMs,
                updatedAtMs = it.updatedAtMs,
                provenance = it.provenance,
                isInvalidated = it.isInvalidated,
                invalidatedAtMs = it.invalidatedAtMs,
                invalidationReason = it.invalidationReason
            )
        },
        candidateInsights = candidateInsights.map {
            BackupCandidateInsightRecord(
                id = it.id,
                title = it.title,
                summary = it.summary,
                contributingMemoryIds = it.contributingMemoryIds,
                status = it.status,
                createdAtMs = it.createdAtMs,
                updatedAtMs = it.updatedAtMs,
                provenance = it.provenance,
                reviewedAtMs = it.reviewedAtMs,
                reviewDecision = it.reviewDecision
            )
        }
    )

    fun toJson(bundle: SevenBackupBundle): String = bundleAdapter.toJson(bundle)

    fun fromJson(json: String): SevenBackupBundle {
        val parsed = bundleAdapter.fromJson(json)
            ?: throw IllegalArgumentException("Backup JSON could not be parsed.")
        if (parsed.schemaVersion !in SevenBackupBundle.MIN_SUPPORTED_SCHEMA_VERSION..SevenBackupBundle.CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported backup schemaVersion: ${parsed.schemaVersion}")
        }
        return parsed
    }

    /**
     * Reads [inputStream] in 8 KB chunks with a hard byte ceiling ([maxBytes], default 10 MB).
     * Fails fast on both [declaredLength] pre-check and actual streamed byte count.
     */
    fun readStreamBounded(
        inputStream: InputStream,
        maxBytes: Long = MAX_IMPORT_BYTES,
        declaredLength: Long = -1L
    ): ByteArray {
        if (declaredLength > maxBytes) {
            throw IllegalArgumentException(OVERSIZE_ERROR_MESSAGE)
        }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(CHUNK_SIZE)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException(OVERSIZE_ERROR_MESSAGE)
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    fun parseBoundedStream(
        inputStream: InputStream,
        maxBytes: Long = MAX_IMPORT_BYTES,
        declaredLength: Long = -1L
    ): SevenBackupBundle {
        val bytes = readStreamBounded(inputStream, maxBytes, declaredLength)
        return fromJson(String(bytes, StandardCharsets.UTF_8))
    }

    /** Skip loading an entire vault into memory if Base64 alone exceeds the inline budget. */
    internal fun canEmbedDocuments(documents: List<DocumentEntity>): Boolean =
        documents.all { it.byteSize in 1L..DocumentStorageManager.MAX_INLINE_BACKUP_DOCUMENT_BYTES.toLong() } &&
            documents.sumOf { ((it.byteSize + 2) / 3) * 4 } <= MAX_INLINE_JSON_BYTES

    fun buildObsidianExport(
        memories: List<MemoryEntity>,
        journals: List<JournalEntity>,
        now: Instant = Instant.now(),
        dreamLogs: List<DreamLogEntity> = emptyList(),
        documents: List<Pair<DocumentEntity, ByteArray?>> = emptyList(),
        memoryAssociations: List<MemoryAssociationEntity> = emptyList(),
        candidateInsights: List<CandidateInsightEntity> = emptyList()
    ): ObsidianExportTree {
        val docs = documents.map { it.first }
        val names = docs.map { externalDocumentFilename(it).lowercase() }
        require(names.distinct().size == names.size) {
            "Two documents have the same export filename. No backup was written."
        }
        val canInline = docs.isNotEmpty() && canEmbedDocuments(docs) &&
            documents.all { (doc, bytes) -> bytes?.size?.toLong() == doc.byteSize }
        val inlineJson = if (canInline) {
            toJson(createBundle(memories, journals, now, dreamLogs, documents, memoryAssociations, candidateInsights))
                .takeIf { it.utf8Size() <= MAX_INLINE_JSON_BYTES }
        } else null
        val jsonContent = inlineJson ?: toJson(createBundle(memories, journals, now, dreamLogs, docs.map { it to null }, memoryAssociations, candidateInsights))
        require(jsonContent.utf8Size() <= MAX_IMPORT_BYTES) {
            "Backup text and metadata exceed the 10 MB import limit. No backup was written."
        }
        val jsonName = "seven-backup-${fileTimestampFormatter.format(now)}.json"

        val journalFiles = linkedMapOf<String, String>()
        val journalNames = mutableSetOf<String>()
        for (j in journals.sortedByDescending { it.date }) {
            val safeDate = sanitizeFilenamePart(j.date).ifEmpty { "undated" }
            val filename = uniqueMarkdownFilename("Seven $safeDate.md", journalNames)
            journalFiles[filename] = renderJournalMarkdown(j)
        }

        val memoryFiles = linkedMapOf<String, String>()
        val memoryNames = mutableSetOf("Memories Index.md".lowercase())
        val memoryLinks = mutableListOf<Pair<MemoryEntity, String>>()
        for (m in memories.sortedWith(compareByDescending<MemoryEntity> { it.pinned }.thenByDescending { it.updatedAt })) {
            val filename = uniqueMarkdownFilename(memoryMarkdownFilename(m), memoryNames)
            memoryFiles[filename] = renderMemoryMarkdown(m)
            memoryLinks += m to filename.removeSuffix(".md")
        }

        val dreamFiles = linkedMapOf<String, String>()
        val dreamNames = mutableSetOf<String>()
        for (d in dreamLogs.sortedWith(compareByDescending<DreamLogEntity> { it.date }.thenByDescending { it.updatedAt })) {
            val filename = uniqueMarkdownFilename(dreamLogMarkdownFilename(d), dreamNames)
            dreamFiles[filename] = renderDreamLogMarkdown(d)
        }

        val indexMd = renderMemoriesIndexMarkdown(memoryLinks, now)
        val docsIndexMd = if (documents.isNotEmpty()) {
            renderDocumentsIndexMarkdown(documents.map { it.first }, now)
        } else {
            null
        }

        return ObsidianExportTree(
            jsonFileName = jsonName,
            jsonContent = jsonContent,
            journalMarkdownFiles = journalFiles,
            memoryIndexMarkdown = indexMd,
            memoryMarkdownFiles = memoryFiles,
            dreamLogMarkdownFiles = dreamFiles,
            documentsIndexMarkdown = docsIndexMd,
            needsDocumentFolder = docs.isNotEmpty() && inlineJson == null
        )
    }

    fun externalDocumentFilename(doc: DocumentEntity): String = externalDocumentFilename(doc.id, doc.fileName)

    internal fun externalDocumentFilename(id: String, fileName: String): String {
        val shortId = sanitizeFilenamePart(id).ifEmpty { "000000" }.take(8)
        val trimmed = fileName.trim()
        val dot = trimmed.lastIndexOf('.')
        val (stem, ext) = if (dot in 1 until trimmed.lastIndex) {
            sanitizeFilenamePart(trimmed.substring(0, dot)).take(48) to
                sanitizeFilenamePart(trimmed.substring(dot + 1)).take(12)
        } else {
            sanitizeFilenamePart(trimmed).take(48) to ""
        }
        val cleanStem = stem.ifEmpty { "document" }
        return if (ext.isNotEmpty()) "$cleanStem-$shortId.$ext" else "$cleanStem-$shortId"
    }

    private fun renderDocumentsIndexMarkdown(
        documents: List<DocumentEntity>,
        now: Instant
    ): String = buildString {
        appendLine("---")
        appendLine("type: seven-documents-index")
        appendLine("updated_at: ${yamlQuote(now.toString())}")
        appendLine("total_documents: ${documents.size}")
        appendLine("---")
        appendLine()
        appendLine("# Seven Uploaded Documents Index")
        appendLine()
        documents.sortedByDescending { it.updatedAt }.forEach { doc ->
            val mirror = externalDocumentFilename(doc)
            val sizeLabel = DocumentStorageManager.formatByteSize(doc.byteSize)
            val notePart = if (doc.notes.isNotBlank()) " — ${doc.notes}" else ""
            appendLine("- [[$mirror|${doc.fileName}]] (`${doc.category}`, $sizeLabel)$notePart")
        }
    }

    fun dreamLogMarkdownFilename(entry: DreamLogEntity): String {
        val safeDate = sanitizeFilenamePart(entry.date).ifEmpty { "undated" }
        val shortId = sanitizeFilenamePart(entry.id).ifEmpty { "000000" }.take(8)
        return "Dream $safeDate-$shortId.md"
    }

    fun memoryMarkdownFilename(memory: MemoryEntity): String {
        val safeTitle = sanitizeFilenamePart(memory.title).ifEmpty { "memory" }.take(48)
        val shortId = sanitizeFilenamePart(memory.id).ifEmpty { "000000" }.take(8)
        return "$safeTitle-$shortId.md"
    }

    /**
     * Returns [base] or a `-2`, `-3`, … suffixed variant so sanitized titles/dates that
     * collide never silently overwrite each other in the Obsidian vault export.
     */
    private fun uniqueMarkdownFilename(base: String, used: MutableSet<String>): String {
        var candidate = base
        var suffix = 2
        while (!used.add(candidate.lowercase())) {
            val dot = candidate.lastIndexOf('.')
            candidate = if (dot > 0) {
                "${candidate.substring(0, dot)}-$suffix${candidate.substring(dot)}"
            } else {
                "$candidate-$suffix"
            }
            suffix++
        }
        return candidate
    }

    fun sanitizeFilenamePart(raw: String): String {
        return raw.trim()
            .replace(Regex("[^A-Za-z0-9._\\- ]"), "")
            .replace(Regex("\\s+"), "-")
            .trim('-', '.')
    }

    private fun yamlQuote(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
            .replace("\r", "")
        return "\"$escaped\""
    }

    private fun renderJournalMarkdown(journal: JournalEntity): String {
        val updatedIso = Instant.ofEpochMilli(journal.updatedAt).toString()
        val heading = journal.title.ifBlank { "Journal ${journal.date}" }
        return buildString {
            appendLine("---")
            appendLine("type: seven-journal")
            appendLine("date: ${yamlQuote(journal.date)}")
            appendLine("title: ${yamlQuote(heading)}")
            appendLine("updated_at: ${yamlQuote(updatedIso)}")
            appendLine("---")
            appendLine()
            appendLine("# $heading")
            appendLine()
            appendLine(journal.body)
        }
    }

    private fun renderMemoryMarkdown(memory: MemoryEntity): String {
        val createdIso = Instant.ofEpochMilli(memory.createdAt).toString()
        val updatedIso = Instant.ofEpochMilli(memory.updatedAt).toString()
        val tagsList = memory.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return buildString {
            appendLine("---")
            appendLine("type: seven-memory")
            appendLine("id: ${yamlQuote(memory.id)}")
            appendLine("title: ${yamlQuote(memory.title)}")
            appendLine("pinned: ${memory.pinned}")
            if (tagsList.isEmpty()) {
                appendLine("tags: []")
            } else {
                appendLine("tags:")
                tagsList.forEach { appendLine("  - ${yamlQuote(it)}") }
            }
            appendLine("created_at: ${yamlQuote(createdIso)}")
            appendLine("updated_at: ${yamlQuote(updatedIso)}")
            appendLine("---")
            appendLine()
            appendLine("# ${memory.title.ifBlank { "Untitled Memory" }}")
            appendLine()
            appendLine(memory.body)
        }
    }

    private fun renderMemoriesIndexMarkdown(
        entries: List<Pair<MemoryEntity, String>>,
        now: Instant
    ): String {
        val pinned = entries.filter { it.first.pinned }
        val standard = entries.filterNot { it.first.pinned }
        return buildString {
            appendLine("---")
            appendLine("type: seven-memory-index")
            appendLine("updated_at: ${yamlQuote(now.toString())}")
            appendLine("total_memories: ${entries.size}")
            appendLine("---")
            appendLine()
            appendLine("# Seven Memories Index")
            appendLine()
            appendLine("## Pinned")
            if (pinned.isEmpty()) {
                appendLine("- _None_")
            } else {
                pinned.forEach { (m, linkTarget) ->
                    val tagSuffix = if (m.tags.isNotBlank()) " — `${m.tags}`" else ""
                    appendLine("- [[$linkTarget|${m.title.ifBlank { linkTarget }}]]$tagSuffix")
                }
            }
            appendLine()
            appendLine("## All Memories")
            if (standard.isEmpty()) {
                appendLine("- _None_")
            } else {
                standard.forEach { (m, linkTarget) ->
                    val tagSuffix = if (m.tags.isNotBlank()) " — `${m.tags}`" else ""
                    appendLine("- [[$linkTarget|${m.title.ifBlank { linkTarget }}]]$tagSuffix")
                }
            }
        }
    }

    private fun renderDreamLogMarkdown(entry: DreamLogEntity): String {
        val createdIso = Instant.ofEpochMilli(entry.createdAt).toString()
        val updatedIso = Instant.ofEpochMilli(entry.updatedAt).toString()
        val themeList = entry.themes.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val heading = entry.title.ifBlank { "Morning Report ${entry.date}" }
        val phiFormatted = String.format(java.util.Locale.US, "%.2f", entry.phiPeak.coerceIn(0f, 1f))
        return buildString {
            appendLine("---")
            appendLine("type: seven-dream-log")
            appendLine("id: ${yamlQuote(entry.id)}")
            appendLine("date: ${yamlQuote(entry.date)}")
            appendLine("title: ${yamlQuote(heading)}")
            appendLine("phi_peak: $phiFormatted")
            if (themeList.isEmpty()) {
                appendLine("themes: []")
            } else {
                appendLine("themes:")
                themeList.forEach { appendLine("  - ${yamlQuote(it)}") }
            }
            appendLine("created_at: ${yamlQuote(createdIso)}")
            appendLine("updated_at: ${yamlQuote(updatedIso)}")
            appendLine("---")
            appendLine()
            appendLine("# $heading")
            appendLine()
            appendLine(entry.summary)
        }
    }
}
