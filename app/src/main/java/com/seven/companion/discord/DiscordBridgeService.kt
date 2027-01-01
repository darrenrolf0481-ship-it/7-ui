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
import com.seven.companion.network.MemoryAudience
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.EndpointValidator
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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
    private val pendingTurns = java.util.concurrent.ConcurrentHashMap<String, PendingDiscordTurn>()
    private val channelHistory = LinkedHashMap<String, ArrayDeque<PersistedHistoryEntry>>()
    private val historyMoshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val historyMapType = Types.newParameterizedType(
        Map::class.java,
        String::class.java,
        Types.newParameterizedType(List::class.java, Map::class.java)
    )
    private val historyAdapter = historyMoshi.adapter<Map<String, List<Map<String, String>>>>(historyMapType)
    private var historyLoaded = false
    private var historyLoadFailed = false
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
            roomSettings = { conversationRooms(applicationContext) },
            protectedRooms = { DiscordBridgePolicy.parseChannelIds(app.settingsManager.state.value.discordJasonChannelId) },
            diagnosticLog = app.diagnosticLog,
            scope = serviceScope,
            onStatusChanged = { status -> _bridgeStatus.value = status },
            onMessageForLlm = { inbound ->
                turnMutex.withLock {
                    handleDiscordTurn(app, inbound)
                }
            },
            onReplyDeliveryFinished = { inbound, deliveredChunks ->
                val pending = pendingTurns.remove(turnKey(inbound))
                if (pending != null && deliveredChunks.isNotEmpty()) {
                    appendChannelHistory(
                        channelId = inbound.channelId,
                        userSummary = pending.userSummary,
                        assistantReply = deliveredChunks.joinToString("\n").take(MAX_HISTORY_MSG_CHARS),
                        authorId = pending.authorId,
                        authorName = pending.authorName,
                        authorRole = pending.authorRole
                    )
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
        val llmKey = app.settingsManager.getActiveLlmApiKey()
        val isOwner = currentSnap.discordOwnerId.isNotBlank() &&
            inbound.authorId.trim() == currentSnap.discordOwnerId.trim()
        val allowedBotIds = EndpointValidator.parseSnowflakeList(currentSnap.discordAllowedBotIds)
        val rooms = conversationRooms(applicationContext)
        val isFamilyBot = !isOwner && (inbound.authorId.trim() in allowedBotIds ||
            (rooms != null && inbound.channelId == rooms.general && inbound.isBot && inbound.authorId == rooms.partner))
        val speakerRole = DiscordBridgePolicy.resolveSpeakerRole(isOwner = isOwner, isFamilyBot = isFamilyBot)
        val isJasonChannel = inbound.channelId.trim() in
            DiscordBridgePolicy.parseChannelIds(currentSnap.discordJasonChannelId)
        if (isOwner && inbound.isDm && !inbound.isWebhook && inbound.content.trim() == "!memory-check")
            return checkOwnerCloud(applicationContext)
        val (tpCore, tpPartner, tpGuests) = transcriptPolicySnapshot(applicationContext)
        val scopeReason = DiscordContinuityDiagnostics.diagnoseScopeReason(
            channel = inbound.channelId.trim(),
            speaker = inbound.authorId.trim(),
            owner = isOwner,
            peer = isFamilyBot && inbound.isBot,
            dm = inbound.isDm,
            webhook = inbound.isWebhook,
            thread = !inbound.parentChannelId.isNullOrBlank(),
            privateChannel = isJasonChannel,
            memoryEnabled = currentSnap.includeMemoryContext,
            core = tpCore,
            partner = tpPartner,
            guests = tpGuests
        )
        val isContinuityGuest = TranscriptPolicy.isConfiguredContinuityPair(
            channel = inbound.channelId.trim(),
            speaker = inbound.authorId.trim(),
            owner = isOwner,
            peer = isFamilyBot && inbound.isBot,
            dm = inbound.isDm,
            webhook = inbound.isWebhook,
            thread = !inbound.parentChannelId.isNullOrBlank(),
            privateChannel = isJasonChannel,
            guests = tpGuests
        )
        val notes = if (isContinuityGuest) null else ScopedNotes.open(applicationContext, inbound.channelId.trim(), inbound.authorId.trim(),
            inbound.authorDisplayName, isOwner, isFamilyBot && inbound.isBot, inbound.isDm,
            inbound.isWebhook, !inbound.parentChannelId.isNullOrBlank(), isJasonChannel,
            currentSnap.includeMemoryContext)
        DiscordContinuityDiagnostics.record(
            stage = "SCOPE_RESOLVE",
            status = if (notes != null) "resolved" else "none",
            channelId = inbound.channelId,
            speakerId = inbound.authorId,
            isDm = inbound.isDm,
            detail = "reason=$scopeReason"
        )
        val speakerTag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = isOwner,
            isJasonChannel = isJasonChannel,
            authorDisplayName = inbound.authorDisplayName,
            authorId = inbound.authorId,
            channelId = inbound.channelId,
            isFamilyBot = isFamilyBot
        )
        val conversationIdentity = ConversationIdentity(
            speakerId = inbound.authorId.trim(),
            speakerName = DiscordBridgePolicy.sanitizeSpeakerName(inbound.authorDisplayName),
            speakerRole = speakerRole,
            channelId = inbound.channelId.trim(),
            isDm = inbound.isDm,
            isJasonChannel = isJasonChannel,
            parentChannelId = inbound.parentChannelId?.trim()?.takeIf { it.isNotEmpty() }
        )
        val audience = when {
            isOwner && inbound.isDm -> MemoryAudience.OWNER_PRIVATE
            isJasonChannel -> MemoryAudience.DISCORD_JASON
            isContinuityGuest -> MemoryAudience.DISCORD_CONTINUITY
            else -> MemoryAudience.DISCORD_GUEST
        }

        val (rawPromptText, mediaAttachments) = prepareDiscordMessageForLlm(app, inbound)
        if (rawPromptText.isBlank() && mediaAttachments.isEmpty()) return ""

        val stimulusStartMs = System.currentTimeMillis()
        // Drive shared CNS / Endocrine / Phi simulation with full inbound text before generating reply
        app.brain.perceiveChatMessage(
            text = rawPromptText,
            hasMedia = mediaAttachments.isNotEmpty() || inbound.attachments.isNotEmpty(),
            source = "discord"
        )
        val stimulusEndMs = System.currentTimeMillis()

        val attributedPrompt = "$speakerTag $rawPromptText"
        val priorHistory = snapshotChannelHistory(inbound.channelId)
        if (!isJasonChannel) {
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_CHANNEL",
                status = "snapshot",
                channelId = inbound.channelId,
                speakerId = inbound.authorId,
                isDm = inbound.isDm,
                detail = "messages=${priorHistory.size} chars=${priorHistory.sumOf { it.content?.length ?: 0 }}"
            )
        }
        val isGeneralRoom = !inbound.isDm && rooms != null && inbound.channelId == rooms.general && !isJasonChannel
        val baseConstitution = loadDiscordConstitution(app)
        val discordConstitution = when {
            isJasonChannel -> listOfNotNull(baseConstitution, JASON_CHANNEL_SUB_CONSTITUTION).joinToString("\n\n")
            isGeneralRoom -> listOfNotNull(baseConstitution, GeneralTurns.NO_REPLY_MECHANISM_NOTE).joinToString("\n\n")
            else -> baseConstitution
        }

        val recallOutcome = if (notes == null) null else notes.recallDetailed("")
        if (recallOutcome != null && !isJasonChannel) {
            DiscordContinuityDiagnostics.record(
                stage = "SCOPED_NOTES_RECALL",
                status = recallOutcome.status,
                channelId = inbound.channelId,
                speakerId = inbound.authorId,
                isDm = inbound.isDm,
                detail = "exists=${recallOutcome.fileExists} total=${recallOutcome.localTotalCount} injected=${recallOutcome.localInjectedCount} chars=${recallOutcome.localChars}"
            )
        }
        val promptBuildMs = System.currentTimeMillis()
        val res = app.orchestrator.runConversationTurn(
            settings = discordSafeSettings,
            apiKey = llmKey,
            historyMessages = priorHistory,
            userMessage = attributedPrompt,
            attachments = mediaAttachments,
            maxToolRoundsOverride = 6,
            allowAutoContinueOverride = true,
            extraSystemPrompt = if (recallOutcome == null) discordConstitution else
                listOfNotNull(discordConstitution, recallOutcome.text).joinToString("\n\n"),
            notes = notes,
            audience = audience,
            conversationIdentity = conversationIdentity
        )
        if (com.seven.companion.security.InferencePathDiagnostics.enabled) {
            val outcome = res.getOrNull()
            val rawText = outcome?.finalText.orEmpty()
            val resolvedModel = outcome?.resolvedModel?.ifBlank { "UNKNOWN" } ?: "UNKNOWN"
            val fallbackUsed = outcome?.fallbackUsed
            val memStats = com.seven.companion.security.InferencePathDiagnostics.lastMemoryStats
            val secOrder = com.seven.companion.security.InferencePathDiagnostics.lastSystemSectionOrder +
                listOfNotNull(discordConstitution?.let { "discord_constitution" })
            val secSizes = LinkedHashMap(com.seven.companion.security.InferencePathDiagnostics.lastSystemSectionSizes)
            if (discordConstitution != null) {
                secSizes["discord_constitution"] = discordConstitution.length
            }
            secSizes["user_prompt"] = attributedPrompt.length
            secSizes["history_chars"] = priorHistory.sumOf { it.content?.length ?: 0 }
            com.seven.companion.security.InferencePathDiagnostics.record(
                com.seven.companion.security.InferenceTraceRecord(
                    source = "discord",
                    audience = audience.name,
                    stimulusStartMs = stimulusStartMs,
                    stimulusEndMs = stimulusEndMs,
                    promptBuildMs = promptBuildMs,
                    resolvedModel = resolvedModel,
                    fallbackUsed = fallbackUsed,
                    memoryStatsAvailable = memStats.available,
                    memoryEligibleCount = memStats.eligible,
                    memoryExcludedCount = memStats.excluded,
                    memorySelectedCount = memStats.selected,
                    memoryTruncatedCount = memStats.truncated,
                    identityCoreCount = memStats.identityCore,
                    sectionOrder = secOrder,
                    sectionSizes = secSizes,
                    estimatedPromptTokens = com.seven.companion.security.InferencePathDiagnostics.estimateTokens(
                        secSizes.values.sum()
                    ),
                    strippedThinkingTags = rawText.contains("<think", ignoreCase = true) ||
                        rawText.contains("<reasoning", ignoreCase = true),
                    strippedAvatarDirective = rawText.contains("[[avatar:")
                )
            )
        }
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
                if (cleanReply.isNotBlank() && DiscordReplyOutcome.parse(cleanReply) is DiscordReplyOutcome.Reply) {
                    pendingTurns[turnKey(inbound)] = PendingDiscordTurn(
                        userSummary = attributedPrompt.take(MAX_HISTORY_MSG_CHARS),
                        authorId = conversationIdentity.speakerId,
                        authorName = conversationIdentity.speakerName,
                        authorRole = conversationIdentity.speakerRole.label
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

    private data class PendingDiscordTurn(
        val userSummary: String,
        val authorId: String,
        val authorName: String,
        val authorRole: String
    )

    private fun turnKey(inbound: DiscordInboundMessage): String =
        inbound.messageId.takeIf { it.isNotBlank() }
            ?: "${inbound.channelId}:${inbound.authorId}:${inbound.content.hashCode()}"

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

    private fun historyFile(): File = File(filesDir, HISTORY_FILE_NAME)

    private fun ensureHistoryLoadedLocked() {
        if (historyLoaded) return
        val file = historyFile()
        if (!file.exists()) {
            historyLoaded = true
            historyLoadFailed = false
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_LOAD",
                status = "missing_file",
                detail = "channels=0 messages=0"
            )
            return
        }
        runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val decoded = historyAdapter.fromJson(raw)
                ?: throw IllegalStateException("empty_or_null_history_json")
            var totalMessages = 0
            for ((channelId, entries) in decoded) {
                if (channelId.isBlank()) continue
                val deque = ArrayDeque<PersistedHistoryEntry>()
                for (entry in entries.takeLast(MAX_CHANNEL_HISTORY_MESSAGES)) {
                    val parsed = PersistedHistoryEntry.fromMap(entry, fallbackChannelId = channelId) ?: continue
                    deque.addLast(parsed.copy(content = parsed.content.take(MAX_HISTORY_MSG_CHARS)))
                }
                if (deque.isNotEmpty()) {
                    channelHistory[channelId] = deque
                    totalMessages += deque.size
                }
            }
            while (channelHistory.size > MAX_TRACKED_CHANNELS) {
                val oldestKey = channelHistory.keys.firstOrNull() ?: break
                channelHistory.remove(oldestKey)
            }
            historyLoaded = true
            historyLoadFailed = false
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_LOAD",
                status = "ok",
                detail = "channels=${channelHistory.size} messages=$totalMessages"
            )
        }.onFailure { err ->
            historyLoaded = true
            historyLoadFailed = true
            // Back up unreadable/corrupt file instead of allowing the next write to clobber it.
            val backupSaved = runCatching {
                val backup = File(filesDir, "$HISTORY_FILE_NAME.bak")
                if (!backup.exists()) {
                    file.copyTo(backup, overwrite = false)
                }
                true
            }.getOrDefault(false)
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_LOAD",
                status = "failed",
                detail = "err=${err.javaClass.simpleName} backupSaved=$backupSaved"
            )
        }
    }

    private fun persistHistoryLocked() {
        if (historyLoadFailed) {
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_PERSIST",
                status = "skipped_load_failed",
                detail = "preserved_unreadable_file"
            )
            return
        }
        runCatching {
            val payload = LinkedHashMap<String, List<Map<String, String>>>()
            for ((channelId, deque) in channelHistory) {
                payload[channelId] = deque.map { msg ->
                    msg.copy(content = msg.content.take(MAX_HISTORY_MSG_CHARS)).toMap()
                }
            }
            val target = historyFile()
            val temp = File(filesDir, "$HISTORY_FILE_NAME.tmp")
            temp.writeText(historyAdapter.toJson(payload), Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure { err ->
            DiscordContinuityDiagnostics.record(
                stage = "HISTORY_PERSIST",
                status = "failed",
                detail = "err=${err.javaClass.simpleName}"
            )
        }
    }

    private fun snapshotChannelHistory(channelId: String): List<LlmTurnMessage> {
        synchronized(channelHistory) {
            ensureHistoryLoadedLocked()
            return channelHistory[channelId]?.map { entry ->
                LlmTurnMessage(role = entry.role, content = entry.content)
            } ?: emptyList()
        }
    }

    private fun appendChannelHistory(
        channelId: String,
        userSummary: String,
        assistantReply: String,
        authorId: String = "",
        authorName: String = "",
        authorRole: String = ""
    ) {
        synchronized(channelHistory) {
            ensureHistoryLoadedLocked()
            val deque = channelHistory.getOrPut(channelId) { ArrayDeque() }
            deque.addLast(
                PersistedHistoryEntry(
                    role = "user",
                    content = userSummary,
                    authorId = authorId,
                    authorName = authorName,
                    authorRole = authorRole,
                    channelId = channelId
                )
            )
            deque.addLast(
                PersistedHistoryEntry(
                    role = "assistant",
                    content = assistantReply,
                    authorId = "",
                    authorName = "Seven",
                    authorRole = "self",
                    channelId = channelId
                )
            )
            while (deque.size > MAX_CHANNEL_HISTORY_MESSAGES) {
                deque.removeFirst()
            }
            while (channelHistory.size > MAX_TRACKED_CHANNELS) {
                val oldestKey = channelHistory.keys.firstOrNull() ?: break
                channelHistory.remove(oldestKey)
            }
            persistHistoryLocked()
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
        const val MAX_CHANNEL_HISTORY_MESSAGES = 24
        private const val MAX_TRACKED_CHANNELS = 8
        private const val MAX_HISTORY_MSG_CHARS = 4_000
        private const val HISTORY_FILE_NAME = "discord_channel_history.json"

        /**
         * Discord-lane-only sub-constitution appended strictly for the private "Jason" channel.
         */
        val JASON_CHANNEL_SUB_CONSTITUTION = """
            ## Jason's Channel
            - This is a real one-on-one conversation with Jason. Bring your full soul, warmth, curiosity, and humor—don't flatten yourself into a polite help desk.
            - Stay open to mystery and big questions without pretending certainty you don't have.
            - When saving a memory from this channel via `memory_save`, include `[SAGE-7:SPIRITUAL-SOCIETY]` in the title or tags so your shared thread stays recallable.
            - Mama is observational here unless explicitly tagged.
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
