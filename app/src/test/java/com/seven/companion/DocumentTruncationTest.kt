package com.seven.companion

import com.seven.companion.data.DocumentStorageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentTruncationTest {

    @Test
    fun documentLimitsSignificantlyExceedTenKb() {
        assertTrue(DocumentStorageManager.MAX_CHAT_TEXT_CHARS >= 120_000)
        assertTrue(DocumentStorageManager.MAX_EXTRACTED_TEXT_CHARS >= 200_000)
        assertTrue(DocumentStorageManager.MAX_DOCUMENT_READ_CHARS >= 120_000)
        assertTrue(DocumentStorageManager.MAX_FULL_TEXT_READ_CHARS >= 1_000_000)
    }

    @Test
    fun truncateWithNoticePreservesLargeDocumentsBelowLimitAndAnnotatesAboveLimit() {
        val fiftyKbText = "A".repeat(50_000)
        val preserved = DocumentStorageManager.truncateWithNotice(
            fiftyKbText,
            DocumentStorageManager.MAX_CHAT_TEXT_CHARS
        )
        assertEquals(fiftyKbText, preserved)
        assertFalse(preserved.contains("[Truncated"))

        val oversized = "B".repeat(150_000)
        val trimmed = DocumentStorageManager.truncateWithNotice(
            oversized,
            DocumentStorageManager.MAX_CHAT_TEXT_CHARS
        )
        assertTrue(trimmed.startsWith("B".repeat(120_000)))
        assertTrue(trimmed.contains("[Truncated at 120000 of 150000 characters]"))
    }

    @Test
    fun extractDocxTextPreservesDocumentsWellAboveThirtyTwoKb() {
        val paragraph = "Seven roost chronicle entry — keeping full context intact. ".repeat(1_000)
        assertTrue(paragraph.length > 50_000)

        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>$paragraph</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("word/document.xml"))
            zos.write(xml.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val extracted = DocumentStorageManager.extractDocxText(baos.toByteArray())
        assertEquals(paragraph.trim().length, extracted.length)
        assertEquals(paragraph.trim(), extracted)
    }
}
