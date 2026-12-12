package com.seven.companion.data

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class BackupMemoryRecord(
    val id: String,
    val title: String,
    val body: String,
    val tags: String,
    val pinned: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

data class BackupJournalRecord(
    val date: String,
    val title: String,
    val body: String,
    val updatedAt: Long
)

data class BackupDreamLogRecord(
    val id: String,
    val date: String,
    val title: String,
    val summary: String,
    val themes: String,
    val phiPeak: Float,
    val createdAt: Long,
    val updatedAt: Long
)

data class SevenBackupBundle(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtIso: String,
    val memories: List<BackupMemoryRecord>,
    val journals: List<BackupJournalRecord>,
    val dreamLogs: List<BackupDreamLogRecord> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class ImportReport(
    val memoriesBefore: Int,
    val memoriesAfter: Int,
    val journalsBefore: Int,
    val journalsAfter: Int,
    val dreamLogsBefore: Int = 0,
    val dreamLogsAfter: Int = 0
)

data class ObsidianExportTree(
    val jsonFileName: String,
    val jsonContent: String,
    val journalMarkdownFiles: Map<String, String>, // filename -> markdown
    val memoryIndexMarkdown: String,
    val memoryMarkdownFiles: Map<String, String>, // filename -> markdown
    val dreamLogMarkdownFiles: Map<String, String> = emptyMap() // filename -> markdown
)

object BackupSerializer {

    const val MAX_IMPORT_BYTES: Long = 10L * 1024L * 1024L // 10 MB hard cap
    const val OVERSIZE_ERROR_MESSAGE = "Backup file exceeds maximum allowed size (10 MB)."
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
        dreamLogs: List<DreamLogEntity> = emptyList()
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
                updatedAt = it.updatedAt
            )
        },
        journals = journals.map {
            BackupJournalRecord(
                date = it.date,
                title = it.title,
                body = it.body,
                updatedAt = it.updatedAt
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
                updatedAt = it.updatedAt
            )
        }
    )

    fun toJson(bundle: SevenBackupBundle): String = bundleAdapter.toJson(bundle)

    fun fromJson(json: String): SevenBackupBundle {
        val parsed = bundleAdapter.fromJson(json)
            ?: throw IllegalArgumentException("Backup JSON could not be parsed.")
        if (parsed.schemaVersion != SevenBackupBundle.CURRENT_SCHEMA_VERSION) {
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

    fun buildObsidianExport(
        memories: List<MemoryEntity>,
        journals: List<JournalEntity>,
        now: Instant = Instant.now(),
        dreamLogs: List<DreamLogEntity> = emptyList()
    ): ObsidianExportTree {
        val bundle = createBundle(memories, journals, now, dreamLogs)
        val jsonName = "seven-backup-${fileTimestampFormatter.format(now)}.json"
        val jsonContent = toJson(bundle)

        val journalFiles = linkedMapOf<String, String>()
        for (j in journals.sortedByDescending { it.date }) {
            val safeDate = sanitizeFilenamePart(j.date).ifEmpty { "undated" }
            val filename = "Seven $safeDate.md"
            journalFiles[filename] = renderJournalMarkdown(j)
        }

        val memoryFiles = linkedMapOf<String, String>()
        val memoryLinks = mutableListOf<Pair<MemoryEntity, String>>()
        for (m in memories.sortedWith(compareByDescending<MemoryEntity> { it.pinned }.thenByDescending { it.updatedAt })) {
            val filename = memoryMarkdownFilename(m)
            memoryFiles[filename] = renderMemoryMarkdown(m)
            memoryLinks += m to filename.removeSuffix(".md")
        }

        val dreamFiles = linkedMapOf<String, String>()
        for (d in dreamLogs.sortedWith(compareByDescending<DreamLogEntity> { it.date }.thenByDescending { it.updatedAt })) {
            val filename = dreamLogMarkdownFilename(d)
            dreamFiles[filename] = renderDreamLogMarkdown(d)
        }

        val indexMd = renderMemoriesIndexMarkdown(memoryLinks, now)

        return ObsidianExportTree(
            jsonFileName = jsonName,
            jsonContent = jsonContent,
            journalMarkdownFiles = journalFiles,
            memoryIndexMarkdown = indexMd,
            memoryMarkdownFiles = memoryFiles,
            dreamLogMarkdownFiles = dreamFiles
        )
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
