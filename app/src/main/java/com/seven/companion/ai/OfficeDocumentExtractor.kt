package com.seven.companion.ai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * Pure-Kotlin, zero-dependency extractor for Office Open XML documents (.docx, .xlsx, .pptx)
 * and plain text formats so Gemini can accurately analyze spreadsheets, slide decks, and Word files
 * while PDFs are sent natively via inlineData(bytes, "application/pdf").
 */
object OfficeDocumentExtractor {

    const val MIME_PDF = "application/pdf"
    const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

    val SUPPORTED_DOC_MIMES = arrayOf(
        MIME_PDF,
        MIME_DOCX,
        MIME_XLSX,
        MIME_PPTX,
        "text/plain",
        "text/csv",
        "text/markdown",
        "application/json"
    )

    private const val MAX_ZIP_ENTRIES = 200
    private const val MAX_ENTRY_BYTES = 8 * 1024 * 1024
    private const val MAX_EXTRACTED_CHARS = 250_000

    fun resolveDocumentKind(fileName: String, mimeType: String): DocumentKind {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.lowercase()
        return when {
            mime == MIME_PDF || ext == "pdf" -> DocumentKind.PDF
            mime == MIME_DOCX || ext == "docx" -> DocumentKind.DOCX
            mime == MIME_XLSX || ext == "xlsx" -> DocumentKind.XLSX
            mime == MIME_PPTX || ext == "pptx" -> DocumentKind.PPTX
            mime.startsWith("text/") || ext in setOf("txt", "md", "csv", "json", "xml", "log") -> DocumentKind.PLAIN_TEXT
            else -> DocumentKind.UNSUPPORTED
        }
    }

    fun extractDocxText(bytes: ByteArray): String {
        val entries = readZipEntries(bytes) { name ->
            name == "word/document.xml" ||
                name.startsWith("word/header") && name.endsWith(".xml") ||
                name.startsWith("word/footer") && name.endsWith(".xml")
        }
        val sb = StringBuilder()
        val ordered = entries.keys.sortedWith(
            compareBy<String> {
                when {
                    it.startsWith("word/header") -> 0
                    it == "word/document.xml" -> 1
                    else -> 2
                }
            }.thenBy { it }
        )
        for (name in ordered) {
            val xmlBytes = entries[name] ?: continue
            val doc = parseXmlSafely(xmlBytes) ?: continue
            val paragraphs = doc.getElementsByTagName("*")
            for (i in 0 until paragraphs.length) {
                val node = paragraphs.item(i)
                val local = localName(node)
                if (local == "p") {
                    val line = collectTextByTag(node, setOf("t", "tab", "br"))
                    if (line.isNotBlank()) {
                        sb.append(line.trim()).append('\n')
                    }
                }
                if (sb.length >= MAX_EXTRACTED_CHARS) break
            }
            if (sb.length >= MAX_EXTRACTED_CHARS) break
        }
        return sb.toString().trim().take(MAX_EXTRACTED_CHARS)
    }

    fun extractXlsxText(bytes: ByteArray): String {
        val entries = readZipEntries(bytes) { name ->
            name == "xl/sharedStrings.xml" ||
                name == "xl/workbook.xml" ||
                (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
        }

        val sharedStrings = mutableListOf<String>()
        entries["xl/sharedStrings.xml"]?.let { ssBytes ->
            parseXmlSafely(ssBytes)?.let { doc ->
                val nodes = doc.getElementsByTagName("*")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i)
                    if (localName(node) == "si") {
                        sharedStrings.add(collectTextByTag(node, setOf("t")))
                    }
                }
            }
        }

        val sheetNames = mutableListOf<String>()
        entries["xl/workbook.xml"]?.let { wbBytes ->
            parseXmlSafely(wbBytes)?.let { doc ->
                val nodes = doc.getElementsByTagName("*")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as? Element ?: continue
                    if (localName(node) == "sheet") {
                        val name = node.getAttribute("name")
                        if (name.isNotBlank()) sheetNames.add(name)
                    }
                }
            }
        }

        val sheetEntries = entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        val sb = StringBuilder()
        sheetEntries.forEachIndexed { index, path ->
            val title = sheetNames.getOrNull(index) ?: "Sheet ${index + 1}"
            sb.append("### ").append(title).append('\n')
            val xmlBytes = entries[path] ?: return@forEachIndexed
            val doc = parseXmlSafely(xmlBytes) ?: return@forEachIndexed
            val nodes = doc.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                if (localName(node) != "row") continue
                val cells = mutableListOf<String>()
                val children = node.childNodes
                for (c in 0 until children.length) {
                    val cell = children.item(c) as? Element ?: continue
                    if (localName(cell) != "c") continue
                    val type = cell.getAttribute("t")
                    val value = when (type) {
                        "s" -> {
                            val idx = findChildText(cell, "v")?.trim()?.toIntOrNull()
                            if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                        }
                        "inlineStr" -> collectTextByTag(cell, setOf("t"))
                        else -> findChildText(cell, "v").orEmpty()
                    }
                    if (value.isNotBlank()) {
                        val ref = cell.getAttribute("r")
                        cells.add(if (ref.isNotBlank()) "$ref: $value" else value)
                    }
                }
                if (cells.isNotEmpty()) {
                    sb.append(cells.joinToString(" | ")).append('\n')
                }
                if (sb.length >= MAX_EXTRACTED_CHARS) break
            }
            sb.append('\n')
            if (sb.length >= MAX_EXTRACTED_CHARS) return@forEachIndexed
        }
        return sb.toString().trim().take(MAX_EXTRACTED_CHARS)
    }

    fun extractPptxText(bytes: ByteArray): String {
        val entries = readZipEntries(bytes) { name ->
            (name.startsWith("ppt/slides/slide") && name.endsWith(".xml")) ||
                (name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml"))
        }

        val slideKeys = entries.keys
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        val sb = StringBuilder()
        slideKeys.forEachIndexed { idx, slideKey ->
            val slideNum = extractTrailingNumber(slideKey).takeIf { it > 0 } ?: (idx + 1)
            sb.append("### Slide ").append(slideNum).append('\n')
            val xmlBytes = entries[slideKey] ?: return@forEachIndexed
            val doc = parseXmlSafely(xmlBytes) ?: return@forEachIndexed
            val nodes = doc.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (localName(node) == "p") {
                    val text = collectTextByTag(node, setOf("t", "br"))
                    if (text.isNotBlank()) {
                        sb.append("- ").append(text.trim()).append('\n')
                    }
                }
                if (sb.length >= MAX_EXTRACTED_CHARS) break
            }

            val notesKey = "ppt/notesSlides/notesSlide$slideNum.xml"
            entries[notesKey]?.let { notesBytes ->
                parseXmlSafely(notesBytes)?.let { notesDoc ->
                    val notesText = collectTextByTag(notesDoc.documentElement, setOf("t")).trim()
                    if (notesText.isNotBlank()) {
                        sb.append("Speaker Notes: ").append(notesText).append('\n')
                    }
                }
            }
            sb.append('\n')
            if (sb.length >= MAX_EXTRACTED_CHARS) return@forEachIndexed
        }
        return sb.toString().trim().take(MAX_EXTRACTED_CHARS)
    }

    fun extractPlainText(bytes: ByteArray): String =
        String(bytes, StandardCharsets.UTF_8).trim().take(MAX_EXTRACTED_CHARS)

    private fun readZipEntries(
        bytes: ByteArray,
        predicate: (String) -> Boolean
    ): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var count = 0
            while (count < MAX_ZIP_ENTRIES) {
                val entry = zis.nextEntry ?: break
                count++
                if (!entry.isDirectory && predicate(entry.name)) {
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_ENTRY_BYTES) break
                        out.write(buffer, 0, read)
                    }
                    result[entry.name] = out.toByteArray()
                }
                zis.closeEntry()
            }
        }
        return result
    }

    private fun parseXmlSafely(xmlBytes: ByteArray): org.w3c.dom.Document? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
    }.getOrNull()

    private fun localName(node: Node): String =
        node.localName ?: node.nodeName.substringAfter(':')

    private fun findChildText(parent: Element, childLocalName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (localName(child) == childLocalName) {
                return child.textContent
            }
        }
        return null
    }

    private fun collectTextByTag(root: Node, targetTags: Set<String>): String {
        val sb = StringBuilder()
        fun walk(node: Node) {
            val local = localName(node)
            when {
                local == "tab" && "tab" in targetTags -> sb.append('\t')
                local == "br" && "br" in targetTags -> sb.append('\n')
                local in targetTags -> sb.append(node.textContent.orEmpty())
                else -> {
                    val children = node.childNodes
                    for (i in 0 until children.length) {
                        walk(children.item(i))
                    }
                }
            }
        }
        walk(root)
        return sb.toString()
    }

    private fun extractTrailingNumber(path: String): Int {
        val digits = Regex("(\\d+)\\.xml$").find(path)?.groupValues?.getOrNull(1)
        return digits?.toIntOrNull() ?: Int.MAX_VALUE
    }
}

enum class DocumentKind(val label: String) {
    PDF("PDF"),
    DOCX("Word (.docx)"),
    XLSX("Excel (.xlsx)"),
    PPTX("PowerPoint (.pptx)"),
    PLAIN_TEXT("Text"),
    UNSUPPORTED("Unsupported")
}
