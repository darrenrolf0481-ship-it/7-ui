package com.seven.companion.data

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Base64
import java.util.UUID

internal class DocumentFolderRequired : Exception("Select the backup's Obsidian/Documents folder.")

/**
 * Stage one file at a time under a fresh private name. Existing files remain usable until
 * the Room transaction commits, even if an imported ID matches an existing document.
 */
internal suspend fun <T> restoreDocuments(
    records: List<BackupDocumentRecord>,
    directory: File,
    openExternal: ((String) -> InputStream?)?,
    commit: suspend (List<DocumentEntity>) -> T
): T {
    if (openExternal == null && records.any { it.contentBase64 == null }) throw DocumentFolderRequired()
    val ids = mutableSetOf<String>()
    val externalNames = mutableSetOf<String>()
    val staged = mutableListOf<File>()
    var committed = false
    try {
        val documents = records.map { record ->
            currentCoroutineContext().ensureActive()
            val id = record.id.ifBlank { UUID.randomUUID().toString() }
            require(ids.add(id)) { "Backup contains duplicate document IDs." }
            require(record.byteSize in 1L..DocumentStorageManager.MAX_DOCUMENT_BYTES.toLong()) {
                "Invalid document size in backup."
            }
            val bytes = if (record.contentBase64 != null) {
                try {
                    Base64.getDecoder().decode(record.contentBase64)
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("Invalid document data in backup.", e)
                }
            } else {
                val name = BackupSerializer.externalDocumentFilename(record.id, record.fileName)
                require(externalNames.add(name.lowercase())) { "Backup contains duplicate document filenames." }
                openExternal?.invoke(name)?.use { DocumentStorageManager.readBytesBounded(it) }
                    ?: error("A file is missing. Select the matching Obsidian/Documents folder.")
            }
            require(bytes.size.toLong() == record.byteSize) { "Document size does not match the backup." }

            val file = File.createTempFile("restored-", ".bin", directory)
            staged.add(file)
            file.writeBytes(bytes)
            val mime = record.mimeType.ifBlank { DocumentStorageManager.inferMimeFromFileName(record.fileName) }
            DocumentEntity(
                id = id,
                fileName = DocumentStorageManager.sanitizeDisplayName(record.fileName),
                mimeType = mime,
                category = record.category.ifBlank { DocumentStorageManager.classifyCategory(mime, record.fileName) },
                byteSize = record.byteSize,
                notes = record.notes,
                tags = record.tags,
                extractedText = record.extractedText,
                storageFileName = file.name,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt
            )
        }
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            commit(documents).also { committed = true }
        }
    } finally {
        if (!committed) staged.forEach { it.delete() }
    }
}
