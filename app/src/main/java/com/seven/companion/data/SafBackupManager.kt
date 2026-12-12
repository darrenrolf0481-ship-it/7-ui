package com.seven.companion.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

data class ExportReport(
    val jsonFileName: String,
    val memoryCount: Int,
    val journalCount: Int,
    val dreamLogCount: Int = 0
)

class SafBackupManager(
    private val context: Context,
    private val repository: SevenRepository,
    private val diagnosticLog: DiagnosticLog
) {

    suspend fun exportToTree(treeUri: Uri): Result<ExportReport> = withContext(Dispatchers.IO) {
        try {
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("Selected folder is not accessible.")

            val memories = repository.getAllMemoriesSnapshot()
            val journals = repository.getAllJournalsSnapshot()
            val dreamLogs = repository.getAllDreamLogsSnapshot()
            val tree = BackupSerializer.buildObsidianExport(
                memories = memories,
                journals = journals,
                dreamLogs = dreamLogs
            )

            // 1. Write lossless timestamped JSON bundle
            writeTextFileInPlace(rootDir, tree.jsonFileName, "application/json", tree.jsonContent)

            // 2. Write Obsidian Markdown hierarchy (updated in place so Obsidian never accumulates duplicates)
            val obsidianDir = getOrCreateDirectory(rootDir, "Obsidian")
            val journalsDir = getOrCreateDirectory(obsidianDir, "Journals")
            val memoriesDir = getOrCreateDirectory(obsidianDir, "Memories")
            val dreamsDir = getOrCreateDirectory(obsidianDir, "Dreams")

            for ((name, content) in tree.journalMarkdownFiles) {
                writeTextFileInPlace(journalsDir, name, "text/markdown", content)
            }
            writeTextFileInPlace(memoriesDir, "Memories Index.md", "text/markdown", tree.memoryIndexMarkdown)
            for ((name, content) in tree.memoryMarkdownFiles) {
                writeTextFileInPlace(memoriesDir, name, "text/markdown", content)
            }
            for ((name, content) in tree.dreamLogMarkdownFiles) {
                writeTextFileInPlace(dreamsDir, name, "text/markdown", content)
            }

            diagnosticLog.record(DiagnosticAction.BACKUP_EXPORT, true)
            Result.success(
                ExportReport(
                    jsonFileName = tree.jsonFileName,
                    memoryCount = memories.size,
                    journalCount = journals.size,
                    dreamLogCount = dreamLogs.size
                )
            )
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.BACKUP_EXPORT, false)
            Result.failure(e)
        }
    }

    suspend fun importFromDocument(documentUri: Uri): Result<ImportReport> = withContext(Dispatchers.IO) {
        try {
            val declaredLength = queryDeclaredSize(documentUri)
            val bundle = context.contentResolver.openInputStream(documentUri)?.use { input ->
                BackupSerializer.parseBoundedStream(
                    inputStream = input,
                    maxBytes = BackupSerializer.MAX_IMPORT_BYTES,
                    declaredLength = declaredLength
                )
            } ?: throw IllegalStateException("Unable to open selected backup file.")

            val report = repository.importBundleNonDestructive(bundle)
            diagnosticLog.record(DiagnosticAction.BACKUP_IMPORT, true)
            Result.success(report)
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.BACKUP_IMPORT, false)
            Result.failure(e)
        }
    }

    private fun queryDeclaredSize(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                    cursor.getLong(idx)
                } else {
                    -1L
                }
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    private fun getOrCreateDirectory(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) return existing
        return parent.createDirectory(name)
            ?: throw IllegalStateException("Could not create folder: $name")
    }

    private fun writeTextFileInPlace(
        parent: DocumentFile,
        fileName: String,
        mimeType: String,
        content: String
    ) {
        val existing = parent.findFile(fileName)
        val target = if (existing != null && existing.isFile) {
            existing
        } else {
            parent.createFile(mimeType, fileName)
                ?: throw IllegalStateException("Could not create file: $fileName")
        }
        // "wt" truncates in place so updates never leave trailing bytes or duplicate files
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
            out.write(content.toByteArray(StandardCharsets.UTF_8))
            out.flush()
        } ?: throw IllegalStateException("Could not write file: $fileName")
    }
}
