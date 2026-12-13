package com.seven.companion.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import com.seven.companion.sensors.InMemoryCameraSnapshot
import com.seven.companion.sensors.PhoneSensorsPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

/**
 * Stores user-picked SAF documents inside app-private `filesDir/documents/` with:
 * - Hard 5 MB per-document streaming ceiling
 * - Path-traversal-proof storage filenames
 * - Safe text/metadata extraction for Text, PDF, Image, Audio, and Video files
 * - Downscaled (<= 1024 px) in-memory JPEG preparation for Chat image attachments
 */
class DocumentStorageManager(private val context: Context) {

    private val documentsDir: File
        get() = File(context.filesDir, DOCUMENTS_SUBDIR)

    suspend fun importFromSafUri(uri: Uri): Result<DocumentEntity> = withContext(Dispatchers.IO) {
        try {
            val (rawName, declaredSize) = queryOpenableMetadata(uri)
            if (declaredSize > MAX_DOCUMENT_BYTES) {
                return@withContext Result.failure(IllegalArgumentException(OVERSIZE_ERROR_MESSAGE))
            }

            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                readBoundedBytes(input, declaredSize)
            } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected document."))

            if (bytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Selected document is empty."))
            }

            val displayName = sanitizeDisplayName(rawName ?: uri.lastPathSegment.orEmpty())
            val resolvedMime = context.contentResolver.getType(uri)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && !it.equals("application/octet-stream", ignoreCase = true) }
                ?: inferMimeFromFileName(displayName)
            val category = classifyCategory(resolvedMime, displayName)

            val id = UUID.randomUUID().toString()
            val storageFileName = safeStorageFileName(id)
            if (!writeBytes(storageFileName, bytes)) {
                return@withContext Result.failure(IllegalStateException("Could not write document to local storage."))
            }

            val savedFile = resolveSafeFile(storageFileName)
            val extractedText = extractTextOrSummary(category, bytes, savedFile)
            val now = System.currentTimeMillis()

            Result.success(
                DocumentEntity(
                    id = id,
                    fileName = displayName,
                    mimeType = resolvedMime,
                    category = category,
                    byteSize = bytes.size.toLong(),
                    notes = "",
                    tags = "",
                    extractedText = extractedText,
                    storageFileName = storageFileName,
                    createdAt = now,
                    updatedAt = now
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun readBytes(storageFileName: String): ByteArray? {
        val file = resolveSafeFile(storageFileName) ?: return null
        return runCatching {
            if (!file.isFile || file.length() > MAX_DOCUMENT_BYTES) return null
            file.readBytes()
        }.getOrNull()
    }

    fun writeBytes(storageFileName: String, bytes: ByteArray): Boolean {
        if (bytes.size.toLong() > MAX_DOCUMENT_BYTES) return false
        val file = resolveSafeFile(storageFileName) ?: return false
        return runCatching {
            val dir = documentsDir
            if (!dir.exists()) dir.mkdirs()
            file.writeBytes(bytes)
            true
        }.getOrDefault(false)
    }

    fun deleteFile(storageFileName: String): Boolean {
        val file = resolveSafeFile(storageFileName) ?: return false
        return runCatching {
            if (file.exists()) file.delete() else true
        }.getOrDefault(false)
    }

    suspend fun decodeImageForChat(document: DocumentEntity): Result<InMemoryCameraSnapshot> =
        withContext(Dispatchers.IO) {
            try {
                val file = resolveSafeFile(document.storageFileName)
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid document storage reference."))
                if (!file.isFile) {
                    return@withContext Result.failure(IllegalStateException("Image file is missing from local storage."))
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext Result.failure(IllegalStateException("Could not decode saved image."))
                }

                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (maxSide / (sampleSize * 2) >= PhoneSensorsPolicy.MAX_CAMERA_LONG_SIDE_PX) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                    ?: return@withContext Result.failure(IllegalStateException("Could not decode saved image."))

                val (targetW, targetH) = PhoneSensorsPolicy.computeDownscaleDimensions(
                    decoded.width,
                    decoded.height,
                    PhoneSensorsPolicy.MAX_CAMERA_LONG_SIDE_PX
                )
                val scaled = if (targetW != decoded.width || targetH != decoded.height) {
                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

                val out = ByteArrayOutputStream()
                try {
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    Result.success(
                        InMemoryCameraSnapshot(
                            base64Jpeg = b64,
                            width = scaled.width,
                            height = scaled.height
                        )
                    )
                } finally {
                    scaled.recycle()
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun resolveSafeFile(storageFileName: String): File? {
        val clean = storageFileName.trim()
        if (clean.isEmpty() || clean.contains('/') || clean.contains('\\') || clean.contains("..")) {
            return null
        }
        val dir = documentsDir
        val candidate = File(dir, clean)
        return runCatching {
            val baseCanonical = dir.canonicalFile
            val targetCanonical = candidate.canonicalFile
            if (targetCanonical.parentFile == baseCanonical) targetCanonical else null
        }.getOrNull()
    }

    private fun queryOpenableMetadata(uri: Uri): Pair<String?, Long> {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return null to -1L
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else null
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else -1L
                name to size
            } ?: (null to -1L)
        } catch (_: Exception) {
            null to -1L
        }
    }

    private fun readBoundedBytes(input: java.io.InputStream, declaredSize: Long): ByteArray {
        if (declaredSize > MAX_DOCUMENT_BYTES) {
            throw IllegalArgumentException(OVERSIZE_ERROR_MESSAGE)
        }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_DOCUMENT_BYTES) {
                throw IllegalArgumentException(OVERSIZE_ERROR_MESSAGE)
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun extractTextOrSummary(category: String, bytes: ByteArray, savedFile: File?): String {
        return when (category) {
            CATEGORY_TEXT -> {
                String(bytes, StandardCharsets.UTF_8)
                    .replace("\u0000", "")
                    .trim()
                    .take(MAX_EXTRACTED_TEXT_CHARS)
            }
            CATEGORY_PDF -> extractPdfSummary(savedFile)
            CATEGORY_IMAGE -> extractImageSummary(bytes)
            CATEGORY_AUDIO, CATEGORY_VIDEO -> extractMediaSummary(category, savedFile)
            else -> ""
        }
    }

    private fun extractPdfSummary(savedFile: File?): String {
        if (savedFile == null || !savedFile.isFile) return ""
        return runCatching {
            ParcelFileDescriptor.open(savedFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pages = renderer.pageCount
                    if (pages <= 0) return@use "PDF document (0 pages)."
                    val firstSize = renderer.openPage(0).use { p -> "${p.width}x${p.height} pt" }
                    "PDF document: $pages page${if (pages == 1) "" else "s"} (first page $firstSize)."
                }
            }
        }.getOrDefault("")
    }

    private fun extractImageSummary(bytes: ByteArray): String {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Image dimensions: ${bounds.outWidth}x${bounds.outHeight} px."
            } else {
                ""
            }
        }.getOrDefault("")
    }

    private fun extractMediaSummary(category: String, savedFile: File?): String {
        if (savedFile == null || !savedFile.isFile) return ""
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(savedFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()

            val parts = mutableListOf<String>()
            if (durationMs != null && durationMs > 0L) {
                val secs = durationMs / 1000L
                parts += String.format(Locale.US, "Duration %d:%02d", secs / 60L, secs % 60L)
            }
            if (width != null && height != null && width > 0 && height > 0) {
                parts += "${width}x${height} px"
            }
            if (title.isNotEmpty()) parts += "Title: $title"
            if (artist.isNotEmpty()) parts += "Artist: $artist"
            if (parts.isEmpty()) "" else "$category metadata: ${parts.joinToString(" | ")}"
        } catch (_: Exception) {
            ""
        } finally {
            runCatching { retriever.release() }
        }
    }

    companion object {
        const val DOCUMENTS_SUBDIR = "documents"
        const val MAX_DOCUMENT_BYTES: Long = 5L * 1024L * 1024L // 5 MB hard cap
        const val OVERSIZE_ERROR_MESSAGE = "Document exceeds maximum allowed size (5 MB)."
        private const val MAX_EXTRACTED_TEXT_CHARS = 12_000

        const val CATEGORY_TEXT = "TEXT"
        const val CATEGORY_PDF = "PDF"
        const val CATEGORY_IMAGE = "IMAGE"
        const val CATEGORY_AUDIO = "AUDIO"
        const val CATEGORY_VIDEO = "VIDEO"
        const val CATEGORY_FILE = "FILE"

        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "markdown", "json", "csv", "tsv", "xml", "yaml", "yml",
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "html", "htm",
            "css", "sh", "sql", "ini", "toml", "properties", "log", "gradle"
        )

        fun sanitizeDisplayName(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = base
                .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trimStart('.')
                .take(120)
            return cleaned.ifEmpty { "document" }
        }

        fun safeStorageFileName(id: String): String {
            val safeId = id.trim().replace(Regex("[^A-Za-z0-9_\\-]"), "").take(64)
            return "doc_${safeId.ifEmpty { "item" }}.bin"
        }

        fun inferMimeFromFileName(fileName: String): String {
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            return when (ext) {
                "txt", "log", "properties", "ini", "toml" -> "text/plain"
                "md", "markdown" -> "text/markdown"
                "json" -> "application/json"
                "csv" -> "text/csv"
                "xml" -> "application/xml"
                "yaml", "yml" -> "application/x-yaml"
                "html", "htm" -> "text/html"
                "css" -> "text/css"
                "js" -> "text/javascript"
                "kt", "kts", "java", "py", "ts", "sh", "sql", "gradle" -> "text/plain"
                "pdf" -> "application/pdf"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                "heic", "heif" -> "image/heic"
                "mp3" -> "audio/mpeg"
                "wav" -> "audio/wav"
                "m4a" -> "audio/mp4"
                "ogg" -> "audio/ogg"
                "flac" -> "audio/flac"
                "aac" -> "audio/aac"
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "mov" -> "video/quicktime"
                else -> "application/octet-stream"
            }
        }

        fun classifyCategory(mimeType: String, fileName: String): String {
            val effectiveMime = mimeType.trim().lowercase(Locale.US).let { raw ->
                if (raw.isEmpty() || raw == "application/octet-stream") {
                    inferMimeFromFileName(fileName).lowercase(Locale.US)
                } else {
                    raw
                }
            }
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
            return when {
                effectiveMime == "application/pdf" || ext == "pdf" -> CATEGORY_PDF
                effectiveMime.startsWith("image/") -> CATEGORY_IMAGE
                effectiveMime.startsWith("audio/") -> CATEGORY_AUDIO
                effectiveMime.startsWith("video/") -> CATEGORY_VIDEO
                effectiveMime.startsWith("text/") ||
                    effectiveMime == "application/json" ||
                    effectiveMime == "application/xml" ||
                    effectiveMime == "application/x-yaml" ||
                    effectiveMime == "application/yaml" ||
                    effectiveMime == "application/javascript" ||
                    ext in TEXT_EXTENSIONS -> CATEGORY_TEXT
                else -> CATEGORY_FILE
            }
        }

        fun formatByteSize(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
            }
        }
    }
}
