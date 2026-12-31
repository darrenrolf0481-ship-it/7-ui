package com.seven.companion.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

data class ExportReport(
    val jsonFileName: String,
    val memoryCount: Int,
    val journalCount: Int,
    val dreamLogCount: Int = 0,
    val documentCount: Int = 0,
    val needsDocumentFolder: Boolean = false
)

class SafBackupManager(
    private val context: Context,
    private val repository: SevenRepository,
    private val diagnosticLog: DiagnosticLog,
    private val documentStorageManager: DocumentStorageManager
) {

    suspend fun exportToTree(treeUri: Uri): Result<ExportReport> = withContext(Dispatchers.IO) {
        try {
            val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IllegalStateException("Selected folder is not accessible.")

            val memories = repository.getAllMemoriesSnapshot()
            val journals = repository.getAllJournalsSnapshot()
            val dreamLogs = repository.getAllDreamLogsSnapshot()
            val documents = repository.getAllDocumentsSnapshot()
            val memoryAssociations = repository.getAllMemoryAssociationsSnapshot()
            val candidateInsights = repository.getAllCandidateInsightsSnapshot()
            val embed = BackupSerializer.canEmbedDocuments(documents)
            val docPayloads = documents.map { doc -> doc to if (embed) readDocument(doc) else null }
            val tree = BackupSerializer.buildObsidianExport(
                memories = memories,
                journals = journals,
                dreamLogs = dreamLogs,
                documents = docPayloads,
                memoryAssociations = memoryAssociations,
                candidateInsights = candidateInsights
            )

            // Write the separate files before publishing the JSON that depends on them.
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
                    } else {
                        val storedFile = requireStoredDocumentFile(doc)
                        copyFileInPlace(
                            parent = docsDir,
                            fileName = BackupSerializer.externalDocumentFilename(doc),
                            mimeType = doc.mimeType,
                            sourceFile = storedFile,
                            existingFiles = docsCache
                        )
                    }
                }
            }
            writeTextFileInPlace(rootDir, tree.jsonFileName, "application/json", tree.jsonContent)

            diagnosticLog.record(DiagnosticAction.BACKUP_EXPORT, true)
            Result.success(
                ExportReport(
                    jsonFileName = tree.jsonFileName,
                    memoryCount = memories.size,
                    journalCount = journals.size,
                    dreamLogCount = dreamLogs.size,
                    documentCount = documents.size,
                    needsDocumentFolder = tree.needsDocumentFolder
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.BACKUP_EXPORT, false)
            Result.failure(e)
        }
    }

    private fun requireStoredDocumentFile(doc: DocumentEntity): java.io.File {
        val file = documentStorageManager.openStoredFile(doc.storageFileName)
        check(file != null && file.length() == doc.byteSize && file.length() > 0L) {
            "A local document is missing or incomplete. The backup could not be completed."
        }
        return file
    }

    private suspend fun readDocument(doc: DocumentEntity): ByteArray {
        val bytes = documentStorageManager.readBytes(doc.storageFileName)
        check(bytes != null && bytes.size.toLong() == doc.byteSize && bytes.isNotEmpty()) {
            "A local document is missing or incomplete. The backup could not be completed."
        }
        return bytes
    }

    suspend fun importFromDocument(
        documentUri: Uri,
        documentsTreeUri: Uri? = null,
        skipExternal: Boolean = false
    ): Result<ImportReport> = withContext(Dispatchers.IO) {
        try {
            val declaredLength = queryDeclaredSize(documentUri)
            val bundle = context.contentResolver.openInputStream(documentUri)?.use { input ->
                BackupSerializer.parseBoundedStream(
                    inputStream = input,
                    maxBytes = BackupSerializer.MAX_IMPORT_BYTES,
                    declaredLength = declaredLength
                )
            } ?: throw IllegalStateException("Unable to open selected backup file.")

            val records = bundle.documents.filterNot { skipExternal && it.contentBase64 == null }
            val oldDocuments = if (records.isEmpty()) emptyList() else repository.getAllDocumentsSnapshot()
            val report = restoreDocuments(
                records = records,
                directory = documentStorageManager.documentsDir,
                openExternal = documentsTreeUri?.let { uri ->
                    val folder = DocumentFile.fromTreeUri(context, uri) ?: error("Cannot open the documents folder.")
                    val files = indexDirectoryFiles(folder)
                    return@let { name: String -> files[name]?.let { context.contentResolver.openInputStream(it.uri) } }
                }
            ) { restored ->
                repository.importBundleNonDestructive(bundle, restored)
            }
            // Only retire previous versions after a successful commit. Older imports may share a file.
            val replacedIds = records.mapNotNullTo(mutableSetOf()) { it.id.takeIf(String::isNotBlank) }
            val retained = oldDocuments.filterNot { it.id in replacedIds }.mapTo(mutableSetOf()) { it.storageFileName }
            oldDocuments.filter { it.id in replacedIds && it.storageFileName !in retained }.forEach {
                documentStorageManager.deleteFile(it.storageFileName)
            }
            diagnosticLog.record(DiagnosticAction.BACKUP_IMPORT, true)
            Result.success(report)
        } catch (e: DocumentFolderRequired) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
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
        val existing = if (existingFiles == null) parent.findFile(fileName) else existingFiles[fileName]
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

    private fun copyFileInPlace(
        parent: DocumentFile,
        fileName: String,
        mimeType: String,
        sourceFile: java.io.File,
        existingFiles: MutableMap<String, DocumentFile>? = null
    ) {
        val existing = if (existingFiles == null) parent.findFile(fileName) else existingFiles[fileName]
        val target = if (existing != null && existing.isFile) {
            existing
        } else {
            val created = parent.createFile(mimeType.ifBlank { "application/octet-stream" }, fileName)
                ?: throw IllegalStateException("Could not create file: $fileName")
            existingFiles?.put(fileName, created)
            created
        }
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
            sourceFile.inputStream().use { input ->
                input.copyTo(out, bufferSize = 16 * 1024)
            }
            out.flush()
        } ?: throw IllegalStateException("Could not write file: $fileName")
    }
}
