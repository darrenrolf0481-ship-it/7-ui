package com.seven.companion.data

import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.GZIPInputStream

class ManifestArchiveDurabilityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun atomicGzipWriterProducesReadableDurableFile() {
        val dir = folder.newFolder("audit")
        val lines = listOf("{\"id\":1}", "{\"id\":2}")
        val ok = AtomicGzipArchiveWriter.writeCompressedJsonl(dir, "manifest.jsonl.gz", lines)
        assertTrue(ok)
        val target = File(dir, "manifest.jsonl.gz")
        assertTrue(target.exists())
        assertTrue(target.length() > 0L)
        // readable after "restart" (fresh read)
        val read = GZIPInputStream(target.inputStream()).bufferedReader().readLines()
        assertEquals(lines, read)
    }
}
