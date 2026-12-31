package com.seven.companion.discord

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Strictly counts-only, metadata-only diagnostic event for Discord conversation continuity.
 * Never stores conversation contents, titles, bodies, usernames, or full IDs.
 */
data class ContinuityDiagnosticEvent(
    val timestampMs: Long,
    val stage: String,
    val status: String,
    val channelTag: String = "-",
    val speakerTag: String = "-",
    val detail: String = ""
) {
    fun formattedTimeUtc(): String = TIME_FMT.format(Instant.ofEpochMilli(timestampMs))

    companion object {
        private val TIME_FMT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC)

        fun maskId(raw: String?, isDm: Boolean = false): String {
            if (isDm) return "DM"
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return "-"
            return if (trimmed.length <= 4) "…$trimmed" else "…${trimmed.takeLast(4)}"
        }
    }
}

object DiscordContinuityDiagnostics {
    private const val MAX_EVENTS = 80

    private val _events = MutableStateFlow<List<ContinuityDiagnosticEvent>>(emptyList())
    val events: StateFlow<List<ContinuityDiagnosticEvent>> = _events.asStateFlow()

    @Volatile
    var lastHistoryLoadStatus: String = "not_loaded"
        private set

    fun record(
        stage: String,
        status: String,
        channelId: String? = null,
        speakerId: String? = null,
        isDm: Boolean = false,
        detail: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ) {
        if (stage == "HISTORY_LOAD") {
            lastHistoryLoadStatus = if (detail.isNotBlank()) "$status ($detail)" else status
        }
        val event = ContinuityDiagnosticEvent(
            timestampMs = timestampMs,
            stage = stage,
            status = status,
            channelTag = ContinuityDiagnosticEvent.maskId(channelId, isDm = isDm),
            speakerTag = ContinuityDiagnosticEvent.maskId(speakerId),
            detail = detail.take(100)
        )
        synchronized(this) {
            _events.value = (listOf(event) + _events.value).take(MAX_EVENTS)
        }
    }

    fun clear() {
        synchronized(this) {
            _events.value = emptyList()
        }
    }

    /**
     * Explains why [TranscriptPolicy.scope] returned null without exposing contents or raw IDs.
     */
    fun diagnoseScopeReason(
        channel: String,
        speaker: String,
        owner: Boolean,
        peer: Boolean,
        dm: Boolean,
        webhook: Boolean,
        thread: Boolean,
        privateChannel: Boolean,
        memoryEnabled: Boolean,
        core: String,
        partner: String,
        guests: String
    ): String = when {
        !memoryEnabled -> "memory_disabled"
        privateChannel -> "private_channel_jason"
        dm -> "dm_not_scoped"
        webhook -> "webhook_blocked"
        thread -> "thread_blocked"
        !TranscriptPolicy.id(channel) || !TranscriptPolicy.id(speaker) -> "invalid_ids"
        channel == core && !TranscriptPolicy.id(partner) -> "missing_partner_id"
        channel == core && (owner || (peer && speaker == partner)) -> "resolved_core"
        channel == core -> "core_sender_not_allowed"
        !owner && !peer && guests.lines().any { it.trim() == "$channel:$speaker" } -> "resolved_guest"
        !owner && !peer -> "missing_guest_rule"
        else -> "owner_or_peer_outside_core"
    }
}
