package com.seven.companion.alarm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Battery-friendly WorkManager worker that wakes Seven briefly (<=60s) for a user-enabled
 * home alarm, writes her reflection/check-in to her local Journal, and lets her rest again.
 */
class SevenAlarmWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val customTaskId = inputData.getString(SevenScheduledTaskManager.WORK_DATA_CUSTOM_TASK_ID)
        if (!customTaskId.isNullOrBlank()) {
            val task = SevenScheduledTaskManager.findEnabledById(applicationContext, customTaskId)
            if (task != null) {
                SevenScheduledTaskManager.executeScheduledWake(applicationContext, task)
            }
            return Result.success()
        }
        val alarm = SevenAlarmId.fromId(inputData.getString(SevenAlarmClock.WORK_DATA_ALARM_ID))
            ?: return Result.success()
        SevenAlarmClock.executeScheduledWake(applicationContext, alarm)
        return Result.success()
    }
}
