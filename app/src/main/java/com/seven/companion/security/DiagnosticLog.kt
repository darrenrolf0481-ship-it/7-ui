package com.seven.companion.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Closed set of action codes permitted in diagnostic logs.
 * Free-form text, user content, sensor values, and secrets are NEVER stored.
 */
enum class DiagnosticAction(val code: String) {
    APP_INIT("APP_INIT"),
    LLM_REQUEST("LLM_REQUEST"),
    LLM_RESPONSE("LLM_RESPONSE"),
    TOOL_MEMORY_SEARCH("TOOL_MEMORY_SEARCH"),
    TOOL_MEMORY_SAVE("TOOL_MEMORY_SAVE"),
    TOOL_DOCUMENT_LIST("TOOL_DOCUMENT_LIST"),
    TOOL_DOCUMENT_READ("TOOL_DOCUMENT_READ"),
    DOCUMENT_SAVE("DOCUMENT_SAVE"),
    DOCUMENT_DELETE("DOCUMENT_DELETE"),
    TOOL_JOURNAL_READ("TOOL_JOURNAL_READ"),
    TOOL_JOURNAL_WRITE("TOOL_JOURNAL_WRITE"),
    TOOL_DREAM_LOG_READ("TOOL_DREAM_LOG_READ"),
    TOOL_DREAM_LOG_WRITE("TOOL_DREAM_LOG_WRITE"),
    TOOL_SUPERMEMORY_SEARCH("TOOL_SUPERMEMORY_SEARCH"),
    TOOL_SUPERMEMORY_SAVE("TOOL_SUPERMEMORY_SAVE"),
    TOOL_PERPLEXITY("TOOL_PERPLEXITY"),
    TOOL_GITHUB("TOOL_GITHUB"),
    TOOL_MCP_LIST("TOOL_MCP_LIST"),
    TOOL_MCP_CALL("TOOL_MCP_CALL"),
    TOOL_GROKBOT_OFFICE("TOOL_GROKBOT_OFFICE"),
    TOOL_BLOCKED("TOOL_BLOCKED"),
    SENSOR_DEVICE("SENSOR_DEVICE"),
    SENSOR_LOCATION("SENSOR_LOCATION"),
    SENSOR_TTS("SENSOR_TTS"),
    SENSOR_CAMERA("SENSOR_CAMERA"),
    SENSOR_HAPTIC("SENSOR_HAPTIC"),
    BACKUP_EXPORT("BACKUP_EXPORT"),
    BACKUP_IMPORT("BACKUP_IMPORT"),
    SECRETS_SAVED("SECRETS_SAVED"),
    SECRETS_CLEARED("SECRETS_CLEARED"),
    AVATAR_DIRECTIVE("AVATAR_DIRECTIVE"),
    DISCORD_START("DISCORD_START"),
    DISCORD_STOP("DISCORD_STOP"),
    DISCORD_GATEWAY("DISCORD_GATEWAY"),
    DISCORD_REPLY("DISCORD_REPLY"),
    DISCORD_CIRCUIT_BREAK("DISCORD_CIRCUIT_BREAK"),
    BACKGROUND_PRESENCE_START("BACKGROUND_PRESENCE_START"),
    BACKGROUND_PRESENCE_STOP("BACKGROUND_PRESENCE_STOP"),
    PUSH_NOTIFICATION_SENT("PUSH_NOTIFICATION_SENT"),
    FCM_TOKEN_REFRESH("FCM_TOKEN_REFRESH"),
    BOOT_RECOVERY("BOOT_RECOVERY")
}

data class DiagnosticEntry(
    val timestampMs: Long,
    val action: DiagnosticAction,
    val ok: Boolean
) {
    fun formatLine(): String {
        val status = if (ok) "OK" else "FAIL"
        return "$timestampMs | ${action.code} | $status"
    }
}

object DiagnosticRedactor {

    private val SECRET_PATTERNS = listOf(
        Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-+/=]{8,}"""),
        Regex("""(?i)(bot\s+)[A-Za-z0-9._\-]{16,}"""),
        Regex("""\bsk-[A-Za-z0-9_\-]{12,}\b"""),
        Regex("""\bpplx-[A-Za-z0-9_\-]{12,}\b"""),
        Regex("""\bsm_[A-Za-z0-9_\-]{8,}\b"""),
        Regex("""\bghp_[A-Za-z0-9]{20,}\b"""),
        Regex("""\bgithub_pat_[A-Za-z0-9_]{20,}\b"""),
        Regex("""[MN][A-Za-z\d]{23,28}\.[\w-]{6}\.[\w-]{27,}""")
    )

    fun maskSecret(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 8) return "••••••••"
        return "${trimmed.take(3)}••••••••${trimmed.takeLast(3)}"
    }

    fun redactSecrets(input: String): String {
        var sanitized = input
        for (pattern in SECRET_PATTERNS) {
            sanitized = pattern.replace(sanitized, "[REDACTED]")
        }
        return sanitized
    }

    fun isClosedActionCode(code: String): Boolean =
        DiagnosticAction.entries.any { it.code == code }
}

class DiagnosticLog(
    private val maxEntries: Int = 100,
    private val archiveDir: java.io.File? = null,
    private val archiveWriter: com.seven.companion.data.AuditArchiveWriter = com.seven.companion.data.AtomicGzipArchiveWriter
) {

    private val lock = Any()
    private val buffer = ArrayDeque<DiagnosticEntry>(maxEntries)
    private val _entries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = _entries.asStateFlow()

    @Volatile var archivedCount: Long = 0L
        private set
    @Volatile var archiveFailures: Long = 0L
        private set
    @Volatile var evictedCount: Long = 0L
        private set
    @Volatile var archiveWarningFlag: Boolean = false
        private set
    private var archiveSeq: Long = 0L

    fun record(action: DiagnosticAction, ok: Boolean, timestampMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (buffer.size >= maxEntries) {
                val oldest = buffer.first()
                val dir = archiveDir
                if (dir != null) {
                    val seq = ++archiveSeq
                    val day = java.time.Instant.ofEpochMilli(timestampMs).toString().take(10).replace("-", "")
                    val archived = archiveWriter.writeCompressedJsonl(
                        dir = dir,
                        fileName = "diagnostic_log_${day}_${timestampMs}_${seq}.jsonl.gz",
                        lines = listOf(
                            """{"timestampMs":${oldest.timestampMs},"action":"${oldest.action.code}","ok":${oldest.ok}}"""
                        )
                    )
                    if (!archived) {
                        archiveFailures += 1L
                        archiveWarningFlag = true
                        // Archive failure blocks eviction — retain oldest entry.
                    } else {
                        buffer.removeFirst()
                        archivedCount += 1L
                        evictedCount += 1L
                    }
                } else {
                    // Pure in-memory ring-buffer mode (no archiveDir configured): enforce maxEntries cap.
                    buffer.removeFirst()
                    evictedCount += 1L
                }
            }
            buffer.addLast(DiagnosticEntry(timestampMs = timestampMs, action = action, ok = ok))
            _entries.value = buffer.toList().asReversed()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }
}
