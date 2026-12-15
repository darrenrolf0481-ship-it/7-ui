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
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.network.LlmAttachment
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.EndpointValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request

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

        if (!snap.discordEnabled || botToken.isBlank()) {
            app.diagnosticLog.record(DiagnosticAction.DISCORD_START, false)
            stopForeground(STOP_FOREGROUND_REMOVE)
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
                val (promptText, mediaAttachments) = prepareDiscordMessageForLlm(app, inbound)
                val res = app.orchestrator.runConversationTurn(
                    settings = currentSnap,
                    apiKey = llmKey,
                    historyMessages = emptyList(),
                    userMessage = promptText,
                    attachments = mediaAttachments,
                    maxToolRoundsOverride = 4,
                    allowAutoContinueOverride = false
                )
                res.fold(
                    onSuccess = { it.finalText },
                    onFailure = { err ->
                        if (inbound.attachments.isNotEmpty()) {
                            "I couldn't process that attachment right now: ${err.message ?: "request failed."}"
                        } else {
                            ""
                        }
                    }
                )
            }
        ).also { it.connect() }

        _isRunning.value = true
        app.diagnosticLog.record(DiagnosticAction.DISCORD_START, true)
        return START_NOT_STICKY
    }

    private suspend fun prepareDiscordMessageForLlm(
        app: SevenApplication,
        inbound: DiscordInboundMessage
    ): Pair<String, List<LlmAttachment>> = withContext(Dispatchers.IO) {
        val contextBlocks = mutableListOf<String>()
        val llmAttachments = mutableListOf<LlmAttachment>()

        inbound.attachments.take(MAX_PROCESSED_ATTACHMENTS).forEach { att ->
            if (!DiscordBridgePolicy.isTrustedAttachmentUrl(att.url)) return@forEach
            if (att.size > DocumentStorageManager.MAX_MEDIA_INPUT_BYTES) {
                contextBlocks += "[Discord Attachment skipped: ${att.filename} exceeds 15 MB limit]"
                return@forEach
            }
            val downloaded = downloadDiscordAttachment(app, att)
            downloaded.fold(
                onSuccess = { (bytes, effectiveMime) ->
                    app.documentStorageManager.prepareForLlm(
                        bytes = bytes,
                        fileName = att.filename,
                        mimeType = effectiveMime
                    ).fold(
                        onSuccess = { prepared ->
                            if (prepared.textContext.isNotBlank()) {
                                contextBlocks += prepared.textContext
                            }
                            llmAttachments += prepared.llmAttachments
                        },
                        onFailure = { err ->
                            contextBlocks += "[Discord Attachment error for ${att.filename}: ${err.message ?: "could not process"}]"
                        }
                    )
                },
                onFailure = { err ->
                    contextBlocks += "[Discord Attachment download failed for ${att.filename}: ${err.message ?: "network error"}]"
                }
            )
        }

        val baseText = inbound.content.trim().ifEmpty {
            if (inbound.attachments.isNotEmpty()) "Please analyze the attached file(s)." else ""
        }
        val composed = if (contextBlocks.isEmpty()) {
            baseText
        } else {
            buildString {
                if (baseText.isNotEmpty()) {
                    appendLine(baseText)
                    appendLine()
                }
                append(contextBlocks.joinToString("\n\n"))
            }.trim()
        }
        composed to llmAttachments
    }

    private fun downloadDiscordAttachment(
        app: SevenApplication,
        attachment: DiscordAttachment
    ): Result<Pair<ByteArray, String>> {
        val req = Request.Builder()
            .url(attachment.url)
            .get()
            .build()
        return try {
            app.httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(java.io.IOException("HTTP ${response.code}"))
                }
                val body = response.body
                    ?: return Result.failure(java.io.IOException("Empty response body"))
                val headerMime = response.header("Content-Type")
                    ?.substringBefore(';')
                    ?.trim()
                    .orEmpty()
                val effectiveMime = attachment.contentType
                    .substringBefore(';')
                    .trim()
                    .ifEmpty { headerMime }
                val bytes = body.byteStream().use { stream ->
                    DocumentStorageManager.readBytesBounded(
                        stream = stream,
                        maxBytes = DocumentStorageManager.MAX_MEDIA_INPUT_BYTES,
                        oversizeMessage = DocumentStorageManager.MEDIA_OVERSIZE_MESSAGE
                    )
                }
                Result.success(bytes to effectiveMime)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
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
        private const val MAX_PROCESSED_ATTACHMENTS = 3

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
            _isRunning.value = false
            _bridgeStatus.value = "OFF"
            context.stopService(Intent(context, DiscordBridgeService::class.java))
        }
    }
}
