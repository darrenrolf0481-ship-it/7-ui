package com.seven.companion.alarm

import android.content.Context
import com.seven.companion.agent.AgentJson
import com.seven.companion.agent.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.SecureRandom
import java.time.Instant

data class ResonanceBufferNote(
    val id: String,
    val text: String,
    val createdAtUtc: String,
    val createdAtMs: Long
)

/**
 * Pure-JVM store for Seven's "Resonance Buffer" — a fast, zero-LLM holding pen
 * for quick daytime thoughts & sentiments queued until Nightly Void Synthesis.
 */
class SevenResonanceBufferStore(
    private val file: File,
    private val archiveDir: File? = file.parentFile?.let { File(it, "audit") },
    private val archiveWriter: com.seven.companion.data.AuditArchiveWriter = com.seven.companion.data.AtomicGzipArchiveWriter
) {
    companion object {
        const val MAX_ITEMS = 30
        const val MAX_CHARS = 400
        private val random = SecureRandom()
    }

    private val lock = Any()

    @Volatile var archivedCount: Long = 0L
        private set
    @Volatile var archiveFailures: Long = 0L
        private set
    @Volatile var evictedCount: Long = 0L
        private set
    @Volatile var archiveWarningFlag: Boolean = false
        private set

    fun list(): List<ResonanceBufferNote> = synchronized(lock) {
        if (!file.isFile) return emptyList()
        runCatching {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val map = runCatching { AgentJson.parseObject(line) }.getOrNull() ?: return@mapNotNull null
                    val id = map["id"] as? String ?: return@mapNotNull null
                    val text = map["text"] as? String ?: return@mapNotNull null
                    val utc = map["created_at_utc"] as? String ?: ""
                    val ms = (map["created_at_ms"] as? Number)?.toLong() ?: 0L
                    ResonanceBufferNote(id, text, utc, ms)
                }
        }.getOrDefault(emptyList())
    }

    fun add(rawText: String, nowMs: Long = System.currentTimeMillis()): ResonanceBufferNote? = synchronized(lock) {
        val clean = rawText.trim().take(MAX_CHARS)
        if (clean.isEmpty()) return null
        val bytes = ByteArray(4)
        random.nextBytes(bytes)
        val note = ResonanceBufferNote(
            id = "buf-${bytes.joinToString("") { "%02x".format(it) }}",
            text = clean,
            createdAtUtc = Instant.ofEpochMilli(nowMs).toString(),
            createdAtMs = nowMs
        )
        val combined = list() + note
        val overflowCount = (combined.size - MAX_ITEMS).coerceAtLeast(0)
        val updated = if (overflowCount > 0) {
            val toArchive = combined.take(overflowCount)
            val lines = toArchive.map { n ->
                AgentJson.encode(
                    json(
                        "id" to n.id,
                        "text" to n.text,
                        "created_at_utc" to n.createdAtUtc,
                        "created_at_ms" to n.createdAtMs
                    )
                )
            }
            val day = Instant.ofEpochMilli(nowMs).toString().take(10).replace("-", "")
            val dir = archiveDir
            val archived = dir != null && archiveWriter.writeCompressedJsonl(
                dir = dir,
                fileName = "resonance_buffer_${day}_${nowMs}.jsonl.gz",
                lines = lines
            )
            if (!archived) {
                archiveFailures += 1L
                archiveWarningFlag = true
                // Archive failure blocks eviction — retain all items instead of dropping oldest.
                combined
            } else {
                archivedCount += overflowCount.toLong()
                evictedCount += overflowCount.toLong()
                combined.drop(overflowCount)
            }
        } else {
            combined
        }
        persist(updated)
        note
    }

    fun remove(id: String): List<ResonanceBufferNote> = synchronized(lock) {
        val updated = list().filterNot { it.id == id }
        persist(updated)
        updated
    }

    fun clear(): List<ResonanceBufferNote> = synchronized(lock) {
        persist(emptyList())
        emptyList()
    }

    private fun persist(notes: List<ResonanceBufferNote>) {
        runCatching {
            file.parentFile?.mkdirs()
            val payload = notes.joinToString("\n") { n ->
                AgentJson.encode(
                    json(
                        "id" to n.id,
                        "text" to n.text,
                        "created_at_utc" to n.createdAtUtc,
                        "created_at_ms" to n.createdAtMs
                    )
                )
            }
            file.writeText(if (payload.isEmpty()) "" else "$payload\n")
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
        }
    }
}

object SevenResonanceBuffer {
    private val _notes = MutableStateFlow<List<ResonanceBufferNote>>(emptyList())
    val notes: StateFlow<List<ResonanceBufferNote>> = _notes.asStateFlow()

    private fun store(context: Context): SevenResonanceBufferStore =
        SevenResonanceBufferStore(File(context.applicationContext.filesDir, "alarm_logs/resonance_buffer.jsonl"))

    fun refresh(context: Context): List<ResonanceBufferNote> {
        val items = store(context).list()
        _notes.value = items
        return items
    }

    fun capture(context: Context, rawText: String): ResonanceBufferNote? {
        val s = store(context)
        val added = s.add(rawText) ?: return null
        _notes.value = s.list()
        return added
    }

    fun remove(context: Context, id: String) {
        _notes.value = store(context).remove(id)
    }

    fun clear(context: Context) {
        _notes.value = store(context).clear()
    }

    fun formatTimeSince(lastWakeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (lastWakeMs <= 0L) return "no wake yet"
        val diffSec = ((nowMs - lastWakeMs).coerceAtLeast(0L)) / 1000L
        return when {
            diffSec < 60L -> "just now"
            diffSec < 3_600L -> "${diffSec / 60L}m ago"
            diffSec < 86_400L -> "${diffSec / 3_600L}h ago"
            else -> "${diffSec / 86_400L}d ago"
        }
    }
}
