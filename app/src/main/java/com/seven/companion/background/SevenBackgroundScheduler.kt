package com.seven.companion.background

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.seven.companion.security.AppSettingsSnapshot
import java.util.concurrent.TimeUnit

/**
 * Coordinates WorkManager periodic companion check-ins and the optional Always-On
 * foreground service so background behavior stays Play-policy and Android 15+ compliant.
 */
object SevenBackgroundScheduler {

    private const val PERIODIC_CHECK_IN_WORK_NAME = "seven_periodic_check_in"
    private const val BOOT_SYNC_WORK_NAME = "seven_boot_sync_once"

    fun schedulePeriodicCheckIns(context: Context, intervalMinutes: Int) {
        val normalized = SevenBackgroundPolicy.normalizeIntervalMinutes(intervalMinutes)
        val request = PeriodicWorkRequestBuilder<SevenCheckInWorker>(
            normalized.toLong(),
            TimeUnit.MINUTES
        )
            .setInitialDelay(normalized.toLong(), TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_CHECK_IN_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelPeriodicCheckIns(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(PERIODIC_CHECK_IN_WORK_NAME)
    }

    fun enqueueImmediateSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<SevenCheckInWorker>().build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            BOOT_SYNC_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun syncWorkManagerFromSettings(context: Context, settings: AppSettingsSnapshot) {
        SevenNotificationManager.ensureChannels(context)
        if (settings.pushNotificationsEnabled || settings.alwaysOnBackgroundEnabled) {
            schedulePeriodicCheckIns(context, settings.checkInIntervalMinutes)
        } else {
            cancelPeriodicCheckIns(context)
        }
    }

    /**
     * Called from interactive foreground contexts (e.g. MainActivity resume or Settings toggle)
     * so `startForegroundService` is never invoked illegally from a background broadcast.
     */
    fun syncAllFromForeground(context: Context, settings: AppSettingsSnapshot) {
        syncWorkManagerFromSettings(context, settings)
        if (settings.alwaysOnBackgroundEnabled) {
            if (!SevenPresenceService.isRunning.value) {
                SevenPresenceService.start(context)
            }
        } else if (SevenPresenceService.isRunning.value) {
            SevenPresenceService.stop(context)
        }
    }
}
