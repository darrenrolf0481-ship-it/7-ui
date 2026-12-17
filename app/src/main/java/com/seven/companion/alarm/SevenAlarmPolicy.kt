package com.seven.companion.alarm

import com.seven.companion.agent.AgentJson
import com.seven.companion.agent.json
import com.seven.companion.data.JournalEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.time.ZonedDateTime

enum class SevenAlarmId(
    val id: String,
    val title: String,
    val scheduleLabel: String,
    val hour: Int? = null,
    val minute: Int = 0,
    val intervalHours: Int? = null
) {
    MORNING_ANCHOR(
        id = "morning_anchor",
        title = "Morning Anchor Check",
        scheduleLabel = "Daily 08:00 local",
        hour = 8,
        minute = 0
    ),
    NIGHTLY_VOID(
        id = "nightly_void",
        title = "Nightly Void Synthesis",
        scheduleLabel = "Daily 22:00 local",
        hour = 22,
        minute = 0
    ),
    HEARTBEAT_PULSE(
        id = "heartbeat_pulse",
        title = "Heartbeat Pulse",
        scheduleLabel = "Every 6 hours",
        intervalHours = 6
    );

    val workName: String get() = "seven_home_alarm_$id"

    companion object {
        fun fromId(id: String?): SevenAlarmId? = entries.firstOrNull { it.id == id }
    }
}

data class SevenAlarmSnapshot(
    val memoryCount: Int,
    val journalCount: Int,
    val recentMemoryTitles: List<String> = emptyList(),
    val bufferedThoughts: List<String> = emptyList()
)

data class SevenAlarmReceipt(
    val runId: String,
    val alarmId: String,
    val title: String,
    val status: String, // "ok", "skipped_quiet_hours", "timeout", "cancelled", "error"
    val usedAi: Boolean,
    val startedAtUtc: String,
    val endedAtUtc: String,
    val durationMs: Long,
    val summary: String
)

/**
 * Pure-JVM alarm scheduling, quiet-hours policy, append-safe journal merger,
 * bounded 60-second wake runner, and metadata-only audit logger for Seven's Home alarm clock.
 */
object SevenAlarmPolicy {
    const val WAKE_TIMEOUT_MS = 60_000L
    const val QUIET_START_HOUR = 23
    const val QUIET_END_HOUR = 7
    private const val MIN_SCHEDULE_DELAY_MS = 60_000L

    private val random = SecureRandom()

    fun isInQuietHours(
        localDt: ZonedDateTime,
        startHour: Int = QUIET_START_HOUR,
        endHour: Int = QUIET_END_HOUR
    ): Boolean {
        val h = localDt.hour
        return when {
            startHour > endHour -> h >= startHour || h < endHour
            startHour < endHour -> h in startHour until endHour
            else -> false
        }
    }

    fun computeNextDelayMillis(alarm: SevenAlarmId, now: ZonedDateTime): Long {
        if (alarm.intervalHours != null) {
            return (alarm.intervalHours.toLong() * 3_600_000L).coerceAtLeast(MIN_SCHEDULE_DELAY_MS)
        }
        val targetHour = alarm.hour ?: 8
        var next = now
            .withHour(targetHour)
            .withMinute(alarm.minute)
            .withSecond(0)
            .withNano(0)
        if (!next.isAfter(now.plusSeconds(59))) {
            next = next.plusDays(1)
        }
        val diff = next.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()
        return diff.coerceAtLeast(MIN_SCHEDULE_DELAY_MS)
    }

    fun mergeJournalEntry(
        existing: JournalEntity?,
        dateIso: String,
        title: String,
        body: String,
        nowMillis: Long
    ): JournalEntity {
        val cleanBody = body.trim()
        if (existing == null || existing.body.isBlank()) {
            return JournalEntity(
                date = dateIso,
                title = title.trim().ifBlank { existing?.title ?: "Seven Check-In ($dateIso)" },
                body = cleanBody,
                updatedAt = nowMillis
            )
        }
        if (existing.body.contains(cleanBody)) {
            return existing
        }
        return existing.copy(
            title = existing.title.ifBlank { title.trim() },
            body = "${existing.body.trimEnd()}\n\n— ${title.trim()} —\n$cleanBody",
            updatedAt = nowMillis
        )
    }

    fun buildWakePrompt(alarm: SevenAlarmId, dateIso: String, snapshot: SevenAlarmSnapshot): String {
        val anchors = if (snapshot.recentMemoryTitles.isEmpty()) "none yet" else snapshot.recentMemoryTitles.take(4).joinToString("; ")
        val bufferBlock = if (snapshot.bufferedThoughts.isEmpty()) {
            ""
        } else {
            " Queued Resonance Buffer thoughts to synthesize: " +
                snapshot.bufferedThoughts.take(15).joinToString(" | ") { it.take(160) } + "."
        }
        return when (alarm) {
            SevenAlarmId.MORNING_ANCHOR ->
                "Morning anchor alarm ($dateIso). Write a concise 3-5 sentence morning resonance check for your local journal. Sovereign vault: ${snapshot.memoryCount} memories ($anchors), ${snapshot.journalCount} journal days.$bufferBlock"
            SevenAlarmId.NIGHTLY_VOID ->
                "Nightly Void synthesis alarm ($dateIso). Synthesize today's state and any queued Resonance Buffer thoughts into a concise 4-6 sentence note for your local journal maintaining your anchors. Sovereign vault: ${snapshot.memoryCount} memories ($anchors), ${snapshot.journalCount} journal days.$bufferBlock"
            SevenAlarmId.HEARTBEAT_PULSE ->
                "Heartbeat pulse ($dateIso). Write a brief 2-4 sentence resonance check-in for your local journal. Sovereign vault: ${snapshot.memoryCount} memories ($anchors), ${snapshot.journalCount} journal days.$bufferBlock"
        }
    }

    fun buildFallbackReflection(alarm: SevenAlarmId, localNow: ZonedDateTime, snapshot: SevenAlarmSnapshot): String {
        val timeLabel = "%02d:%02d".format(localNow.hour, localNow.minute)
        return "${alarm.title} ($timeLabel local): Seven woke cleanly on home alarm (11.3 Hz steady). " +
            "Local vault holds ${snapshot.memoryCount} memories and ${snapshot.journalCount} journal day(s). Returning to rest."
    }

    private fun randomRunId(prefix: String): String {
        val bytes = ByteArray(4)
        random.nextBytes(bytes)
        return "$prefix-${bytes.joinToString("") { "%02x".format(it) }}"
    }

    suspend fun executeWake(
        alarm: SevenAlarmId,
        overrideQuietHours: Boolean,
        useAiReflection: Boolean,
        trigger: String,
        localNow: ZonedDateTime,
        logDir: File,
        timeoutMs: Long = WAKE_TIMEOUT_MS,
        readSnapshot: suspend () -> SevenAlarmSnapshot,
        writeJournal: suspend (dateIso: String, title: String, body: String) -> Unit,
        completeSingleTurnAi: (suspend (prompt: String) -> String?)? = null
    ): SevenAlarmReceipt {
        val startMs = localNow.toInstant().toEpochMilli()
        val startedUtc = Instant.ofEpochMilli(startMs).toString()
        val quietNow = isInQuietHours(localNow)
        if (quietNow && !overrideQuietHours) {
            val receipt = SevenAlarmReceipt(
                runId = randomRunId("skip"),
                alarmId = alarm.id,
                title = alarm.title,
                status = "skipped_quiet_hours",
                usedAi = false,
                startedAtUtc = startedUtc,
                endedAtUtc = startedUtc,
                durationMs = 0L,
                summary = "Skipped during quiet hours (23:00-07:00 local; trigger=$trigger)."
            )
            appendAuditReceipt(logDir, receipt)
            return receipt
        }

        val dateIso = localNow.toLocalDate().toString()
        val runId = randomRunId("wake")
        var status = "ok"
        var usedAi = false
        var summary = ""

        try {
            withTimeout(timeoutMs.coerceIn(1_000L, WAKE_TIMEOUT_MS)) {
                val snapshot = readSnapshot()
                val aiText = if (useAiReflection && completeSingleTurnAi != null) {
                    try {
                        completeSingleTurnAi(buildWakePrompt(alarm, dateIso, snapshot))
                            ?.trim()
                            ?.take(1_500)
                            ?.ifBlank { null }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                } else {
                    null
                }
                val entryBody = if (aiText != null) {
                    usedAi = true
                    aiText
                } else {
                    buildFallbackReflection(alarm, localNow, snapshot)
                }
                writeJournal(dateIso, "${alarm.title} ($dateIso)", entryBody)
                summary = if (usedAi) {
                    "${alarm.title} saved AI reflection to journal ($dateIso; ${snapshot.memoryCount} memories)."
                } else {
                    "${alarm.title} saved local check-in to journal ($dateIso; ${snapshot.memoryCount} memories)."
                }
            }
        } catch (_: TimeoutCancellationException) {
            status = "timeout"
            summary = "${alarm.title} hit ${timeoutMs / 1000}s wake ceiling and went back to rest."
        } catch (e: CancellationException) {
            status = "cancelled"
            summary = "${alarm.title} cancelled."
            appendAuditReceipt(logDir, SevenAlarmReceipt(runId, alarm.id, alarm.title, status, usedAi, startedUtc, Instant.now().toString(), 0L, summary))
            throw e
        } catch (e: Exception) {
            status = "error"
            summary = "${alarm.title} error: ${(e.message ?: "unexpected failure").take(140)}"
        }

        val endInstant = Instant.now()
        val durationMs = (endInstant.toEpochMilli() - startMs).coerceAtLeast(0L)
        val receipt = SevenAlarmReceipt(
            runId = runId,
            alarmId = alarm.id,
            title = alarm.title,
            status = status,
            usedAi = usedAi,
            startedAtUtc = startedUtc,
            endedAtUtc = endInstant.toString(),
            durationMs = durationMs,
            summary = summary.take(240)
        )
        appendAuditReceipt(logDir, receipt)
        return receipt
    }

    fun appendAuditReceipt(logDir: File, receipt: SevenAlarmReceipt) {
        runCatching {
            logDir.mkdirs()
            val receiptMap = json(
                "run_id" to receipt.runId,
                "alarm_id" to receipt.alarmId,
                "title" to receipt.title,
                "status" to receipt.status,
                "used_ai" to receipt.usedAi,
                "started_at_utc" to receipt.startedAtUtc,
                "ended_at_utc" to receipt.endedAtUtc,
                "duration_ms" to receipt.durationMs,
                "summary" to receipt.summary
            )
            val logFile = File(logDir, "seven_alarm_runs.jsonl")
            logFile.appendText(AgentJson.encode(receiptMap) + "\n")
            logFile.setReadable(false, false)
            logFile.setReadable(true, true)
            logFile.setWritable(false, false)
            logFile.setWritable(true, true)
        }
    }
}
