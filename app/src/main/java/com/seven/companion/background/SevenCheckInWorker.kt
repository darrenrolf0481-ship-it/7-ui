package com.seven.companion.background

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.seven.companion.SevenApplication
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.widget.SevenWidgetStatsLoader
import com.seven.companion.widget.SevenWidgetUpdater
import java.time.LocalTime

/**
 * Battery-friendly WorkManager worker that periodically refreshes Seven's Glance widget
 * and posts privacy-preserving companion check-in notifications when Push Notifications are ON.
 */
class SevenCheckInWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SevenApplication ?: return Result.success()
        val settings = app.settingsManager.state.value

        val stats = SevenWidgetStatsLoader.load(applicationContext)
        SevenWidgetUpdater.refreshAll(applicationContext)

        if (!settings.pushNotificationsEnabled) {
            return Result.success()
        }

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
        return Result.success()
    }
}
