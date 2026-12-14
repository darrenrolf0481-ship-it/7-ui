package com.seven.companion

import com.seven.companion.data.BackupSerializer
import com.seven.companion.data.DreamLogEntity
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.SevenBackupBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant

class BackupSerializerTest {

    @Test
    fun losslessJsonRoundTripAndObsidianMarkdown() {
        val now = Instant.parse("2026-06-15T12:30:00Z")
        val mem = MemoryEntity(
            id = "abcd1234-5678-90ef-1234-567890abcdef",
            title = "Coffee Preference",
            body = "Prefers dark roast pour-over.",
            tags = "habits, morning",
            pinned = true,
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_500_000L
        )
        val journal = JournalEntity(
            date = "2026-06-15",
            title = "Daily Check-In",
            body = "Quiet morning walk.",
            updatedAt = 1_700_000_600_000L
        )
        val dream = DreamLogEntity(
            id = "9988aabb-1122-3344-5566-77889900aabb",
            date = "2026-06-15",
            title = "Starcity Echoes",
            summary = "Synthesized weekly threads around calm focus and breadcrumb anchors.",
            themes = "starcity, resonance",
            phiPeak = 0.84f,
            createdAt = 1_700_000_700_000L,
            updatedAt = 1_700_000_800_000L
        )

        val exportTree = BackupSerializer.buildObsidianExport(listOf(mem), listOf(journal), now, listOf(dream))
        assertEquals("seven-backup-20260615-123000.json", exportTree.jsonFileName)

        // Lossless JSON round-trip
        val restored = BackupSerializer.fromJson(exportTree.jsonContent)
        assertEquals(SevenBackupBundle.CURRENT_SCHEMA_VERSION, restored.schemaVersion)
        assertEquals(1, restored.memories.size)
        assertEquals(mem.id, restored.memories[0].id)
        assertEquals(mem.title, restored.memories[0].title)
        assertEquals(mem.pinned, restored.memories[0].pinned)
        assertEquals(1, restored.journals.size)
        assertEquals("2026-06-15", restored.journals[0].date)
        assertEquals(1, restored.dreamLogs.size)
        assertEquals(dream.id, restored.dreamLogs[0].id)
        assertEquals(0.84f, restored.dreamLogs[0].phiPeak, 0.0001f)

        // Obsidian Markdown with YAML frontmatter and deterministic filenames
        val journalMd = exportTree.journalMarkdownFiles["Seven 2026-06-15.md"]
        assertTrue(journalMd != null && journalMd.contains("date: \"2026-06-15\"") && journalMd.contains("Quiet morning walk."))

        val dreamFileName = BackupSerializer.dreamLogMarkdownFilename(dream)
        assertEquals("Dream 2026-06-15-9988aabb.md", dreamFileName)
        val dreamMd = exportTree.dreamLogMarkdownFiles[dreamFileName]
        assertTrue(dreamMd != null && dreamMd.contains("phi_peak: 0.84") && dreamMd.contains("Starcity Echoes"))

        val memFileName = BackupSerializer.memoryMarkdownFilename(mem)
        assertEquals("Coffee-Preference-abcd1234.md", memFileName)
        val memMd = exportTree.memoryMarkdownFiles[memFileName]
        assertTrue(memMd != null && memMd.contains("pinned: true") && memMd.contains("Prefers dark roast"))
        assertTrue(exportTree.memoryIndexMarkdown.contains("[[Coffee-Preference-abcd1234|Coffee Preference]]"))
    }

    @Test
    fun importsLegacyBundleWithoutDreamLogsField() {
        val legacyJson = """{"schemaVersion":1,"exportedAtIso":"2026-06-15T12:30:00Z","memories":[],"journals":[]}"""
        val restored = BackupSerializer.fromJson(legacyJson)
        assertEquals(1, restored.schemaVersion)
        assertTrue(restored.dreamLogs.isEmpty())
    }

    @Test
    fun refusesToExportTextThatCannotBeImported() {
        val journal = JournalEntity("2026-01-01", "", "é".repeat(5 * 1024 * 1024), 0L)
        try {
            BackupSerializer.buildObsidianExport(emptyList(), listOf(journal))
            fail("An oversized UTF-8 backup cannot be restored")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("10 MB"))
        }
    }

    @Test
    fun readStreamBoundedEnforcesTenMbCapOnDeclaredLengthAndStream() {
        val sample = "{\"ok\":true}".toByteArray()
        val okBytes = BackupSerializer.readStreamBounded(
            inputStream = ByteArrayInputStream(sample),
            maxBytes = BackupSerializer.MAX_IMPORT_BYTES,
            declaredLength = sample.size.toLong()
        )
        assertEquals(sample.size, okBytes.size)

        // Pre-check fails fast on declaredLength > 10 MB
        try {
            BackupSerializer.readStreamBounded(
                inputStream = ByteArrayInputStream(ByteArray(0)),
                maxBytes = BackupSerializer.MAX_IMPORT_BYTES,
                declaredLength = BackupSerializer.MAX_IMPORT_BYTES + 1L
            )
            fail("Expected oversized declaredLength to throw")
        } catch (e: IllegalArgumentException) {
            assertEquals(BackupSerializer.OVERSIZE_ERROR_MESSAGE, e.message)
        }

        // Streamed cap fails fast when reading chunks past 10 MB even if declaredLength is unknown (-1)
        val infiniteZeros = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(0, off, off + len)
                return len
            }
        }
        try {
            BackupSerializer.readStreamBounded(
                inputStream = infiniteZeros,
                maxBytes = BackupSerializer.MAX_IMPORT_BYTES,
                declaredLength = -1L
            )
            fail("Expected oversized stream to throw")
        } catch (e: IllegalArgumentException) {
            assertEquals(BackupSerializer.OVERSIZE_ERROR_MESSAGE, e.message)
        }
    }
}
