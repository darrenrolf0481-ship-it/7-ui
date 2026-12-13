package com.seven.companion

import com.seven.companion.data.BackupSerializer
import com.seven.companion.data.DocumentEntity
import com.seven.companion.data.DocumentStorageManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentBackupTest {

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
        assertTrue(tree.documentsIndexMarkdown != null && tree.documentsIndexMarkdown!!.contains("Roost Note.mp3"))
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
