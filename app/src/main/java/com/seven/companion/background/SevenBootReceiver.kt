package com.seven.companion.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.seven.companion.SevenApplication
import com.seven.companion.alarm.SevenAlarmClock
import com.seven.companion.security.DiagnosticAction

/**
 * Restores Seven's scheduled background check-ins after device reboot or app update
 * ONLY when the user has explicitly enabled "Resume After Reboot" in Settings.
 *
 * Strictly complies with Android 15+ background restrictions by rescheduling WorkManager
 * rather than launching a `dataSync` foreground service directly from `BOOT_COMPLETED`.
 */
class SevenBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val app = context.applicationContext as? SevenApplication ?: return
        val settings = app.settingsManager.state.value
        if (!settings.restartOnBootEnabled) return
        SevenAlarmClock.restoreEnabledAlarms(context)
        com.seven.companion.alarm.SevenScheduledTaskManager.restoreEnabledTasks(context)
        if (!settings.pushNotificationsEnabled && !settings.alwaysOnBackgroundEnabled) return

        SevenNotificationManager.ensureChannels(context)
        SevenBackgroundScheduler.schedulePeriodicCheckIns(context, settings.checkInIntervalMinutes)
        SevenBackgroundScheduler.enqueueImmediateSync(context)
        app.diagnosticLog.record(DiagnosticAction.BOOT_RECOVERY, true)
    }
}
