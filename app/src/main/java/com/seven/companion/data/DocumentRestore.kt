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
            val file = File.createTempFile("restored-", ".bin", directory)
            staged.add(file)
            val writtenSize = if (record.contentBase64 != null) {
                val bytes = try {
                    Base64.getDecoder().decode(record.contentBase64)
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("Invalid document data in backup.", e)
                }
                file.writeBytes(bytes)
                bytes.size.toLong()
            } else {
                val name = BackupSerializer.externalDocumentFilename(record.id, record.fileName)
                require(externalNames.add(name.lowercase())) { "Backup contains duplicate document filenames." }
                openExternal?.invoke(name)?.use { input ->
                    DocumentStorageManager.copyStreamBounded(
                        stream = input,
                        targetFile = file,
                        maxBytes = DocumentStorageManager.MAX_DOCUMENT_BYTES.toLong(),
                        oversizeMessage = DocumentStorageManager.OVERSIZE_MESSAGE
                    )
                } ?: error("A file is missing. Select the matching Obsidian/Documents folder.")
            }
            require(writtenSize == record.byteSize) { "Document size does not match the backup." }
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
                updatedAt = record.updatedAt,
                provenance = record.provenance?.let { Provenance.parseOrLegacy(it).name }
                    ?: Provenance.PRESENTED_UNVERIFIED.name,
                isQuarantined = record.isQuarantined,
                quarantinedAt = record.quarantinedAt,
                quarantineReason = record.quarantineReason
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
