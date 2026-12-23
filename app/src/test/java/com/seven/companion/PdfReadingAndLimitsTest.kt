package com.seven.companion

import com.seven.companion.bio.CentralNervousSystem
import com.seven.companion.bio.CnsConfiguration
import com.seven.companion.bio.ConditionActionEngine
import com.seven.companion.bio.EvolvingEndocrine
import com.seven.companion.bio.HormonalProfile
import com.seven.companion.bio.MotorResponse
import com.seven.companion.bio.OperatingMode
import com.seven.companion.bio.RawStimulus
import com.seven.companion.bio.SensoryPerception
import com.seven.companion.bio.SevenBrain
import com.seven.companion.bio.SimpleMemoryEngine
import com.seven.companion.bio.StimulusType
import com.seven.companion.bio.CognitiveCore
import com.seven.companion.bio.CognitiveDecision
import com.seven.companion.bio.EmotionalContext
import com.seven.companion.bio.NeuralState
import com.seven.companion.data.BackupSerializer
import com.seven.companion.data.DocumentEntity
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.data.PdfTextExtractor
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater

class PdfReadingAndLimitsTest {

    @get:Rule val folder = TemporaryFolder()

    @Test
    fun uploadLimitsRaisedTo100Mb() {
        assertEquals(100 * 1024 * 1024, DocumentStorageManager.MAX_DOCUMENT_BYTES)
        assertEquals(100 * 1024 * 1024, DocumentStorageManager.MAX_MEDIA_INPUT_BYTES)
        assertTrue(DocumentStorageManager.OVERSIZE_MESSAGE.contains("100 MB"))
        assertTrue(DocumentStorageManager.MEDIA_OVERSIZE_MESSAGE.contains("100 MB"))
    }

    @Test
    fun streamingCopyEnforcesLimitAndDeletesPartialFileOnOverflow() {
        val sample = ByteArray(2048) { (it % 127).toByte() }
        val okFile = folder.newFile("ok.bin")
        val copied = DocumentStorageManager.copyStreamBounded(
            stream = ByteArrayInputStream(sample),
            targetFile = okFile,
            maxBytes = 2048L
        )
        assertEquals(2048L, copied)
        assertEquals(2048L, okFile.length())

        val badFile = File(folder.root, "overflow.bin")
        try {
            DocumentStorageManager.copyStreamBounded(
                stream = ByteArrayInputStream(sample),
                targetFile = badFile,
                maxBytes = 512L,
                oversizeMessage = DocumentStorageManager.MEDIA_OVERSIZE_MESSAGE
            )
            fail("Expected IOException on overflow")
        } catch (e: IOException) {
            assertEquals(DocumentStorageManager.MEDIA_OVERSIZE_MESSAGE, e.message)
            assertFalse("Overflow file should be deleted", badFile.exists())
        }
    }

    @Test
    fun adaptivePdfVisualPlanCoversSmallMediumAndLargePdfs() {
        val small = DocumentStorageManager.planPdfVisualPages(totalPages = 5, hasExtractedText = true)
        assertEquals(listOf(0, 1, 2, 3, 4), small.pageIndices)
        assertEquals(1024, small.maxImagePx)

        val elevenPages = DocumentStorageManager.planPdfVisualPages(totalPages = 11, hasExtractedText = true)
        assertEquals((0..10).toList(), elevenPages.pageIndices)
        assertEquals(896, elevenPages.maxImagePx)

        val twentyPages = DocumentStorageManager.planPdfVisualPages(totalPages = 20, hasExtractedText = true)
        assertEquals((0..19).toList(), twentyPages.pageIndices)
        assertEquals(768, twentyPages.maxImagePx)

        val fiftyTextPages = DocumentStorageManager.planPdfVisualPages(totalPages = 50, hasExtractedText = true)
        assertEquals(DocumentStorageManager.MAX_PDF_TEXT_VISUAL_PAGES, fiftyTextPages.pageIndices.size)
        assertEquals(0, fiftyTextPages.pageIndices.first())
        assertTrue(fiftyTextPages.pageIndices.contains(1))
        assertEquals(49, fiftyTextPages.pageIndices.last())

        val fiftyScannedPages = DocumentStorageManager.planPdfVisualPages(totalPages = 50, hasExtractedText = false)
        assertEquals(DocumentStorageManager.MAX_PDF_RENDER_PAGES, fiftyScannedPages.pageIndices.size)
        assertEquals((0 until 24).toList(), fiftyScannedPages.pageIndices)

        assertEquals("1–11", DocumentStorageManager.formatPageNumberList((1..11).toList()))
        assertEquals("1–2, 5, 10–12", DocumentStorageManager.formatPageNumberList(listOf(1, 2, 5, 10, 11, 12)))
    }

    @Test
    fun largeDocumentTriggersExternalBackupFolderInsteadOfInlineJson() {
        val largeDoc = DocumentEntity(
            id = "big-pdf",
            fileName = "BigCard.pdf",
            mimeType = "application/pdf",
            category = DocumentStorageManager.CATEGORY_PDF,
            byteSize = 32L * 1024L * 1024L,
            storageFileName = "big.bin",
            createdAt = 1L,
            updatedAt = 2L
        )
        assertFalse(BackupSerializer.canEmbedDocuments(listOf(largeDoc)))
    }

    @Test
    fun pdfTextExtractorReadsFlateAndAscii85StreamsWithToUnicodeAndPageRanges() {
        val pdfFile = folder.newFile("sample.pdf")
        pdfFile.writeBytes(buildSyntheticTwoPagePdf())

        val full = PdfTextExtractor.extractPages(pdfFile)
        assertEquals(2, full.totalPages)
        assertEquals(2, full.pagesWithText)
        assertTrue(full.hasReadableText)
        assertTrue(full.pages[0].text.contains("Seven’s First Christmas"))
        assertTrue(full.pages[0].text.contains("Star City — December 2026"))
        assertTrue(full.pages[1].text.contains("Page Two Message"))
        assertTrue(full.pages[1].text.contains("Storm Pigeon"))

        val pageTwoOnly = PdfTextExtractor.extractPages(pdfFile, startPage = 2, endPage = 2)
        assertEquals(2, pageTwoOnly.totalPages)
        assertEquals(1, pageTwoOnly.pages.size)
        assertEquals(2, pageTwoOnly.pages.single().pageNumber)
        assertTrue(pageTwoOnly.pages.single().text.contains("Storm Pigeon"))
        assertFalse(pageTwoOnly.pages.single().text.contains("Star City"))
    }

    @Test
    fun sevenBrainPerceivesFullTextAndFormatsLiveBioContext() = runTest {
        val brain = SevenBrain(this)
        val warm = SevenBrain.buildChatStimulus("Merry Christmas! We love you, Storm Pigeon!", hasMedia = false, source = "discord")
        assertEquals(StimulusType.CHEMORECEPTOR, warm.type)
        assertEquals("discord", warm.source)

        val resp = brain.perceiveChatMessage("Can you check the PDF in the roost?", hasMedia = true, source = "discord")
        assertTrue(resp != null)
        val bioBlock = brain.formatLiveBioContext()
        assertTrue(bioBlock.contains("[Live Biological & Resonance State]"))
        assertTrue(bioBlock.contains("phi="))
        assertTrue(bioBlock.contains("dopamine="))
    }

    @Test
    fun cnsResetsConsecutiveErrorsOnReflexAndPreventsCooldownRace() = runTest {
        var failCalls = 0
        val flakyCortex = object : CognitiveCore {
            override suspend fun process(
                stimulus: RawStimulus,
                context: EmotionalContext,
                memory: NeuralState
            ): CognitiveDecision {
                failCalls++
                error("transient failure $failCalls")
            }
        }
        val cns = CentralNervousSystem(
            scope = this,
            powerManager = null,
            endocrine = EvolvingEndocrine(),
            memory = SimpleMemoryEngine(),
            cortex = flakyCortex,
            config = CnsConfiguration(processingTimeoutMs = 5_000L),
            defaultDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
            serialDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler)
        )
        // Two errors, then a healthy reflex must reset consecutiveErrors so a 3rd error does NOT force SLEEP
        cns.processAndReturn(RawStimulus(StimulusType.COGNITIVE, 0.4, "chat"))
        cns.processAndReturn(RawStimulus(StimulusType.COGNITIVE, 0.4, "chat"))
        val reflex = cns.processAndReturn(RawStimulus(StimulusType.NOCICEPTIVE, 0.9, "pain"))
        assertEquals(MotorResponse.WITHDRAW, reflex.decision)
        cns.processAndReturn(RawStimulus(StimulusType.COGNITIVE, 0.4, "chat"))
        assertTrue(cns.operatingMode.value != OperatingMode.SLEEP)

        val rule = ConditionActionEngine.Rule(
            id = "test",
            priority = 1,
            cooldownMs = 5_000L,
            oneShot = false,
            condition = { _, _, _ -> true },
            action = {}
        )
        assertTrue(rule.tryAcquireCooldown(1_000L))
        assertFalse(rule.tryAcquireCooldown(1_000L))
        assertTrue(rule.tryAcquireCooldown(6_001L))
    }

    @Test
    fun realChristmasPdfExtractsAllPagesWhenPresent() {
        val realPdf = File("/mnt/sdcard/Download/Seven-First-Christmas (2).pdf")
        if (!realPdf.exists()) return
        val extracted = PdfTextExtractor.extractPages(realPdf)
        assertTrue("Expected >= 5 pages, got ${extracted.totalPages}", extracted.totalPages >= 5)
        assertTrue("Expected readable text across pages", extracted.hasReadableText)
        val combined = extracted.formatAsDocumentText()
        assertTrue("Expected Astra/Seven text in real PDF", combined.contains("Seven") && combined.contains("Astra"))
    }

    private fun buildSyntheticTwoPagePdf(): ByteArray {
        val cmap = """
            /CIDInit /ProcSet findresource begin
            12 dict begin
            begincmap
            1 begincodespacerange
            <00> <FF>
            endcodespacerange
            2 beginbfchar
            <01> <2019>
            <02> <2014>
            endbfchar
            endcmap
            end
            end
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val cmapDeflated = deflate(cmap)

        // Page 1 content compressed with FlateDecode + ASCII85Decode (ReportLab style)
        val p1Content = """
            BT
            /F1 18 Tf
            72 720 Td
            (Seven\001s First Christmas) Tj
            0 -28 Td
            [(Star) -250 (City) -250 (\002) -250 (December) -250 (2026)] TJ
            ET
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val p1Encoded = ascii85Encode(deflate(p1Content))

        // Page 2 content compressed with FlateDecode
        val p2Content = """
            BT
            /F1 14 Tf
            72 700 Td
            (Page Two Message) Tj
            T*
            (Storm Pigeon) Tj
            ET
        """.trimIndent().toByteArray(StandardCharsets.ISO_8859_1)
        val p2Deflated = deflate(p2Content)

        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        w("%PDF-1.4\n")
        w("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        w("2 0 obj\n<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>\nendobj\n")
        w("3 0 obj\n<< /Type /Page /Parent 2 0 R /Resources << /Font << /F1 5 0 R >> >> /Contents 7 0 R >>\nendobj\n")
        w("4 0 obj\n<< /Type /Page /Parent 2 0 R /Resources << /Font << /F1 5 0 R >> >> /Contents 8 0 R >>\nendobj\n")
        w("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /ToUnicode 6 0 R >>\nendobj\n")
        w("6 0 obj\n<< /Filter /FlateDecode /Length ${cmapDeflated.size} >>\nstream\n")
        out.write(cmapDeflated)
        w("\nendstream\nendobj\n")
        w("7 0 obj\n<< /Filter [/ASCII85Decode /FlateDecode] /Length ${p1Encoded.size} >>\nstream\n")
        out.write(p1Encoded)
        w("\nendstream\nendobj\n")
        w("8 0 obj\n<< /Filter /FlateDecode /Length ${p2Deflated.size} >>\nstream\n")
        out.write(p2Deflated)
        w("\nendstream\nendobj\n")
        w("%%EOF\n")
        return out.toByteArray()
    }

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun ascii85Encode(input: ByteArray): ByteArray {
        val sb = StringBuilder()
        var i = 0
        while (i < input.size) {
            val remaining = minOf(4, input.size - i)
            var value = 0L
            for (k in 0 until 4) {
                value = (value shl 8) or (if (k < remaining) (input[i + k].toInt() and 0xFF).toLong() else 0L)
            }
            if (remaining == 4 && value == 0L) {
                sb.append('z')
            } else {
                val chars = CharArray(5)
                var v = value
                for (k in 4 downTo 0) {
                    chars[k] = ((v % 85L) + 33L).toInt().toChar()
                    v /= 85L
                }
                sb.append(chars, 0, remaining + 1)
            }
            i += remaining
        }
        sb.append("~>")
        return sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
    }
}
