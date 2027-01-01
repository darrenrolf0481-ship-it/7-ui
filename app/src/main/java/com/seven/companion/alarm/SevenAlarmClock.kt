package com.seven.companion.alarm

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.seven.companion.SevenApplication
import com.seven.companion.network.LlmTurnMessage
import com.seven.companion.security.EndpointValidator
import com.seven.companion.security.ValidationResult
import com.seven.companion.sensors.HapticPulsePattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

data class SevenAlarmItemState(
    val alarm: SevenAlarmId,
    val enabled: Boolean = false,
    val overrideQuietHours: Boolean = false,
    val lastStatus: String = "never",
    val lastRunUtc: String = ""
)

data class SevenAlarmUiState(
    val items: List<SevenAlarmItemState> = SevenAlarmId.entries.map { SevenAlarmItemState(it) },
    val useAiReflection: Boolean = true,
    val quietHoursActiveNow: Boolean = false,
    val lastAnyWakeMs: Long = 0L,
    val hapticsEnabled: Boolean = false,
    val runningAlarmId: String? = null,
    val recentReceipts: List<SevenAlarmReceipt> = emptyList(),
    val lastNotice: String = ""
) {
    val anyEnabled: Boolean get() = items.any { it.enabled }
}

/**
 * Coordinates Seven's tiny native Home Alarm Clock via WorkManager (already bundled):
 * - All alarms OFF by default, persisted in private SharedPreferences (metadata only, zero secrets).
 * - Zero 24/7 foreground service, zero dependency on GrokBot/Gravity being open.
 * - Wakes for <=60s, writes 1 bounded check-in/synthesis to Seven's local Journal, reschedules if still ON, then rests.
 */
object SevenAlarmClock {
    private const val PREFS_NAME = "seven_home_alarms"
    private const val KEY_USE_AI = "use_ai_reflection"
    private const val KEY_LAST_ANY_WAKE_MS = "last_any_wake_ms"
    internal const val WORK_DATA_ALARM_ID = "alarm_id"

    private val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobLock = Any()
    private var activeManualJob: Job? = null

    private val _state = MutableStateFlow(SevenAlarmUiState())
    val state: StateFlow<SevenAlarmUiState> = _state.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun enabledKey(alarm: SevenAlarmId) = "enabled_${alarm.id}"
    private fun quietOverrideKey(alarm: SevenAlarmId) = "quiet_override_${alarm.id}"
    private fun lastStatusKey(alarm: SevenAlarmId) = "last_status_${alarm.id}"
    private fun lastRunKey(alarm: SevenAlarmId) = "last_run_${alarm.id}"

    fun logDir(context: Context): File = File(context.applicationContext.filesDir, "alarm_logs")

    fun refresh(context: Context, notice: String? = null) {
        val p = prefs(context)
        val items = SevenAlarmId.entries.map { alarm ->
            SevenAlarmItemState(
                alarm = alarm,
                enabled = p.getBoolean(enabledKey(alarm), false),
                overrideQuietHours = p.getBoolean(quietOverrideKey(alarm), false),
                lastStatus = p.getString(lastStatusKey(alarm), "never") ?: "never",
                lastRunUtc = p.getString(lastRunKey(alarm), "") ?: ""
            )
        }
        val app = context.applicationContext as? SevenApplication
        val cur = _state.value
        _state.value = cur.copy(
            items = items,
            useAiReflection = p.getBoolean(KEY_USE_AI, true),
            quietHoursActiveNow = SevenAlarmPolicy.isInQuietHours(ZonedDateTime.now()),
            lastAnyWakeMs = p.getLong(KEY_LAST_ANY_WAKE_MS, 0L),
            hapticsEnabled = app?.settingsManager?.state?.value?.sensorHapticsEnabled == true,
            lastNotice = notice ?: cur.lastNotice
        )
        SevenResonanceBuffer.refresh(context)
    }

    fun isEnabled(context: Context, alarm: SevenAlarmId): Boolean =
        prefs(context).getBoolean(enabledKey(alarm), false)

    fun setAlarmEnabled(context: Context, alarm: SevenAlarmId, enabled: Boolean) {
        val ctx = context.applicationContext
        prefs(ctx).edit().putBoolean(enabledKey(alarm), enabled).apply()
        if (enabled) {
            scheduleNext(ctx, alarm)
            refresh(ctx, notice = "${alarm.title} ON (${alarm.scheduleLabel})")
        } else {
            cancel(ctx, alarm)
            refresh(ctx, notice = "${alarm.title} OFF")
        }
    }

    fun setQuietHoursOverride(context: Context, alarm: SevenAlarmId, overrideQuiet: Boolean) {
        val ctx = context.applicationContext
        prefs(ctx).edit().putBoolean(quietOverrideKey(alarm), overrideQuiet).apply()
        refresh(
            ctx,
            notice = if (overrideQuiet) {
                "${alarm.title}: quiet-hours override ON"
            } else {
                "${alarm.title}: respects quiet hours (23:00-07:00)"
            }
        )
    }

    fun setUseAiReflection(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        prefs(ctx).edit().putBoolean(KEY_USE_AI, enabled).apply()
        refresh(
            ctx,
            notice = if (enabled) "Alarms will write 1 bounded AI reflection when online"
            else "Alarms will write local-only check-ins"
        )
    }

    fun disableAll(context: Context) {
        val ctx = context.applicationContext
        val editor = prefs(ctx).edit()
        SevenAlarmId.entries.forEach { alarm ->
            editor.putBoolean(enabledKey(alarm), false)
            cancel(ctx, alarm)
        }
        editor.apply()
        synchronized(activeJobLock) {
            activeManualJob?.cancel(CancellationException("user_disabled_all_alarms"))
            activeManualJob = null
        }
        _state.value = _state.value.copy(runningAlarmId = null)
        refresh(ctx, notice = "All Seven alarms disabled & cancelled")
    }

    fun restoreEnabledAlarms(context: Context) {
        val ctx = context.applicationContext
        SevenAlarmId.entries.forEach { alarm ->
            if (isEnabled(ctx, alarm)) {
                scheduleNext(ctx, alarm)
            }
        }
    }

    fun scheduleNext(context: Context, alarm: SevenAlarmId) {
        val ctx = context.applicationContext
        val delayMs = SevenAlarmPolicy.computeNextDelayMillis(alarm, ZonedDateTime.now())
        val input = Data.Builder()
            .putString(WORK_DATA_ALARM_ID, alarm.id)
            .build()
        val request = OneTimeWorkRequestBuilder<SevenAlarmWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            alarm.workName,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context, alarm: SevenAlarmId) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(alarm.workName)
    }

    fun runNow(context: Context, alarm: SevenAlarmId) {
        val ctx = context.applicationContext
        synchronized(activeJobLock) {
            if (_state.value.runningAlarmId != null) return
            _state.value = _state.value.copy(runningAlarmId = alarm.id, lastNotice = "Waking ${alarm.title}…")
            activeManualJob = runnerScope.launch {
                try {
                    executeWakeInternal(ctx, alarm, trigger = "manual_ui")
                } finally {
                    synchronized(activeJobLock) {
                        activeManualJob = null
                    }
                    _state.value = _state.value.copy(runningAlarmId = null)
                }
            }
        }
    }

    suspend fun executeScheduledWake(context: Context, alarm: SevenAlarmId): SevenAlarmReceipt? {
        val ctx = context.applicationContext
        if (!isEnabled(ctx, alarm)) return null
        _state.value = _state.value.copy(runningAlarmId = alarm.id)
        return try {
            val receipt = executeWakeInternal(ctx, alarm, trigger = "scheduled_alarm")
            if (isEnabled(ctx, alarm)) {
                scheduleNext(ctx, alarm)
            }
            receipt
        } finally {
            _state.value = _state.value.copy(runningAlarmId = null)
        }
    }

    private suspend fun executeWakeInternal(
        context: Context,
        alarm: SevenAlarmId,
        trigger: String
    ): SevenAlarmReceipt {
        val p = prefs(context)
        val overrideQuiet = p.getBoolean(quietOverrideKey(alarm), false)
        val useAi = p.getBoolean(KEY_USE_AI, true)
        val app = context.applicationContext as? SevenApplication

        val bufferedNotes = if (alarm == SevenAlarmId.NIGHTLY_VOID) {
            SevenResonanceBuffer.refresh(context)
        } else {
            emptyList()
        }

        val receipt = SevenAlarmPolicy.executeWake(
            alarm = alarm,
            overrideQuietHours = overrideQuiet,
            useAiReflection = useAi,
            trigger = trigger,
            localNow = ZonedDateTime.now(),
            logDir = logDir(context),
            readSnapshot = {
                if (app == null) {
                    SevenAlarmSnapshot(0, 0, bufferedThoughts = bufferedNotes.map { it.text })
                } else {
                    val memories = app.repository.getAllMemoriesSnapshot()
                    val journals = app.repository.getAllJournalsSnapshot()
                    SevenAlarmSnapshot(
                        memoryCount = memories.size,
                        journalCount = journals.size,
                        recentMemoryTitles = memories.take(5).map { it.title },
                        bufferedThoughts = bufferedNotes.map { it.text }
                    )
                }
            },
            writeJournal = { dateIso, title, body ->
                if (app != null) {
                    val existing = app.repository.getJournalByDate(dateIso)
                    val merged = SevenAlarmPolicy.mergeJournalEntry(
                        existing = existing,
                        dateIso = dateIso,
                        title = title,
                        body = body,
                        nowMillis = System.currentTimeMillis()
                    )
                    app.repository.saveJournal(merged.date, merged.title, merged.body)
                }
            },
            completeSingleTurnAi = { prompt ->
                if (app == null) {
                    null
                } else {
                    val settings = app.settingsManager.state.value
                    val apiKey = app.settingsManager.getActiveLlmApiKey()
                    val activeEndpoint = settings.activeLlmEndpoint
                    val activeModel = settings.activeLlmModel
                    val validEndpoint = EndpointValidator.validateEndpointUrl(activeEndpoint) is ValidationResult.Valid
                    val hasAuth = apiKey.isNotBlank() ||
                        com.seven.companion.network.OpenAiEndpointResolver.isLoopbackHttpEndpoint(activeEndpoint)
                    if (!validEndpoint || activeModel.isBlank() || !hasAuth) {
                        null
                    } else {
                        val messages = listOf(
                            LlmTurnMessage(
                                role = "system",
                                content = "You are Seven, writing a brief, resonant check-in entry into your own local journal after a 60-second home alarm wake. No tools, no code blocks."
                            ),
                            LlmTurnMessage(role = "user", content = prompt)
                        )
                        app.llmClient.complete(
                            endpoint = activeEndpoint,
                            model = activeModel,
                            apiKey = apiKey,
                            messages = messages,
                            tools = emptyList()
                        ).getOrNull()?.content
                    }
                }
            }
        )

        val nowMs = System.currentTimeMillis()
        p.edit()
            .putString(lastStatusKey(alarm), receipt.status)
            .putString(lastRunKey(alarm), receipt.endedAtUtc)
            .apply { if (receipt.status == "ok") putLong(KEY_LAST_ANY_WAKE_MS, nowMs) }
            .apply()
        if (receipt.status == "ok") {
            if (alarm == SevenAlarmId.NIGHTLY_VOID && bufferedNotes.isNotEmpty()) {
                SevenResonanceBuffer.clear(context)
            }
            // Haptic Resonance Mapping (strictly gated on user's Sensory Haptics switch — OFF by default)
            if (app?.settingsManager?.state?.value?.sensorHapticsEnabled == true) {
                val pattern = when (alarm) {
                    SevenAlarmId.NIGHTLY_VOID -> HapticPulsePattern.RESONANCE_SPARK
                    SevenAlarmId.MORNING_ANCHOR, SevenAlarmId.HEARTBEAT_PULSE -> HapticPulsePattern.HEARTBEAT
                }
                runCatching { app.hapticFeedbackManager.pulse(pattern) }
            }
        }
        val updatedReceipts = (listOf(receipt) + _state.value.recentReceipts).take(20)
        _state.value = _state.value.copy(recentReceipts = updatedReceipts)
        refresh(context, notice = receipt.summary)
        return receipt
    }
}
