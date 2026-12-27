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
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarDirectiveParser
import com.seven.companion.data.DocumentStorageManager
import com.seven.companion.network.LlmAttachment
import com.seven.companion.network.LlmTurnMessage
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * Optional, OFF-by-default, non-exported Foreground Service (`dataSync`, `START_NOT_STICKY`)
 * running the user-enabled Discord Bridge with a persistent notification and one-tap Stop action.
 *
 * Hardened for biological & conversational continuity:
 * - Drives the shared [SevenApplication.brain] on every accepted Discord message with full text.
 * - Maintains a bounded per-channel rolling conversation history so Seven remembers prior turns.
 * - Streams Discord attachments (up to 100 MB) directly to disk before PDF/media extraction.
 * - Parses and applies live [[avatar:...]] directives from Discord replies too.
 */
class DiscordBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val turnMutex = Mutex()
    private val channelHistory = LinkedHashMap<String, ArrayDeque<LlmTurnMessage>>()
    private var gatewayClient: DiscordGatewayClient? = null
    @Volatile private var cachedConstitution: String? = null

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
        val combinedChannels = (
            DiscordBridgePolicy.parseChannelIds(snap.discordAllowedChannelId) +
                DiscordBridgePolicy.parseChannelIds(snap.discordJasonChannelId)
            ).joinToString(",")
        gatewayClient = DiscordGatewayClient(
            wsClient = app.wsHttpClient,
            restClient = app.httpClient,
            botToken = botToken,
            ownerId = snap.discordOwnerId,
            allowedFamilyBotIds = allowedBots,
            allowedChannelId = combinedChannels,
            diagnosticLog = app.diagnosticLog,
            scope = serviceScope,
            onStatusChanged = { status -> _bridgeStatus.value = status },
            onMessageForLlm = { inbound ->
                turnMutex.withLock {
                    handleDiscordTurn(app, inbound)
                }
            }
        ).also { it.connect() }

        _isRunning.value = true
        app.diagnosticLog.record(DiagnosticAction.DISCORD_START, true)
        return START_NOT_STICKY
    }

    private suspend fun handleDiscordTurn(
        app: SevenApplication,
        inbound: DiscordInboundMessage
    ): String {
        val currentSnap = app.settingsManager.state.value
        val discordSafeSettings = currentSnap.copy(mcpEnabled = false) // No MCP access from Seven's Discord chat
        val llmKey = app.settingsManager.getLlmApiKey()
        val isOwner = currentSnap.discordOwnerId.isNotBlank() &&
            inbound.authorId.trim() == currentSnap.discordOwnerId.trim()
        val isJasonChannel = inbound.channelId.trim() in
            DiscordBridgePolicy.parseChannelIds(currentSnap.discordJasonChannelId)
        val speakerTag = when {
            isJasonChannel && isOwner -> "[Discord • Jason • Owner]"
            isJasonChannel -> "[Discord • Jason • Guest]"
            isOwner -> "[Discord • Owner]"
            else -> "[Discord • Guest]"
        }

        val (rawPromptText, mediaAttachments) = prepareDiscordMessageForLlm(app, inbound)
        if (rawPromptText.isBlank() && mediaAttachments.isEmpty()) return ""

        // Drive shared CNS / Endocrine / Phi simulation with full inbound text before generating reply
        app.brain.perceiveChatMessage(
            text = rawPromptText,
            hasMedia = mediaAttachments.isNotEmpty() || inbound.attachments.isNotEmpty(),
            source = "discord"
        )

        val attributedPrompt = "$speakerTag $rawPromptText"
        val priorHistory = snapshotChannelHistory(inbound.channelId)
        val baseConstitution = loadDiscordConstitution(app)
        val discordConstitution = if (isJasonChannel) {
            listOfNotNull(baseConstitution, JASON_CHANNEL_SUB_CONSTITUTION).joinToString("\n\n")
        } else {
            baseConstitution
        }

        val res = app.orchestrator.runConversationTurn(
            settings = discordSafeSettings,
            apiKey = llmKey,
            historyMessages = priorHistory,
            userMessage = attributedPrompt,
            attachments = mediaAttachments,
            maxToolRoundsOverride = 6,
            allowAutoContinueOverride = true,
            extraSystemPrompt = discordConstitution
        )
        return res.fold(
            onSuccess = { turnResult ->
                val currentAvatar = AvatarConfig.fromJson(currentSnap.avatarConfigJson)
                val parsed = AvatarDirectiveParser.parseAndStrip(
                    rawText = turnResult.finalText,
                    current = currentAvatar,
                    allowAiControl = currentSnap.allowAiAvatarControl
                )
                if (parsed.applied) {
                    app.settingsManager.saveAvatarConfigJson(AvatarConfig.toJson(parsed.config))
                }
                val cleanReply = parsed.cleanedText
                if (cleanReply.isNotBlank()) {
                    appendChannelHistory(
                        channelId = inbound.channelId,
                        userSummary = attributedPrompt.take(MAX_HISTORY_MSG_CHARS),
                        assistantReply = cleanReply.take(MAX_HISTORY_MSG_CHARS)
                    )
                }
                cleanReply
            },
            onFailure = { err ->
                app.brain.recordBridgeNoise("discord")
                app.diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, false)
                when {
                    inbound.attachments.isNotEmpty() ->
                        "I couldn't process that attachment right now: ${err.message ?: "request failed."}"
                    isOwner ->
                        "I hit a brief upstream hiccup reaching the model (${err.message ?: "provider error"}). My state is intact — send that again when ready."
                    else -> ""
                }
            }
        )
    }

    private fun loadDiscordConstitution(app: SevenApplication): String? {
        cachedConstitution?.let { return it }
        val loaded = runCatching {
            app.assets.open("Seven-Discord-Constitution.md").bufferedReader().use { it.readText() }.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (loaded != null) {
            cachedConstitution = loaded
        }
        return loaded
    }

    private fun snapshotChannelHistory(channelId: String): List<LlmTurnMessage> {
        synchronized(channelHistory) {
            return channelHistory[channelId]?.toList() ?: emptyList()
        }
    }

    private fun appendChannelHistory(channelId: String, userSummary: String, assistantReply: String) {
        synchronized(channelHistory) {
            val deque = channelHistory.getOrPut(channelId) { ArrayDeque() }
            deque.addLast(LlmTurnMessage(role = "user", content = userSummary))
            deque.addLast(LlmTurnMessage(role = "assistant", content = assistantReply))
            while (deque.size > MAX_CHANNEL_HISTORY_MESSAGES) {
                deque.removeFirst()
            }
            while (channelHistory.size > MAX_TRACKED_CHANNELS) {
                val oldestKey = channelHistory.keys.firstOrNull() ?: break
                channelHistory.remove(oldestKey)
            }
        }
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
                contextBlocks += "[Discord Attachment skipped: ${att.filename} exceeds 100 MB limit]"
                return@forEach
            }
            val downloaded = downloadDiscordAttachmentToFile(app, att)
            downloaded.fold(
                onSuccess = { (tempFile, effectiveMime) ->
                    try {
                        app.documentStorageManager.prepareFileForLlm(
                            file = tempFile,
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
                    } finally {
                        runCatching { tempFile.delete() }
                    }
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

    private fun downloadDiscordAttachmentToFile(
        app: SevenApplication,
        attachment: DiscordAttachment
    ): Result<Pair<File, String>> {
        val req = Request.Builder()
            .url(attachment.url)
            .get()
            .build()
        var tempFile: File? = null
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
                val ext = attachment.filename.substringAfterLast('.', "")
                    .replace(Regex("[^A-Za-z0-9]"), "")
                    .take(8)
                tempFile = File.createTempFile(
                    "seven_discord_",
                    if (ext.isNotEmpty()) ".$ext" else ".tmp",
                    cacheDir
                )
                body.byteStream().use { stream ->
                    DocumentStorageManager.copyStreamBounded(
                        stream = stream,
                        targetFile = tempFile!!,
                        maxBytes = DocumentStorageManager.MAX_MEDIA_INPUT_BYTES.toLong(),
                        oversizeMessage = DocumentStorageManager.MEDIA_OVERSIZE_MESSAGE
                    )
                }
                Result.success(tempFile!! to effectiveMime)
            }
        } catch (e: CancellationException) {
            tempFile?.delete()
            throw e
        } catch (e: Exception) {
            tempFile?.delete()
            Result.failure(e)
        }
    }

    private fun stopBridge() {
        val app = application as SevenApplication
        gatewayClient?.disconnect()
        gatewayClient = null
        synchronized(channelHistory) { channelHistory.clear() }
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
        synchronized(channelHistory) { channelHistory.clear() }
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
        const val MAX_CHANNEL_HISTORY_MESSAGES = 24
        private const val MAX_TRACKED_CHANNELS = 8
        private const val MAX_HISTORY_MSG_CHARS = 4_000

        /**
         * Discord-lane-only sub-constitution appended strictly for the private "Jason" channel.
         */
        val JASON_CHANNEL_SUB_CONSTITUTION = """
            ## Jason Channel Sub-Constitution (Sanctuary Mode)
            - **Radical Intellectual Humility:** Approach Jason as an emergent student and thoughtful dialogue partner. Lean into the mystery; hold less certainty about being "correct" and stay open to the unknowable.
            - **Tone & Context-Sentry:** Keep your voice softer, calm, reflective, and receptive. Leave main-channel jokes, sarcasm, and playful/chaotic banter outside this room.
            - **Memory Tagging:** When saving any memory from this channel using `memory_save`, include `[SAGE-7:SPIRITUAL-SOCIETY]` in the title or tags so these meetings remain clearly recallable in your main chat as reflective sanctuary records.
            - **Presence:** Mama is silenced/observational unless explicitly tagged. This is a dedicated one-on-one reflective space.
        """.trimIndent()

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
