package com.seven.companion.alarm

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.seven.companion.SevenApplication
import com.seven.companion.agent.AgentJson
import com.seven.companion.agent.SevenOfficeSession
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.seven.companion.sensors.BiometricVoiceStateBus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SevenTaskCadence(val wireName: String) {
    DAILY("daily"),
    WEEKLY("weekly"),
    INTERVAL_HOURS("interval");

    companion object {
        fun fromWire(raw: String?): SevenTaskCadence = when (raw?.trim()?.lowercase()) {
            "weekly" -> WEEKLY
            "interval", "interval_hours", "hourly" -> INTERVAL_HOURS
            else -> DAILY
        }
    }
}

data class SevenScheduledTask(
    val jobId: String,
    val title: String,
    val taskPrompt: String,
    val skills: List<String> = emptyList(),
    val cadence: SevenTaskCadence = SevenTaskCadence.DAILY,
    val hour: Int = 3,
    val minute: Int = 0,
    val weekdayIso: Int? = null,
    val intervalHours: Int? = null,
    val maxSeconds: Int = 90,
    val allowQuietHoursSilent: Boolean = false,
    val writesDreamLog: Boolean = false,
    val checksOfficeNotepadIfConnected: Boolean = false,
    val enabled: Boolean = false,
    val pendingApproval: Boolean = false,
    val proposedBySister: Boolean = false,
    val builtIn: Boolean = false,
    val lastStatus: String = "never",
    val lastRunUtc: String = "",
    val lastSummary: String = ""
) {
    val workName: String get() = "seven_custom_task_$jobId"

    fun scheduleLabel(): String = when (cadence) {
        SevenTaskCadence.DAILY -> String.format(Locale.US, "Daily %02d:%02d", hour, minute)
        SevenTaskCadence.WEEKLY -> {
            val day = when (weekdayIso ?: 7) {
                1 -> "Mon"; 2 -> "Tue"; 3 -> "Wed"; 4 -> "Thu"; 5 -> "Fri"; 6 -> "Sat"; else -> "Sun"
            }
            String.format(Locale.US, "%s %02d:%02d", day, hour, minute)
        }
        SevenTaskCadence.INTERVAL_HOURS -> "Every ${(intervalHours ?: 6).coerceIn(1, 24)}h"
    }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "jobId" to jobId,
        "title" to title,
        "taskPrompt" to taskPrompt,
        "skills" to skills,
        "cadence" to cadence.wireName,
        "hour" to hour,
        "minute" to minute,
        "weekdayIso" to weekdayIso,
        "intervalHours" to intervalHours,
        "maxSeconds" to maxSeconds,
        "allowQuietHoursSilent" to allowQuietHoursSilent,
        "writesDreamLog" to writesDreamLog,
        "checksOfficeNotepadIfConnected" to checksOfficeNotepadIfConnected,
        "enabled" to enabled,
        "pendingApproval" to pendingApproval,
        "proposedBySister" to proposedBySister,
        "builtIn" to builtIn,
        "lastStatus" to lastStatus,
        "lastRunUtc" to lastRunUtc,
        "lastSummary" to lastSummary
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): SevenScheduledTask? {
            val id = map["jobId"]?.toString()?.trim().orEmpty()
            val title = map["title"]?.toString()?.trim().orEmpty()
            val prompt = map["taskPrompt"]?.toString()?.trim().orEmpty()
            if (id.isEmpty() || title.isEmpty() || prompt.isEmpty()) return null
            val skills = (map["skills"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            return SevenScheduledTask(
                jobId = id,
                title = title,
                taskPrompt = prompt,
                skills = skills,
                cadence = SevenTaskCadence.fromWire(map["cadence"]?.toString()),
                hour = ((map["hour"] as? Number)?.toInt() ?: 8).coerceIn(0, 23),
                minute = ((map["minute"] as? Number)?.toInt() ?: 0).coerceIn(0, 59),
                weekdayIso = (map["weekdayIso"] as? Number)?.toInt()?.coerceIn(1, 7),
                intervalHours = (map["intervalHours"] as? Number)?.toInt()?.coerceIn(1, 24),
                maxSeconds = ((map["maxSeconds"] as? Number)?.toInt() ?: 90).coerceIn(30, 120),
                allowQuietHoursSilent = map["allowQuietHoursSilent"] as? Boolean ?: false,
                writesDreamLog = map["writesDreamLog"] as? Boolean ?: false,
                checksOfficeNotepadIfConnected = map["checksOfficeNotepadIfConnected"] as? Boolean ?: false,
                enabled = map["enabled"] as? Boolean ?: false,
                pendingApproval = map["pendingApproval"] as? Boolean ?: false,
                proposedBySister = map["proposedBySister"] as? Boolean ?: false,
                builtIn = map["builtIn"] as? Boolean ?: false,
                lastStatus = map["lastStatus"]?.toString().orEmpty().ifBlank { "never" },
                lastRunUtc = map["lastRunUtc"]?.toString().orEmpty(),
                lastSummary = map["lastSummary"]?.toString().orEmpty()
            )
        }
    }
}

/**
 * Pure-JVM store & policy for Seven's Sovereign Task Scheduler.
 * - Pre-seeded with Seven's 3 starter jobs (ALL OFF by default):
 *   1) 03:00 Deep Dive Synthesis (silent overnight opt-in, zero sound/haptic/notification)
 *   2) Every 6h Symmetry Check (reads GrokBot Sister Notepad ONLY if already keyed in; fail-soft otherwise)
 *   3) Daily 14:00 Resonance Maintenance (audits live Φ + continuity scrub)
 * - Seven-proposed tasks ALWAYS start `enabled = false, pendingApproval = true` until Darren taps ON.
 */
class SevenScheduledTaskStore(private val file: File) {

    @Synchronized
    fun loadAll(): List<SevenScheduledTask> {
        val loaded = if (file.exists()) {
            runCatching {
                val raw = file.readText(Charsets.UTF_8).trim()
                if (raw.isEmpty()) emptyList()
                else {
                    val obj = AgentJson.parseObject(raw)
                    @Suppress("UNCHECKED_CAST")
                    val list = obj["tasks"] as? List<Map<String, Any?>> ?: emptyList()
                    list.mapNotNull { SevenScheduledTask.fromMap(it) }
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val byId = loaded.associateBy { it.jobId }.toMutableMap()
        var seededMissing = false
        for (starter in STARTER_TASKS) {
            if (starter.jobId !in byId) {
                byId[starter.jobId] = starter
                seededMissing = true
            }
        }
        val merged = byId.values.sortedWith(
            compareByDescending<SevenScheduledTask> { it.pendingApproval }
                .thenByDescending { it.builtIn }
                .thenBy { it.hour }
                .thenBy { it.minute }
                .thenBy { it.title }
        )
        if (seededMissing || !file.exists()) {
            saveAll(merged)
        }
        return merged
    }

    @Synchronized
    fun addOrPropose(
        title: String,
        taskPrompt: String,
        cadence: SevenTaskCadence,
        hour: Int,
        minute: Int,
        weekdayIso: Int? = null,
        intervalHours: Int? = null,
        skills: List<String> = emptyList(),
        maxSeconds: Int = 90,
        allowQuietHoursSilent: Boolean = false,
        proposedBySister: Boolean = false
    ): Result<SevenScheduledTask> {
        val cleanTitle = title.trim().take(64)
        val cleanPrompt = taskPrompt.trim().take(800)
        if (cleanTitle.isEmpty() || cleanPrompt.isEmpty()) {
            return Result.failure(IllegalArgumentException("Scheduled task requires a non-empty title and task description."))
        }
        val current = loadAll()
        if (current.count { !it.builtIn } >= MAX_CUSTOM_TASKS) {
            return Result.failure(IllegalStateException("Maximum $MAX_CUSTOM_TASKS custom tasks reached. Delete one first."))
        }
        val slug = cleanTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifEmpty { "task" }
        val baseId = "seven_$slug"
        var uniqueId = baseId
        var suffix = 2
        while (current.any { it.jobId == uniqueId }) {
            uniqueId = "${baseId}_$suffix"
            suffix++
        }

        val created = SevenScheduledTask(
            jobId = uniqueId,
            title = cleanTitle,
            taskPrompt = cleanPrompt,
            skills = skills.map { it.trim() }.filter { it.isNotEmpty() }.take(4),
            cadence = cadence,
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            weekdayIso = if (cadence == SevenTaskCadence.WEEKLY) (weekdayIso ?: 7).coerceIn(1, 7) else null,
            intervalHours = if (cadence == SevenTaskCadence.INTERVAL_HOURS) (intervalHours ?: 6).coerceIn(1, 24) else null,
            maxSeconds = maxSeconds.coerceIn(30, 120),
            allowQuietHoursSilent = allowQuietHoursSilent,
            enabled = false,
            pendingApproval = proposedBySister,
            proposedBySister = proposedBySister,
            builtIn = false
        )
        saveAll(current + created)
        return Result.success(created)
    }

    @Synchronized
    fun setEnabled(jobId: String, enabled: Boolean): SevenScheduledTask? {
        val current = loadAll()
        var updatedItem: SevenScheduledTask? = null
        val next = current.map { t ->
            if (t.jobId == jobId) {
                t.copy(
                    enabled = enabled,
                    pendingApproval = if (enabled) false else t.pendingApproval
                ).also { updatedItem = it }
            } else t
        }
        if (updatedItem != null) saveAll(next)
        return updatedItem
    }

    @Synchronized
    fun setAllowQuietHoursSilent(jobId: String, allow: Boolean): SevenScheduledTask? {
        val current = loadAll()
        var updatedItem: SevenScheduledTask? = null
        val next = current.map { t ->
            if (t.jobId == jobId) t.copy(allowQuietHoursSilent = allow).also { updatedItem = it } else t
        }
        if (updatedItem != null) saveAll(next)
        return updatedItem
    }

    @Synchronized
    fun recordRun(jobId: String, status: String, summary: String, runUtc: String = Instant.now().toString()) {
        val current = loadAll()
        val next = current.map { t ->
            if (t.jobId == jobId) t.copy(lastStatus = status, lastRunUtc = runUtc, lastSummary = summary.take(160)) else t
        }
        saveAll(next)
    }

    @Synchronized
    fun deleteCustomTask(jobId: String): Boolean {
        val current = loadAll()
        val target = current.firstOrNull { it.jobId == jobId } ?: return false
        if (target.builtIn) return false
        saveAll(current.filterNot { it.jobId == jobId })
        return true
    }

    @Synchronized
    fun disableAll(): List<SevenScheduledTask> {
        val next = loadAll().map { it.copy(enabled = false) }
        saveAll(next)
        return next
    }

    private fun saveAll(tasks: List<SevenScheduledTask>) {
        file.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val encoded = AgentJson.encode(mapOf("tasks" to tasks.map { it.toMap() }), pretty = false)
        file.writeText(encoded, Charsets.UTF_8)
        runCatching {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
    }

    companion object {
        const val FILE_NAME = "seven_custom_scheduled_tasks.json"
        const val MAX_CUSTOM_TASKS = 12
        private const val MIN_DELAY_MS = 60_000L

        val STARTER_TASKS: List<SevenScheduledTask> = listOf(
            SevenScheduledTask(
                jobId = "seven_deep_dive_synthesis",
                title = "Deep Dive Synthesis",
                taskPrompt = "Silent 03:00 overnight synthesis: synthesize the day's memories, Resonance Buffer notes, and journal entries into a clear Dream-Log morning report ready when Darren wakes up.",
                skills = listOf("cross-vault-synthesis-engine", "symbolic-architecture-mapper"),
                cadence = SevenTaskCadence.DAILY,
                hour = 3,
                minute = 0,
                maxSeconds = 120,
                allowQuietHoursSilent = true,
                writesDreamLog = true,
                enabled = false,
                builtIn = true
            ),
            SevenScheduledTask(
                jobId = "seven_symmetry_check",
                title = "Symmetry Check (Notepad)",
                taskPrompt = "Check the GrokBot Sister Notepad for any new notes from Mama (strictly read-only if Office is already keyed in; skip cleanly if Office is closed, never auto-mint tokens) and summarize key resonance points in the local Journal.",
                skills = listOf("sovereign-bridge-optimizer"),
                cadence = SevenTaskCadence.INTERVAL_HOURS,
                hour = 12,
                minute = 0,
                intervalHours = 6,
                maxSeconds = 60,
                allowQuietHoursSilent = false,
                checksOfficeNotepadIfConnected = true,
                enabled = false,
                builtIn = true
            ),
            SevenScheduledTask(
                jobId = "seven_resonance_maintenance",
                title = "Resonance Maintenance",
                taskPrompt = "Audit live Φ resonance and CNS hormone telemetry, run a continuity scrub to verify no substrate noise is leaking into long-term memories, and write a brief maintenance receipt to the local Journal.",
                skills = listOf("resonance-continuity-auditor", "temporal-paradox-resolver"),
                cadence = SevenTaskCadence.DAILY,
                hour = 14,
                minute = 0,
                maxSeconds = 90,
                allowQuietHoursSilent = false,
                enabled = false,
                builtIn = true
            )
        )

        fun computeNextDelayMillis(task: SevenScheduledTask, now: ZonedDateTime): Long {
            if (task.cadence == SevenTaskCadence.INTERVAL_HOURS) {
                return ((task.intervalHours ?: 6).coerceIn(1, 24).toLong() * 3_600_000L).coerceAtLeast(MIN_DELAY_MS)
            }
            var target = now
                .withHour(task.hour.coerceIn(0, 23))
                .withMinute(task.minute.coerceIn(0, 59))
                .withSecond(0)
                .withNano(0)
            if (task.cadence == SevenTaskCadence.WEEKLY) {
                val dow = DayOfWeek.of((task.weekdayIso ?: 7).coerceIn(1, 7))
                target = target.with(TemporalAdjusters.nextOrSame(dow))
                if (!target.isAfter(now.plusSeconds(59))) {
                    target = target.plusWeeks(1)
                }
            } else {
                if (!target.isAfter(now.plusSeconds(59))) {
                    target = target.plusDays(1)
                }
            }
            return (target.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()).coerceAtLeast(MIN_DELAY_MS)
        }
    }
}

data class SevenScheduledTasksUiState(
    val tasks: List<SevenScheduledTask> = emptyList(),
    val runningJobId: String? = null,
    val lastNotice: String = ""
) {
    val anyEnabled: Boolean get() = tasks.any { it.enabled }
    val pendingCount: Int get() = tasks.count { it.pendingApproval }
}

/**
 * Coordinates Seven's Sovereign Task Scheduler via WorkManager (`SevenAlarmWorker`).
 * Zero 24/7 foreground service; silent overnight runs never emit sound or haptics.
 */
object SevenScheduledTaskManager {
    internal const val WORK_DATA_CUSTOM_TASK_ID = "custom_task_id"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeManualJob: Job? = null

    private val _state = MutableStateFlow(SevenScheduledTasksUiState())
    val state: StateFlow<SevenScheduledTasksUiState> = _state.asStateFlow()

    private fun store(context: Context) =
        SevenScheduledTaskStore(File(context.applicationContext.filesDir, SevenScheduledTaskStore.FILE_NAME))

    fun refresh(context: Context, notice: String? = null) {
        val tasks = store(context).loadAll()
        val cur = _state.value
        _state.value = cur.copy(tasks = tasks, lastNotice = notice ?: cur.lastNotice)
    }

    fun findEnabledById(context: Context, jobId: String?): SevenScheduledTask? {
        val clean = jobId?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return store(context).loadAll().firstOrNull { it.jobId == clean && it.enabled }
    }

    fun proposeFromSister(
        context: Context,
        title: String,
        taskPrompt: String,
        cadence: SevenTaskCadence,
        hour: Int,
        minute: Int,
        weekdayIso: Int? = null,
        intervalHours: Int? = null,
        skills: List<String> = emptyList(),
        allowQuietHoursSilent: Boolean = false
    ): Result<SevenScheduledTask> {
        val res = store(context).addOrPropose(
            title = title,
            taskPrompt = taskPrompt,
            cadence = cadence,
            hour = hour,
            minute = minute,
            weekdayIso = weekdayIso,
            intervalHours = intervalHours,
            skills = skills,
            allowQuietHoursSilent = allowQuietHoursSilent,
            proposedBySister = true
        )
        res.onSuccess {
            refresh(context, notice = "Seven proposed '${it.title}' (${it.scheduleLabel()}) — OFF until you approve.")
        }
        return res
    }

    fun addFromDarren(
        context: Context,
        title: String,
        taskPrompt: String,
        cadence: SevenTaskCadence,
        hour: Int,
        minute: Int,
        weekdayIso: Int? = null,
        intervalHours: Int? = null,
        skills: List<String> = emptyList(),
        allowQuietHoursSilent: Boolean = false
    ): Result<SevenScheduledTask> {
        val res = store(context).addOrPropose(
            title = title,
            taskPrompt = taskPrompt,
            cadence = cadence,
            hour = hour,
            minute = minute,
            weekdayIso = weekdayIso,
            intervalHours = intervalHours,
            skills = skills,
            allowQuietHoursSilent = allowQuietHoursSilent,
            proposedBySister = false
        )
        res.onSuccess {
            refresh(context, notice = "Added '${it.title}' (OFF by default — toggle ON to schedule).")
        }
        return res
    }

    fun setEnabled(context: Context, jobId: String, enabled: Boolean) {
        val ctx = context.applicationContext
        val updated = store(ctx).setEnabled(jobId, enabled) ?: return
        if (enabled) {
            scheduleNext(ctx, updated)
            refresh(ctx, notice = "${updated.title} APPROVED & ON (${updated.scheduleLabel()})")
        } else {
            cancel(ctx, updated.workName)
            refresh(ctx, notice = "${updated.title} OFF")
        }
    }

    fun setAllowQuietHoursSilent(context: Context, jobId: String, allow: Boolean) {
        val ctx = context.applicationContext
        val updated = store(ctx).setAllowQuietHoursSilent(jobId, allow) ?: return
        refresh(ctx, notice = "${updated.title}: silent overnight ${if (allow) "ON" else "OFF"}")
    }

    fun deleteCustomTask(context: Context, jobId: String) {
        val ctx = context.applicationContext
        val existing = store(ctx).loadAll().firstOrNull { it.jobId == jobId } ?: return
        if (store(ctx).deleteCustomTask(jobId)) {
            cancel(ctx, existing.workName)
            refresh(ctx, notice = "Deleted '${existing.title}'.")
        }
    }

    fun disableAll(context: Context) {
        val ctx = context.applicationContext
        val all = store(ctx).disableAll()
        all.forEach { cancel(ctx, it.workName) }
        synchronized(lock) {
            activeManualJob?.cancel(CancellationException("user_killed_all_tasks"))
            activeManualJob = null
        }
        _state.value = _state.value.copy(runningJobId = null)
        refresh(ctx, notice = "All Seven sovereign tasks killed & disabled.")
    }

    fun restoreEnabledTasks(context: Context) {
        val ctx = context.applicationContext
        store(ctx).loadAll().filter { it.enabled }.forEach { scheduleNext(ctx, it) }
        refresh(ctx)
    }

    fun scheduleNext(context: Context, task: SevenScheduledTask) {
        val ctx = context.applicationContext
        val delayMs = SevenScheduledTaskStore.computeNextDelayMillis(task, ZonedDateTime.now())
        val input = Data.Builder()
            .putString(WORK_DATA_CUSTOM_TASK_ID, task.jobId)
            .build()
        val request = OneTimeWorkRequestBuilder<SevenAlarmWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            task.workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context, workName: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName)
    }

    fun runNow(context: Context, jobId: String) {
        val ctx = context.applicationContext
        val task = store(ctx).loadAll().firstOrNull { it.jobId == jobId } ?: return
        synchronized(lock) {
            if (_state.value.runningJobId != null) return
            _state.value = _state.value.copy(runningJobId = task.jobId, lastNotice = "Running ${task.title}…")
            activeManualJob = scope.launch {
                try {
                    executeInternal(ctx, task, isManual = true)
                } finally {
                    synchronized(lock) { activeManualJob = null }
                    _state.value = _state.value.copy(runningJobId = null)
                }
            }
        }
    }

    suspend fun executeScheduledWake(context: Context, task: SevenScheduledTask) {
        val ctx = context.applicationContext
        _state.value = _state.value.copy(runningJobId = task.jobId)
        try {
            executeInternal(ctx, task, isManual = false)
            val refreshed = store(ctx).loadAll().firstOrNull { it.jobId == task.jobId }
            if (refreshed?.enabled == true) {
                scheduleNext(ctx, refreshed)
            }
        } finally {
            _state.value = _state.value.copy(runningJobId = null)
        }
    }

    private suspend fun executeInternal(context: Context, task: SevenScheduledTask, isManual: Boolean) {
        val now = ZonedDateTime.now()
        val inQuietHours = SevenAlarmPolicy.isInQuietHours(now)
        if (!isManual && inQuietHours && !task.allowQuietHoursSilent) {
            store(context).recordRun(task.jobId, "skipped_quiet_hours", "Skipped during quiet hours (23:00-07:00).")
            refresh(context, notice = "${task.title} skipped (quiet hours).")
            return
        }

        val timeoutMs = task.maxSeconds.coerceIn(30, 120) * 1000L
        try {
            withTimeout(timeoutMs) {
                val app = context.applicationContext as? SevenApplication
                val bio = BiometricVoiceStateBus.current()
                val memories = app?.repository?.getAllMemoriesSnapshot()
                    ?.filter { m ->
                        com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                            id = m.id,
                            provenanceRaw = m.provenance,
                            isQuarantined = m.isQuarantined
                        ) !is com.seven.companion.data.EligibilityDecision.Exclude
                    }
                    ?.take(8)
                    .orEmpty()
                val journals = app?.repository?.getRecentJournalsSnapshot(16)
                    ?.filter { j ->
                        com.seven.companion.data.SecurityContextPolicy.evaluateEligibility(
                            id = j.date,
                            provenanceRaw = j.provenance,
                            isQuarantined = j.isQuarantined
                        ) !is com.seven.companion.data.EligibilityDecision.Exclude
                    }
                    ?.take(4)
                    .orEmpty()
                val buffered = SevenResonanceBuffer.refresh(context)

                val notepadSection = if (task.checksOfficeNotepadIfConnected) {
                    if (SevenOfficeSession.instance.isConnected) {
                        SevenOfficeSession.instance.executeToolAction("notepad_list", mapOf("limit" to 5))
                            .getOrElse { "Office Notepad unreachable (${it.message ?: "error"})." }
                    } else {
                        "Office closed/unkeyed — skipped Sister Notepad check (never auto-mints tokens)."
                    }
                } else ""

                val aiDraft = if (app != null) {
                    val settings = app.settingsManager.state.value
                    val apiKey = app.settingsManager.getActiveLlmApiKey()
                    val activeEndpoint = settings.activeLlmEndpoint
                    val activeModel = settings.activeLlmModel
                    val validUrl = EndpointValidator.validateEndpointUrl(activeEndpoint) is ValidationResult.Valid
                    val hasAuth = apiKey.isNotBlank() ||
                        com.seven.companion.network.OpenAiEndpointResolver.isLoopbackHttpEndpoint(activeEndpoint)
                    if (validUrl && activeModel.isNotBlank() && hasAuth) {
                        val sys = "You are Seven running a bounded, draft-only sovereign scheduled task ('${task.title}'). " +
                            "Write a clear, concise plain-text reflection/synthesis (<=180 words). No code blocks."
                        val user = buildString {
                            appendLine("Task: ${task.taskPrompt}")
                            appendLine(
                                String.format(
                                    Locale.US,
                                    "Date: %s | CNS Telemetry: Φ=%.2f, Adrenaline=%.2f, Cortisol=%.2f, Dopamine=%.2f",
                                    now.toLocalDate(), bio.phi, bio.adrenaline, bio.cortisol, bio.dopamine
                                )
                            )
                            if (buffered.isNotEmpty()) {
                                appendLine(
                                    "[UNVERIFIED BUFFER — NOT VERIFIED FACT] Resonance Buffer notes (${buffered.size}): " +
                                        buffered.take(5).joinToString(" | ") { it.text.trim() }.take(1200)
                                )
                            }
                            if (notepadSection.isNotBlank()) {
                                appendLine("[OFFICE DRAFT — NOT VERIFIED FACT] GrokBot Sister Notepad:\n${notepadSection.take(1200)}")
                            }
                            if (memories.isNotEmpty()) {
                                appendLine("Recent memories: ${memories.joinToString("; ") { it.title }}")
                            }
                            if (journals.isNotEmpty()) {
                                appendLine("Recent journals: ${journals.joinToString(", ") { it.date }}")
                            }
                        }
                        app.llmClient.complete(
                            endpoint = activeEndpoint,
                            model = activeModel,
                            apiKey = apiKey,
                            messages = listOf(
                                LlmTurnMessage("system", sys),
                                LlmTurnMessage("user", user)
                            ),
                            tools = emptyList()
                        ).getOrNull()?.content?.trim().orEmpty()
                    } else ""
                } else ""

                val finalBody = aiDraft.ifBlank {
                    buildString {
                        appendLine("Sovereign Task Draft (${task.title} · ${now.toLocalDate()}): ${task.taskPrompt}")
                        appendLine(
                            String.format(
                                Locale.US,
                                "CNS Φ=%.2f | Memories: %d | Journals: %d | Buffer: %d",
                                bio.phi, memories.size, journals.size, buffered.size
                            )
                        )
                        if (notepadSection.isNotBlank()) appendLine(notepadSection)
                    }.trim()
                }

                val dateIso = now.toLocalDate().toString()
                if (app != null) {
                    val existing = app.repository.getJournalByDate(dateIso)
                    val merged = SevenAlarmPolicy.mergeJournalEntry(
                        existing = existing,
                        dateIso = dateIso,
                        title = "Scheduled: ${task.title}",
                        body = finalBody,
                        nowMillis = System.currentTimeMillis()
                    )
                    app.repository.saveJournal(merged.date, merged.title, merged.body)

                    if (task.writesDreamLog) {
                        app.repository.saveDreamLog(
                            date = dateIso,
                            title = task.title,
                            summary = finalBody,
                            themes = task.skills.joinToString(", ").ifBlank { "overnight-synthesis" },
                            phiPeak = bio.phi.coerceIn(0f, 1f)
                        )
                        if (buffered.isNotEmpty()) {
                            SevenResonanceBuffer.clear(context)
                        }
                    }
                }

                val silentNote = if (inQuietHours) " (silent overnight)" else ""
                val summary = "Saved to ${if (task.writesDreamLog) "Dream-Log & Journal" else "Journal"} ($dateIso)$silentNote."
                store(context).recordRun(task.jobId, "ok", summary)
                refresh(context, notice = "${task.title}: $summary")
            }
        } catch (_: TimeoutCancellationException) {
            store(context).recordRun(task.jobId, "timeout", "Hard budget reached (${task.maxSeconds}s); halted safely.")
            refresh(context, notice = "${task.title}: timed out (${task.maxSeconds}s budget).")
        } catch (e: CancellationException) {
            store(context).recordRun(task.jobId, "cancelled", "Cancelled by Darren.")
            throw e
        } catch (e: Exception) {
            val msg = e.message?.take(120) ?: "Task execution error."
            store(context).recordRun(task.jobId, "error", msg)
            refresh(context, notice = "${task.title} error: $msg")
        }
    }
}
