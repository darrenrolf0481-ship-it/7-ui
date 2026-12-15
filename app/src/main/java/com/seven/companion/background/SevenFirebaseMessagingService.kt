package com.seven.companion.background

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.seven.companion.SevenApplication
import com.seven.companion.security.DiagnosticAction

/**
 * Receives incoming Firebase Cloud Messaging (FCM) remote push notifications when
 * Push Notifications are enabled by the user and routes them through SevenNotificationManager
 * with deep-link support into Chat, Vault, Journal, or Dream-Log.
 */
class SevenFirebaseMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = application as? SevenApplication ?: return
        val registered = token.isNotBlank()
        app.settingsManager.setFcmTokenRegistered(registered)
        app.diagnosticLog.record(DiagnosticAction.FCM_TOKEN_REFRESH, registered)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val app = application as? SevenApplication ?: return
        if (!app.settingsManager.state.value.pushNotificationsEnabled) return

        val payload = SevenBackgroundPolicy.sanitizeRemotePush(
            rawTitle = message.notification?.title ?: message.data["title"],
            rawBody = message.notification?.body ?: message.data["body"],
            rawDestination = message.data["destination"]
        )
        val posted = SevenNotificationManager.postCompanionNotification(
            context = applicationContext,
            payload = payload,
            notificationId = SevenNotificationManager.nextRemotePushNotificationId()
        )
        app.diagnosticLog.record(DiagnosticAction.PUSH_NOTIFICATION_SENT, posted)
    }
}
