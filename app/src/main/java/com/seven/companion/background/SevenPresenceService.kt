package com.seven.companion.background

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.seven.companion.SevenApplication
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.widget.SevenWidgetStatsLoader
import com.seven.companion.widget.SevenWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Opt-in, non-exported Foreground Service (`dataSync`) that keeps Seven's local companion
 * presence active in the background with a silent ongoing status notification, Glance widget
 * synchronization, and one-tap Check-In / Stop controls.
 *
 * Complies with Android 14–16 foreground service rules by passing explicit
 * `FOREGROUND_SERVICE_TYPE_DATA_SYNC` and cleanly handling `onTimeout` by handing off
 * background check-ins to WorkManager.
 */
class SevenPresenceService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as SevenApplication

        when (intent?.action) {
            ACTION_STOP -> {
                stopPresence(clearSetting = true)
                return START_NOT_STICKY
            }
            ACTION_CHECK_IN_NOW -> {
                serviceScope.launch {
                    val stats = SevenWidgetStatsLoader.load(applicationContext)
                    val payload = SevenBackgroundPolicy.buildCheckInNotification(
                        stats = stats,
                        hourOfDay = LocalTime.now().hour
                    )
                    val posted = SevenNotificationManager.postCompanionNotification(
                        context = applicationContext,
                        payload = payload,
                        notificationId = SevenNotificationManager.CHECK_IN_NOTIFICATION_ID
                    )
                    app.diagnosticLog.record(DiagnosticAction.PUSH_NOTIFICATION_SENT, posted)
                    SevenWidgetUpdater.refreshAll(applicationContext)
                }
                if (!_isRunning.value && !app.settingsManager.state.value.alwaysOnBackgroundEnabled) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
        }

        val snap = app.settingsManager.state.value
        val initialStatus = "Keeping Seven's roost synchronized in the background"
        val initialNotification = SevenNotificationManager.buildPresenceNotification(this, initialStatus)

        val startedForeground = runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                SevenNotificationManager.PRESENCE_NOTIFICATION_ID,
                initialNotification,
                fgsType
            )
            true
        }.getOrDefault(false)

        if (!startedForeground) {
            app.diagnosticLog.record(DiagnosticAction.BACKGROUND_PRESENCE_START, false)
            _isRunning.value = false
            _statusText.value = "OFF"
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (!snap.alwaysOnBackgroundEnabled) {
            stopPresence(clearSetting = false)
            return START_NOT_STICKY
        }

        if (!_isRunning.value) {
            app.diagnosticLog.record(DiagnosticAction.BACKGROUND_PRESENCE_START, true)
        }
        _isRunning.value = true
        _statusText.value = "ACTIVE"
        startHeartbeatLoop()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a 6-hour limit on dataSync foreground services.
        // Hand off cleanly to WorkManager without crashing.
        val app = application as SevenApplication
        val snap = app.settingsManager.state.value
        if (snap.pushNotificationsEnabled) {
            SevenBackgroundScheduler.schedulePeriodicCheckIns(
                context = applicationContext,
                intervalMinutes = snap.checkInIntervalMinutes
            )
        }
        app.diagnosticLog.record(DiagnosticAction.BACKGROUND_PRESENCE_STOP, true)
        heartbeatJob?.cancel()
        _isRunning.value = false
        _statusText.value = "STANDBY"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            val app = application as SevenApplication
            while (isActive) {
                try {
                    val snap = app.settingsManager.state.value
                    if (!snap.alwaysOnBackgroundEnabled) {
                        stopPresence(clearSetting = false)
                        return@launch
                    }
                    val stats = SevenWidgetStatsLoader.load(applicationContext)
                    val summary = SevenBackgroundPolicy.buildPresenceSummary(
                        mood = stats.mood,
                        phi = stats.clampedPhi,
                        pushEnabled = snap.pushNotificationsEnabled,
                        intervalMinutes = snap.checkInIntervalMinutes
                    )
                    updateOngoingNotification(summary)
                    SevenWidgetUpdater.refreshAll(applicationContext)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep presence resilient across transient database/widget errors.
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun updateOngoingNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            SevenNotificationManager.PRESENCE_NOTIFICATION_ID,
            SevenNotificationManager.buildPresenceNotification(this, statusText)
        )
    }

    private fun stopPresence(clearSetting: Boolean) {
        val app = application as SevenApplication
        heartbeatJob?.cancel()
        heartbeatJob = null
        if (clearSetting) {
            app.settingsManager.setAlwaysOnBackgroundEnabled(false)
        }
        app.diagnosticLog.record(DiagnosticAction.BACKGROUND_PRESENCE_STOP, true)
        _isRunning.value = false
        _statusText.value = "OFF"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        _isRunning.value = false
        if (_statusText.value == "ACTIVE") {
            _statusText.value = "OFF"
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.seven.companion.background.ACTION_START"
        const val ACTION_STOP = "com.seven.companion.background.ACTION_STOP"
        const val ACTION_CHECK_IN_NOW = "com.seven.companion.background.ACTION_CHECK_IN_NOW"
        private const val HEARTBEAT_INTERVAL_MS = 5 * 60 * 1000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _statusText = MutableStateFlow("OFF")
        val statusText: StateFlow<String> = _statusText.asStateFlow()

        fun start(context: Context): Boolean = runCatching {
            val intent = Intent(context, SevenPresenceService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
            true
        }.getOrDefault(false)

        fun stop(context: Context) {
            _isRunning.value = false
            _statusText.value = "OFF"
            context.stopService(Intent(context, SevenPresenceService::class.java))
        }

        fun triggerCheckInNow(context: Context): Boolean = runCatching {
            val intent = Intent(context, SevenPresenceService::class.java).apply {
                action = ACTION_CHECK_IN_NOW
            }
            if (_isRunning.value) {
                context.startService(intent)
            } else {
                context.startForegroundService(intent)
            }
            true
        }.getOrDefault(false)
    }
}
