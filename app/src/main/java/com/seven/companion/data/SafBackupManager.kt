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
import java.util.Base64

data class ExportReport(
    val jsonFileName: String,
    val memoryCount: Int,
    val journalCount: Int,
    val dreamLogCount: Int = 0,
    val documentCount: Int = 0
)

class SafBackupManager(
    private val context: Context,
    private val repository: SevenRepository,
    private val diagnosticLog: DiagnosticLog,
    private val documentStorageManager: DocumentStorageManager? = null
) {

    suspend fun exportToTree(treeUri: Uri): Result<ExportReport> = withContext(Dispatchers.IO) {
        try {
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("Selected folder is not accessible.")

            val memories = repository.getAllMemoriesSnapshot()
            val journals = repository.getAllJournalsSnapshot()
            val dreamLogs = repository.getAllDreamLogsSnapshot()
            val documents = repository.getAllDocumentsSnapshot()
            val docPayloads = documents.map { doc ->
                doc to documentStorageManager?.readBytes(doc.storageFileName)
            }
            val tree = BackupSerializer.buildObsidianExport(
                memories = memories,
                journals = journals,
                dreamLogs = dreamLogs,
                documents = docPayloads
            )

            // 1. Write lossless timestamped JSON bundle
            writeTextFileInPlace(rootDir, tree.jsonFileName, "application/json", tree.jsonContent)

            // 2. Write Obsidian Markdown hierarchy (updated in place with cached directory listings to avoid O(N^2) SAF IPC)
            val obsidianDir = getOrCreateDirectory(rootDir, "Obsidian")
            val journalsDir = getOrCreateDirectory(obsidianDir, "Journals")
            val memoriesDir = getOrCreateDirectory(obsidianDir, "Memories")
            val dreamsDir = getOrCreateDirectory(obsidianDir, "Dreams")

            val journalsCache = indexDirectoryFiles(journalsDir)
            for ((name, content) in tree.journalMarkdownFiles) {
                writeTextFileInPlace(journalsDir, name, "text/markdown", content, journalsCache)
            }
            val memoriesCache = indexDirectoryFiles(memoriesDir)
            writeTextFileInPlace(memoriesDir, "Memories Index.md", "text/markdown", tree.memoryIndexMarkdown, memoriesCache)
            for ((name, content) in tree.memoryMarkdownFiles) {
                writeTextFileInPlace(memoriesDir, name, "text/markdown", content, memoriesCache)
            }
            val dreamsCache = indexDirectoryFiles(dreamsDir)
            for ((name, content) in tree.dreamLogMarkdownFiles) {
                writeTextFileInPlace(dreamsDir, name, "text/markdown", content, dreamsCache)
            }
            if (documents.isNotEmpty()) {
                val docsDir = getOrCreateDirectory(obsidianDir, "Documents")
                val docsCache = indexDirectoryFiles(docsDir)
                tree.documentsIndexMarkdown?.let { idx ->
                    writeTextFileInPlace(docsDir, "Documents Index.md", "text/markdown", idx, docsCache)
                }
                for ((doc, bytes) in docPayloads) {
                    if (bytes != null) {
                        writeBinaryFileInPlace(
                            parent = docsDir,
                            fileName = BackupSerializer.externalDocumentFilename(doc),
                            mimeType = doc.mimeType,
                            bytes = bytes,
                            existingFiles = docsCache
                        )
                    }
                }
            }

            diagnosticLog.record(DiagnosticAction.BACKUP_EXPORT, true)
            Result.success(
                ExportReport(
                    jsonFileName = tree.jsonFileName,
                    memoryCount = memories.size,
                    journalCount = journals.size,
                    dreamLogCount = dreamLogs.size,
                    documentCount = documents.size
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

            // Normalize blank document IDs once before import so Room rows and local binary filenames match.
            val normalizedDocs = bundle.documents.map { doc ->
                if (doc.id.isBlank()) doc.copy(id = java.util.UUID.randomUUID().toString()) else doc
            }
            val normalizedBundle = if (normalizedDocs != bundle.documents) {
                bundle.copy(documents = normalizedDocs)
            } else {
                bundle
            }

            val report = repository.importBundleNonDestructive(normalizedBundle)
            // Restore decoded binary document payloads into app-private filesDir/documents/
            for (doc in normalizedBundle.documents) {
                val encoded = doc.contentBase64?.takeIf { it.isNotBlank() } ?: continue
                val decoded = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: continue
                if (decoded.size <= DocumentStorageManager.MAX_DOCUMENT_BYTES) {
                    val safeName = DocumentStorageManager.safeStorageFileName(doc.id)
                    documentStorageManager?.writeBytes(safeName, decoded)
                }
            }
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

    private fun indexDirectoryFiles(parent: DocumentFile): MutableMap<String, DocumentFile> {
        val map = HashMap<String, DocumentFile>()
        parent.listFiles().forEach { child ->
            val name = child.name
            if (name != null && child.isFile) {
                map[name] = child
            }
        }
        return map
    }

    private fun writeTextFileInPlace(
        parent: DocumentFile,
        fileName: String,
        mimeType: String,
        content: String,
        existingFiles: MutableMap<String, DocumentFile>? = null
    ) = writeBinaryFileInPlace(parent, fileName, mimeType, content.toByteArray(StandardCharsets.UTF_8), existingFiles)

    private fun writeBinaryFileInPlace(
        parent: DocumentFile,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        existingFiles: MutableMap<String, DocumentFile>? = null
    ) {
        val existing = existingFiles?.get(fileName) ?: parent.findFile(fileName)
        val target = if (existing != null && existing.isFile) {
            existing
        } else {
            val created = parent.createFile(mimeType.ifBlank { "application/octet-stream" }, fileName)
                ?: throw IllegalStateException("Could not create file: $fileName")
            existingFiles?.put(fileName, created)
            created
        }
        // "wt" truncates in place so updates never leave trailing bytes or duplicate files
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
            out.write(bytes)
            out.flush()
        } ?: throw IllegalStateException("Could not write file: $fileName")
    }
}
