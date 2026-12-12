package com.seven.companion.discord

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.seven.companion.R
import com.seven.companion.SevenApplication
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.EndpointValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional, OFF-by-default, non-exported Foreground Service (`dataSync`, `START_NOT_STICKY`)
 * running the user-enabled Discord Bridge with a persistent notification and one-tap Stop action.
 */
class DiscordBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var gatewayClient: DiscordGatewayClient? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBridge()
            return START_NOT_STICKY
        }

        val app = application as SevenApplication
        val settings = app.settingsManager
        val snap = settings.state.value
        val botToken = settings.getDiscordBotToken()

        if (!snap.discordEnabled || botToken.isBlank()) {
            app.diagnosticLog.record(DiagnosticAction.DISCORD_START, false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {
            app.diagnosticLog.record(DiagnosticAction.DISCORD_START, false)
            _isRunning.value = false
            _bridgeStatus.value = "OFF"
            stopSelf()
            return START_NOT_STICKY
        }

        gatewayClient?.disconnect()
        val allowedBots = EndpointValidator.parseSnowflakeList(snap.discordAllowedBotIds)
        gatewayClient = DiscordGatewayClient(
            wsClient = app.wsHttpClient,
            restClient = app.httpClient,
            botToken = botToken,
            ownerId = snap.discordOwnerId,
            allowedFamilyBotIds = allowedBots,
            allowedChannelId = snap.discordAllowedChannelId,
            diagnosticLog = app.diagnosticLog,
            scope = serviceScope,
            onStatusChanged = { status -> _bridgeStatus.value = status },
            onMessageForLlm = { inbound ->
                val currentSnap = app.settingsManager.state.value
                val llmKey = app.settingsManager.getLlmApiKey()
                val res = app.orchestrator.runConversationTurn(
                    settings = currentSnap,
                    apiKey = llmKey,
                    historyMessages = emptyList(),
                    userMessage = inbound.content
                )
                res.getOrNull()?.finalText.orEmpty()
            }
        ).also { it.connect() }

        _isRunning.value = true
        app.diagnosticLog.record(DiagnosticAction.DISCORD_START, true)
        return START_NOT_STICKY
    }

    private fun stopBridge() {
        val app = application as SevenApplication
        gatewayClient?.disconnect()
        gatewayClient = null
        app.settingsManager.setDiscordEnabled(false)
        app.diagnosticLog.record(DiagnosticAction.DISCORD_STOP, true)
        _isRunning.value = false
        _bridgeStatus.value = "OFF"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        gatewayClient?.disconnect()
        gatewayClient = null
        _isRunning.value = false
        _bridgeStatus.value = "OFF"
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.discord_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.discord_channel_desc)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, DiscordBridgeService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.discord_notif_title))
            .setContentText(getString(R.string.discord_notif_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.discord_action_stop), stopPending)
            .build()
    }

    companion object {
        const val ACTION_START = "com.seven.companion.discord.ACTION_START"
        const val ACTION_STOP = "com.seven.companion.discord.ACTION_STOP"
        private const val CHANNEL_ID = "seven_discord_bridge_channel"
        private const val NOTIF_ID = 7001

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _bridgeStatus = MutableStateFlow("OFF")
        val bridgeStatus: StateFlow<String> = _bridgeStatus.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, DiscordBridgeService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DiscordBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
