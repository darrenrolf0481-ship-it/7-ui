package com.seven.companion

import com.seven.companion.ai.DocumentKind
import com.seven.companion.ai.GeminiMediaRepository
import com.seven.companion.ai.OfficeDocumentExtractor
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeDocumentExtractorTest {

    @Test
    fun resolveDocumentKind_identifiesAllSupportedOfficeAndPdfFormats() {
        assertEquals(DocumentKind.PDF, OfficeDocumentExtractor.resolveDocumentKind("report.pdf", ""))
        assertEquals(DocumentKind.DOCX, OfficeDocumentExtractor.resolveDocumentKind("brief.docx", ""))
        assertEquals(DocumentKind.XLSX, OfficeDocumentExtractor.resolveDocumentKind("budget.xlsx", ""))
        assertEquals(DocumentKind.PPTX, OfficeDocumentExtractor.resolveDocumentKind("deck.pptx", ""))
        assertEquals(DocumentKind.PLAIN_TEXT, OfficeDocumentExtractor.resolveDocumentKind("notes.md", "text/markdown"))
    }

    @Test
    fun extractDocxText_extractsParagraphsInOrder() {
        val zipBytes = createZip(
            "word/document.xml" to """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>Quarterly Summary</w:t></w:r></w:p>
                    <w:p><w:r><w:t>Revenue grew 18 percent year over year.</w:t></w:r></w:p>
                  </w:body>
                </w:document>
            """.trimIndent()
        )
        val extracted = OfficeDocumentExtractor.extractDocxText(zipBytes)
        assertTrue(extracted.contains("Quarterly Summary"))
        assertTrue(extracted.contains("Revenue grew 18 percent year over year."))
    }

    @Test
    fun extractXlsxText_resolvesSheetNamesAndSharedStrings() {
        val zipBytes = createZip(
            "xl/workbook.xml" to """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheets><sheet name="Forecast" sheetId="1"/></sheets>
                </workbook>
            """.trimIndent(),
            "xl/sharedStrings.xml" to """
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <si><t>Metric</t></si>
                  <si><t>Target</t></si>
                </sst>
            """.trimIndent(),
            "xl/worksheets/sheet1.xml" to """
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>0</v></c>
                      <c r="B1" t="s"><v>1</v></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="inlineStr"><is><t>Users</t></is></c>
                      <c r="B2"><v>4200</v></c>
                    </row>
                  </sheetData>
                </worksheet>
            """.trimIndent()
        )
        val extracted = OfficeDocumentExtractor.extractXlsxText(zipBytes)
        assertTrue(extracted.contains("### Forecast"))
        assertTrue(extracted.contains("A1: Metric | B1: Target"))
        assertTrue(extracted.contains("A2: Users | B2: 4200"))
    }

    @Test
    fun extractPptxText_extractsOrderedSlidesAndSpeakerNotes() {
        val zipBytes = createZip(
            "ppt/slides/slide1.xml" to """
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>Moonlit Roost Roadmap</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:sld>
            """.trimIndent(),
            "ppt/notesSlides/notesSlide1.xml" to """
                <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                         xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <a:t>Highlight Q4 milestone</a:t>
                </p:notes>
            """.trimIndent()
        )
        val extracted = OfficeDocumentExtractor.extractPptxText(zipBytes)
        assertTrue(extracted.contains("### Slide 1"))
        assertTrue(extracted.contains("Moonlit Roost Roadmap"))
        assertTrue(extracted.contains("Speaker Notes: Highlight Q4 milestone"))
    }

    @Test
    fun normalizeAudioMimeType_handlesCommonAudioExtensions() {
        assertEquals("audio/mpeg", GeminiMediaRepository.normalizeAudioMimeType("memo.mp3", null))
        assertEquals("audio/wav", GeminiMediaRepository.normalizeAudioMimeType("clip.wav", "audio/x-wav"))
        assertEquals("audio/mp4", GeminiMediaRepository.normalizeAudioMimeType("note.m4a", "audio/x-m4a"))
        assertEquals("audio/flac", GeminiMediaRepository.normalizeAudioMimeType("master.flac", "application/octet-stream"))
    }

    private fun createZip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, xml) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
