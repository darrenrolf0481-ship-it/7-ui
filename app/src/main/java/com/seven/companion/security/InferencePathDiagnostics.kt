package com.seven.companion.security

/**
 * Opt-in, default-OFF sanitized differential diagnostic recorder comparing Native UI and Discord
 * inference paths. Stores counts, section lengths, ordering, and millisecond timestamps ONLY —
 * never private memory contents, credentials, raw conversations, or hidden reasoning.
 */
data class InferenceTraceRecord(
    val source: String, // "native_ui" | "discord"
    val audience: String,
    val stimulusStartMs: Long,
    val stimulusEndMs: Long,
    val promptBuildMs: Long,
    val resolvedModel: String = "UNKNOWN",
    val fallbackUsed: Boolean? = null,
    val memoryStatsAvailable: Boolean = false,
    val memoryEligibleCount: Int = 0,
    val memoryExcludedCount: Int = 0,
    val memorySelectedCount: Int = 0,
    val memoryTruncatedCount: Int = 0,
    val identityCoreCount: Int = 0,
    val sectionOrder: List<String> = emptyList(),
    val sectionSizes: Map<String, Int> = emptyMap(),
    val estimatedPromptTokens: Int = 0,
    val strippedThinkingTags: Boolean = false,
    val strippedAvatarDirective: Boolean = false
) {
    val stimulusDurationMs: Long get() = (stimulusEndMs - stimulusStartMs).coerceAtLeast(0L)
    val stimulusPrecededPrompt: Boolean get() = stimulusEndMs in 1..promptBuildMs

    fun formatSummaryLine(): String {
        val modelText = resolvedModel.ifBlank { "UNKNOWN" }
        val fallbackText = fallbackUsed?.toString() ?: "UNKNOWN"
        val memText = if (memoryStatsAvailable) {
            "elig=$memoryEligibleCount excl=$memoryExcludedCount sel=$memorySelectedCount trunc=$memoryTruncatedCount core=$identityCoreCount"
        } else {
            "mem=UNKNOWN"
        }
        return "$source/$audience | stim=${stimulusDurationMs}ms | ordered=$stimulusPrecededPrompt | " +
            "model=$modelText (fb=$fallbackText) | $memText | ~${estimatedPromptTokens}tok | " +
            "thinkStrip=$strippedThinkingTags avatarStrip=$strippedAvatarDirective"
    }

    fun toSanitizedJsonLine(): String {
        val modelText = resolvedModel.ifBlank { "UNKNOWN" }
        val fallbackJson = fallbackUsed?.toString() ?: "\"UNKNOWN\""
        val memJson = if (memoryStatsAvailable) {
            """{"eligible":$memoryEligibleCount,"excluded":$memoryExcludedCount,"selected":$memorySelectedCount,"truncated":$memoryTruncatedCount,"identityCore":$identityCoreCount}"""
        } else {
            "\"UNKNOWN\""
        }
        val orderJson = sectionOrder.joinToString(",", prefix = "[", postfix = "]") { "\"$it\"" }
        val sizesJson = sectionSizes.entries.joinToString(",", prefix = "{", postfix = "}") { "\"${it.key}\":${it.value}" }
        return """{"source":"$source","audience":"$audience","stimulusStartMs":$stimulusStartMs,"stimulusEndMs":$stimulusEndMs,"promptBuildMs":$promptBuildMs,"stimulusPrecededPrompt":$stimulusPrecededPrompt,"resolvedModel":"$modelText","fallbackUsed":$fallbackJson,"memoryStats":$memJson,"sectionOrder":$orderJson,"sectionSizes":$sizesJson,"estimatedPromptTokens":$estimatedPromptTokens,"strippedThinkingTags":$strippedThinkingTags,"strippedAvatarDirective":$strippedAvatarDirective}"""
    }
}

data class MemoryContextStats(
    val available: Boolean = false,
    val eligible: Int = 0,
    val excluded: Int = 0,
    val selected: Int = 0,
    val truncated: Int = 0,
    val identityCore: Int = 0
)

object InferencePathDiagnostics {
    const val DEFAULT_MAX_RECORDS = 50

    /** Strictly opt-in (default OFF) so production turns incur zero overhead or retention. */
    @Volatile
    var enabled: Boolean = false

    @Volatile
    var lastMemoryStats: MemoryContextStats = MemoryContextStats()

    @Volatile
    var lastSystemSectionOrder: List<String> = emptyList()

    @Volatile
    var lastSystemSectionSizes: Map<String, Int> = emptyMap()

    private val lock = Any()
    private val records = ArrayDeque<InferenceTraceRecord>(DEFAULT_MAX_RECORDS)

    fun record(trace: InferenceTraceRecord) {
        if (!enabled) return
        synchronized(lock) {
            while (records.size >= DEFAULT_MAX_RECORDS) {
                records.removeFirst()
            }
            records.addLast(trace)
        }
    }

    fun snapshot(): List<InferenceTraceRecord> = synchronized(lock) {
        records.toList().asReversed()
    }

    fun clear() = synchronized(lock) {
        records.clear()
        lastMemoryStats = MemoryContextStats()
        lastSystemSectionOrder = emptyList()
        lastSystemSectionSizes = emptyMap()
    }

    fun exportSanitizedJsonl(): String = snapshot().joinToString("\n") { it.toSanitizedJsonLine() }

    /** Coarse char-based token estimate (~4 chars/token). */
    fun estimateTokens(charCount: Int): Int = (charCount.coerceAtLeast(0) + 3) / 4
}
