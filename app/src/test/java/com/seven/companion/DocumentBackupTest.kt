package com.seven.companion

import com.seven.companion.data.BackupSerializer
import com.seven.companion.data.DocumentEntity
import com.seven.companion.data.DocumentFolderRequired
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.restoreDocuments
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentBackupTest {

    @get:Rule val folder = TemporaryFolder()

    private fun document(id: String, size: Int) = DocumentEntity(
        id = id, fileName = "note.txt", mimeType = "text/plain", category = "TEXT",
        byteSize = size.toLong(), storageFileName = "old-$id.bin", createdAt = 10L, updatedAt = 20L
    )

    @Test
    fun largeBackupRestoresFromMirroredFilesOneAtATime() = runTest {
        val size = 4 * 1024 * 1024
        val docs = listOf(document("first", size), document("second", size))
        assertTrue(!BackupSerializer.canEmbedDocuments(docs))
        val tree = BackupSerializer.buildObsidianExport(
            emptyList(), emptyList(), documents = docs.map { it to null }
        )
        assertTrue(tree.needsDocumentFolder)
        val records = BackupSerializer.parseBoundedStream(tree.jsonContent.byteInputStream()).documents
        val missing = runCatching {
            restoreDocuments(records, folder.root, null) { fail("Cannot commit missing files") }
        }
        assertTrue(missing.exceptionOrNull() is DocumentFolderRequired)
        val restored = restoreDocuments(records, folder.root, openExternal = { name ->
            when (name) {
                "note-first.txt" -> ByteArray(size) { 1 }.inputStream()
                "note-second.txt" -> ByteArray(size) { 2 }.inputStream()
                else -> null
            }
        }) { it }
        assertEquals(docs.map { it.id }, restored.map { it.id })
        restored.forEachIndexed { i, doc ->
            val file = folder.root.resolve(doc.storageFileName)
            assertEquals(size.toLong(), file.length())
            assertEquals(i + 1, file.inputStream().use { it.read() })
        }
    }

    @Test
    fun embeddedDocumentsUseFreshNamesAndNormalizeBlankIds() = runTest {
        val data = byteArrayOf(1, 2, 3)
        val docs = listOf("", "a/b", "a_b").map { document(it, data.size) to data }
        val tree = BackupSerializer.buildObsidianExport(emptyList(), emptyList(), documents = docs)
        assertTrue(!tree.needsDocumentFolder)
        val records = BackupSerializer.fromJson(tree.jsonContent).documents
        val restored = restoreDocuments(records, folder.root, null) { it }
        assertTrue(restored.first().id.isNotBlank())
        assertEquals(3, restored.map { it.storageFileName }.distinct().size)
        restored.forEach { assertArrayEquals(data, folder.root.resolve(it.storageFileName).readBytes()) }
    }

    @Test
    fun failedImportsCleanUpStagedFilesAndPreserveOriginals() = runTest {
        val original = folder.newFile("old-a.bin").apply { writeText("original") }
        val valid = BackupSerializer.createBundle(
            emptyList(), emptyList(), documents = listOf(document("a", 2) to byteArrayOf(3, 4))
        ).documents.single()
        val bad = valid.copy(id = "b")
        for (record in listOf(
            bad.copy(contentBase64 = "!"),
            bad.copy(byteSize = 1),
            bad.copy(byteSize = DocumentStorageManager.MAX_DOCUMENT_BYTES + 1L),
            bad.copy(contentBase64 = null),
            valid
        )) {
            val result = runCatching {
                restoreDocuments(listOf(valid, record), folder.root, { null }) { fail("Unexpected commit") }
            }
            assertTrue(result.exceptionOrNull() is Exception)
            assertEquals(listOf(original), folder.root.listFiles()!!.toList())
        }
        val failure = runCatching {
            restoreDocuments(listOf(valid), folder.root, null) { throw IOException("Simulated database failure") }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertEquals(listOf(original), folder.root.listFiles()!!.toList())
        assertEquals("original", original.readText())
    }

    @Test
    fun classifiesTextPdfImageAudioVideoAndGeneralFiles() {
        assertEquals(DocumentStorageManager.CATEGORY_TEXT, DocumentStorageManager.classifyCategory("text/plain", "notes.txt"))
        assertEquals(DocumentStorageManager.CATEGORY_PDF, DocumentStorageManager.classifyCategory("application/pdf", "guide.pdf"))
        assertEquals(DocumentStorageManager.CATEGORY_IMAGE, DocumentStorageManager.classifyCategory("image/webp", "pigeon.webp"))
        assertEquals(DocumentStorageManager.CATEGORY_AUDIO, DocumentStorageManager.classifyCategory("audio/mp4", "memo.m4a"))
        assertEquals(DocumentStorageManager.CATEGORY_VIDEO, DocumentStorageManager.classifyCategory("video/mp4", "clip.mp4"))
        assertEquals(DocumentStorageManager.CATEGORY_FILE, DocumentStorageManager.classifyCategory("application/octet-stream", "raw.dat"))
    }

    @Test
    fun boundedReaderEnforcesLimit() {
        val sample = ByteArray(1024) { 0x42 }
        val ok = DocumentStorageManager.readBytesBounded(ByteArrayInputStream(sample), maxBytes = 1024)
        assertEquals(1024, ok.size)

        try {
            DocumentStorageManager.readBytesBounded(ByteArrayInputStream(sample), maxBytes = 256)
            fail("Expected IOException when document exceeds limit")
        } catch (e: IOException) {
            assertEquals(DocumentStorageManager.OVERSIZE_MESSAGE, e.message)
        }
    }

    @Test
    fun losslessJsonRoundTripIncludesDocumentsAndExternalIndex() {
        val rawBytes = byteArrayOf(0x49, 0x44, 0x33, 0x03, 0x00, 0x01, 0x02)
        val doc = DocumentEntity(
            id = "doc-abcdef12",
            fileName = "Roost Note.mp3",
            mimeType = "audio/mpeg",
            category = DocumentStorageManager.CATEGORY_AUDIO,
            byteSize = rawBytes.size.toLong(),
            notes = "Voice memo for Seven",
            tags = "audio, roost",
            extractedText = "Audio (audio/mpeg, 00:05, 7 B)",
            storageFileName = DocumentStorageManager.safeStorageFileName("doc-abcdef12"),
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_200_000L
        )
        val tree = BackupSerializer.buildObsidianExport(
            memories = emptyList(),
            journals = emptyList(),
            now = Instant.parse("2026-12-13T17:30:00Z"),
            dreamLogs = emptyList(),
            documents = listOf(doc to rawBytes)
        )
        val restored = BackupSerializer.fromJson(tree.jsonContent)
        assertEquals(1, restored.documents.size)
        val rec = restored.documents.single()
        assertEquals("doc-abcdef12", rec.id)
        assertEquals("Roost Note.mp3", rec.fileName)
        assertEquals("AUDIO", rec.category)
        assertArrayEquals(rawBytes, Base64.getDecoder().decode(rec.contentBase64))
        assertTrue(tree.documentsIndexMarkdown?.contains("Roost Note.mp3") == true)
        assertEquals("Roost-Note-doc-abcd.mp3", BackupSerializer.externalDocumentFilename(doc))
    }

    @Test
    fun infersAudioFormatsAndExtractsDocxText() {
        assertEquals("ogg", DocumentStorageManager.inferAudioFormat("audio/ogg", "voice-message.ogg"))
        assertEquals("ogg", DocumentStorageManager.inferAudioFormat("audio/opus", "clip.opus"))
        assertEquals("m4a", DocumentStorageManager.inferAudioFormat("audio/mp4", "memo.m4a"))
        assertEquals("wav", DocumentStorageManager.inferAudioFormat("audio/wav", "sample"))
        assertEquals("mp3", DocumentStorageManager.inferAudioFormat("audio/mpeg", "song.mp3"))
        assertEquals(DocumentStorageManager.CATEGORY_TEXT, DocumentStorageManager.classifyCategory("application/octet-stream", "brief.docx"))

        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(
                "<w:document><w:body><w:p><w:r><w:t>Hello &amp; welcome</w:t></w:r></w:p><w:p><w:r><w:t>Second line</w:t></w:r></w:p></w:body></w:document>"
                    .toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val extracted = DocumentStorageManager.extractDocxText(zipOut.toByteArray())
        assertEquals("Hello & welcome\nSecond line", extracted)
    }
}
