package com.seven.companion.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.seven.companion.MainActivity
import com.seven.companion.R
import com.seven.companion.widget.SevenWidgetRoutes

/**
 * Manages Seven's notification channels, persistent Always-On foreground notification,
 * and companion push/check-in alerts with safe deep-link intents into MainActivity.
 */
object SevenNotificationManager {

    const val CHANNEL_PRESENCE = "seven_presence_channel"
    const val CHANNEL_ALERTS = "seven_alerts_channel"

    const val PRESENCE_NOTIFICATION_ID = 7101
    const val CHECK_IN_NOTIFICATION_ID = 7102
    const val TEST_NOTIFICATION_ID = 7103
    private const val REMOTE_PUSH_NOTIFICATION_BASE_ID = 7200

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val presenceChannel = NotificationChannel(
            CHANNEL_PRESENCE,
            context.getString(R.string.presence_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.presence_channel_desc)
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.alerts_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.alerts_channel_desc)
            enableVibration(true)
        }

        nm.createNotificationChannel(presenceChannel)
        nm.createNotificationChannel(alertsChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun buildPresenceNotification(context: Context, statusText: String): Notification {
        ensureChannels(context)

        val openPending = buildDeepLinkPendingIntent(
            context = context,
            destination = SevenWidgetRoutes.DEST_CHAT,
            requestCode = 7110
        )

        val checkInIntent = Intent(context, SevenPresenceService::class.java).apply {
            action = SevenPresenceService.ACTION_CHECK_IN_NOW
        }
        val checkInPending = PendingIntent.getService(
            context,
            7111,
            checkInIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, SevenPresenceService::class.java).apply {
            action = SevenPresenceService.ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            context,
            7112,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_PRESENCE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.presence_notif_title))
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, context.getString(R.string.presence_action_check_in), checkInPending)
            .addAction(0, context.getString(R.string.presence_action_stop), stopPending)
            .build()
    }

    fun postCompanionNotification(
        context: Context,
        payload: CompanionNotificationPayload,
        notificationId: Int = CHECK_IN_NOTIFICATION_ID
    ): Boolean {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return false

        val openPending = buildDeepLinkPendingIntent(
            context = context,
            destination = payload.destination,
            requestCode = notificationId + 1000
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(payload.title)
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun nextRemotePushNotificationId(): Int =
        REMOTE_PUSH_NOTIFICATION_BASE_ID + ((System.currentTimeMillis() % 1000L).toInt())

    private fun buildDeepLinkPendingIntent(
        context: Context,
        destination: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(SevenWidgetRoutes.EXTRA_WIDGET_DESTINATION, destination)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
