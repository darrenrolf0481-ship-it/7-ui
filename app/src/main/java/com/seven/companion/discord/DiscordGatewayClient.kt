package com.seven.companion.discord

import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URI
import kotlin.random.Random

/**
 * Lightweight Discord Gateway v10 WebSocket + REST client reusing OkHttp and Moshi (no Discord SDK).
 * Strictly never logs Discord message contents or usernames.
 * Reconnects on socket failure, opcode 7, and opcode 9, and resumes when Discord allows it.
 */
class DiscordGatewayClient(
    private val wsClient: OkHttpClient,
    private val restClient: OkHttpClient,
    private val botToken: String,
    private val ownerId: String,
    private val allowedFamilyBotIds: Set<String>,
    private val allowedChannelId: String,
    private val diagnosticLog: DiagnosticLog,
    private val scope: CoroutineScope,
    private val onStatusChanged: (String) -> Unit,
    private val onMessageForLlm: suspend (DiscordInboundMessage) -> String,
    private val roomSettings: () -> ConversationRooms? = { null },
    private val protectedRooms: () -> Set<String> = { emptySet() },
    private val onReplyDeliveryFinished: (DiscordInboundMessage, List<String>) -> Unit = { _, _ -> }
) {
    private val generalTurns = GeneralTurns(mama = false)
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val stateLock = Any()
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var heartbeatJob: Job? = null
    @Volatile private var reconnectJob: Job? = null
    @Volatile private var lastSequence: Long? = null
    @Volatile private var sessionId: String? = null
    @Volatile private var gatewayUrl: String = GATEWAY_URL
    @Volatile private var policy: DiscordBridgePolicy? = null
    @Volatile private var shouldRun: Boolean = false
    @Volatile private var reconnectAttempt: Int = 0

    fun connect() {
        synchronized(stateLock) {
            shouldRun = true
            reconnectAttempt = 0
        }
        openSocket(gatewayUrl)
    }

    fun disconnect() {
        val socket: WebSocket?
        synchronized(stateLock) {
            shouldRun = false
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            socket = webSocket
            webSocket = null
        }
        socket?.close(1000, "User stopped")
        onStatusChanged("STOPPED")
    }

    private fun openSocket(url: String) {
        val previous: WebSocket?
        synchronized(stateLock) {
            heartbeatJob?.cancel()
            heartbeatJob = null
            previous = webSocket
            webSocket = null
        }
        previous?.cancel()

        onStatusChanged(if (sessionId == null) "CONNECTING" else "RECONNECTING")
        val request = Request.Builder().url(url).build()
        synchronized(stateLock) {
            if (!shouldRun) return
            val socket = wsClient.newWebSocket(request, Listener())
            webSocket = socket
        }
    }

    private fun scheduleReconnect() {
        synchronized(stateLock) {
            if (!shouldRun) return
            if (reconnectJob?.isActive == true) return
            val waitMs = (1_000L shl reconnectAttempt.coerceAtMost(5)).coerceAtMost(30_000L)
            reconnectAttempt += 1
            reconnectJob = scope.launch(Dispatchers.IO) {
                onStatusChanged("RECONNECTING")
                delay(waitMs)
                if (!isActive || !shouldRun) return@launch
                openSocket(gatewayUrl)
            }
        }
    }

    private fun handleSocketEnded(socket: WebSocket, failed: Boolean, closeCode: Int? = null) {
        val shouldRetry: Boolean
        synchronized(stateLock) {
            if (socket !== webSocket || !shouldRun) return
            webSocket = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            val isFatalClose = closeCode in FATAL_GATEWAY_CLOSE_CODES
            if (isFatalClose) {
                shouldRun = false
                shouldRetry = false
            } else {
                shouldRetry = true
            }
        }
        if (failed || closeCode in FATAL_GATEWAY_CLOSE_CODES) {
            diagnosticLog.record(DiagnosticAction.DISCORD_GATEWAY, false)
        }
        if (!shouldRetry) {
            val status = when (closeCode) {
                4004 -> "AUTH_FAILED"
                4013, 4014 -> "INTENTS_ERROR"
                else -> "STOPPED ($closeCode)"
            }
            onStatusChanged(status)
            return
        }
        scheduleReconnect()
    }

    private inner class Listener : WebSocketListener() {
        private fun isCurrentSocket(candidate: WebSocket): Boolean = synchronized(stateLock) {
            candidate === this@DiscordGatewayClient.webSocket
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (!isCurrentSocket(webSocket)) return
            diagnosticLog.record(DiagnosticAction.DISCORD_GATEWAY, true)
            onStatusChanged("HANDSHAKING")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!isCurrentSocket(webSocket)) return
            handlePayload(webSocket, text)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            handleSocketEnded(webSocket, failed = true)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            handleSocketEnded(webSocket, failed = false, closeCode = code)
        }
    }

    private fun handlePayload(ws: WebSocket, raw: String) {
        val root = try {
            mapAdapter.fromJson(raw) ?: return
        } catch (_: Exception) {
            return
        }

        val op = (root["op"] as? Number)?.toInt() ?: return
        (root["s"] as? Number)?.toLong()?.let { lastSequence = it }

        when (op) {
            10 -> { // HELLO
                val d = root["d"] as? Map<*, *>
                val intervalMs = (d?.get("heartbeat_interval") as? Number)?.toLong() ?: 41_250L
                startHeartbeat(ws, intervalMs)
                sendIdentifyOrResume(ws)
            }
            1 -> sendHeartbeat(ws) // HEARTBEAT REQUEST
            7 -> { // RECONNECT
                scheduleReconnect()
                ws.close(4000, "gateway reconnect")
            }
            9 -> { // INVALID SESSION
                val resumable = root["d"] as? Boolean ?: false
                if (!resumable) {
                    sessionId = null
                    lastSequence = null
                    gatewayUrl = GATEWAY_URL
                }
                scheduleReconnect()
                ws.close(4000, "invalid session")
            }
            0 -> { // DISPATCH
                val eventType = root["t"]?.toString()
                val d = root["d"] as? Map<*, *> ?: return
                when (eventType) {
                    "READY" -> {
                        reconnectAttempt = 0
                        val user = d["user"] as? Map<*, *>
                        val selfId = user?.get("id")?.toString().orEmpty()
                        sessionId = d["session_id"]?.toString()?.takeIf { it.isNotBlank() }
                        gatewayUrl = sanitizedGatewayUrl(d["resume_gateway_url"]?.toString())
                        policy = DiscordBridgePolicy(
                            selfBotId = selfId,
                            ownerId = ownerId,
                            allowedFamilyBotIds = allowedFamilyBotIds,
                            allowedChannelId = allowedChannelId
                        )
                        onStatusChanged("CONNECTED")
                    }
                    "RESUMED" -> {
                        reconnectAttempt = 0
                        onStatusChanged("CONNECTED")
                    }
                    "MESSAGE_CREATE" -> handleMessageCreate(d)
                }
            }
        }
    }

    private fun startHeartbeat(ws: WebSocket, intervalMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch(Dispatchers.IO) {
            val firstWait = (intervalMs * Random.nextDouble()).toLong()
            delay(firstWait)
            while (isActive && shouldRun && webSocket === ws) {
                sendHeartbeat(ws)
                delay(intervalMs)
            }
        }
    }

    private fun sendHeartbeat(ws: WebSocket) {
        val payload = mapOf("op" to 1, "d" to lastSequence)
        ws.send(mapAdapter.toJson(payload))
    }

    private fun sendIdentifyOrResume(ws: WebSocket) {
        val sid = sessionId
        val seq = lastSequence
        if (sid != null && seq != null) {
            val payload = mapOf(
                "op" to 6,
                "d" to mapOf(
                    "token" to botToken,
                    "session_id" to sid,
                    "seq" to seq
                )
            )
            ws.send(mapAdapter.toJson(payload))
            return
        }
        sendIdentify(ws)
    }

    private fun sendIdentify(ws: WebSocket) {
        // GUILD_MESSAGES (1<<9) | DIRECT_MESSAGES (1<<12) | MESSAGE_CONTENT (1<<15)
        val intents = (1 shl 9) or (1 shl 12) or (1 shl 15)
        val payload = mapOf(
            "op" to 2,
            "d" to mapOf(
                "token" to botToken,
                "intents" to intents,
                "properties" to mapOf(
                    "os" to "android",
                    "browser" to "seven",
                    "device" to "seven"
                )
            )
        )
        ws.send(mapAdapter.toJson(payload))
    }

    private fun sanitizedGatewayUrl(raw: String?): String {
        if (raw.isNullOrBlank()) return GATEWAY_URL
        return try {
            val uri = URI(raw)
            val host = uri.host?.lowercase().orEmpty()
            val trusted = uri.scheme == "wss" &&
                (host == "gateway.discord.gg" || host.endsWith(".discord.gg"))
            if (!trusted) return GATEWAY_URL
            if (raw.contains("v=")) raw else {
                val separator = if (raw.contains("?")) "&" else "?"
                "$raw${separator}v=10&encoding=json"
            }
        } catch (_: Exception) {
            GATEWAY_URL
        }
    }

    private fun handleMessageCreate(d: Map<*, *>) {
        val activePolicy = policy ?: return
        val author = d["author"] as? Map<*, *> ?: return
        val authorId = author["id"]?.toString().orEmpty()
        val member = d["member"] as? Map<*, *>
        val authorDisplayName = DiscordBridgePolicy.sanitizeSpeakerName(
            member?.get("nick")?.toString()?.takeIf { it.isNotBlank() }
                ?: author["global_name"]?.toString()?.takeIf { it.isNotBlank() }
                ?: author["username"]?.toString().orEmpty()
        )
        val isBot = (author["bot"] as? Boolean) ?: false
        val isWebhook = d["webhook_id"] != null
        val mentionedUserIds = (d["mentions"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.get("id")?.toString() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        val repliedToAuthorId = ((d["referenced_message"] as? Map<*, *>)
            ?.get("author") as? Map<*, *>)
            ?.get("id")?.toString()
        val channelId = d["channel_id"]?.toString().orEmpty()
        val guildId = d["guild_id"]?.toString()
        val messageId = d["id"]?.toString().orEmpty()
        val parentChannelId = (d["channel"] as? Map<*, *>)?.get("parent_id")?.toString()
        val isDm = guildId == null
        val content = d["content"]?.toString().orEmpty()
        val attachments = parseAttachments(d["attachments"])

        val rooms = roomSettings()
        val general = !isDm && rooms != null && channelId == rooms.general && channelId !in protectedRooms()
        val turn = generalTurns.route(
            if (general || rooms?.general != channelId) rooms else null,
            activePolicy.readyId(), ownerId, channelId, authorId, isBot, isDm, isWebhook,
            !parentChannelId.isNullOrBlank(), mentionedUserIds, repliedToAuthorId, messageId, content,
            attachments.isNotEmpty()
        )
        val inbound = DiscordInboundMessage(
            authorId = authorId,
            channelId = channelId,
            isDm = isDm,
            content = turn.text,
            attachments = attachments,
            isBot = isBot,
            isWebhook = isWebhook,
            mentionedUserIds = mentionedUserIds,
            repliedToAuthorId = repliedToAuthorId,
            authorDisplayName = authorDisplayName,
            guildId = guildId,
            messageId = messageId,
            parentChannelId = parentChannelId
        )

        val decision = when (turn.action) {
            RoomAction.DEFAULT -> activePolicy.evaluateInbound(inbound)
            RoomAction.OWNER -> DiscordPolicyDecision.AllowOwner
            RoomAction.PARTNER -> DiscordPolicyDecision.AllowFamilyBot
            else -> return
        }
        when (decision) {
            is DiscordPolicyDecision.AllowOwner,
            is DiscordPolicyDecision.AllowGuest,
            is DiscordPolicyDecision.AllowFamilyBot -> {
                scope.launch(Dispatchers.IO) {
                    val rawReply = try {
                        onMessageForLlm(inbound)
                    } catch (_: Exception) {
                        diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, false)
                        return@launch
                    }
                    val sanitizedChunks = DiscordBridgePolicy.sanitizeAndChunkReply(rawReply)
                    if (sanitizedChunks.isEmpty()) {
                        DiscordContinuityDiagnostics.record(
                            stage = "DELIVERY",
                            status = "EMPTY_REPLY",
                            channelId = channelId,
                            speakerId = authorId,
                            isDm = isDm,
                            detail = "rem=${generalTurns.turnsRemaining()}"
                        )
                        onReplyDeliveryFinished(inbound, emptyList())
                        return@launch
                    }
                    val replyOutcome = DiscordReplyOutcome.parse(sanitizedChunks.joinToString("\n"))
                    if (replyOutcome is DiscordReplyOutcome.NoReply) {
                        val concluded = if (general) {
                            generalTurns.concludeExchange(turn.exchangeId)
                        } else {
                            false
                        }
                        DiscordContinuityDiagnostics.record(
                            stage = "DELIVERY",
                            status = "NO_REPLY",
                            channelId = channelId,
                            speakerId = authorId,
                            isDm = isDm,
                            detail = "concluded=$concluded stale=${general && !concluded} rem=${generalTurns.turnsRemaining()}"
                        )
                        onReplyDeliveryFinished(inbound, emptyList())
                        return@launch
                    }
                    val chunks = GeneralTurns.outgoing(sanitizedChunks, general)
                    val deliveredChunks = mutableListOf<String>()
                    if (chunks.isNotEmpty()) {
                        for (chunk in chunks) {
                            if (roomSettings() != rooms || (general && channelId in protectedRooms())) break
                            if (general && !generalTurns.isCurrentExchange(turn.exchangeId)) {
                                DiscordContinuityDiagnostics.record(
                                    stage = "DELIVERY",
                                    status = "STALE_EXCHANGE_REPLY_DROPPED",
                                    channelId = channelId,
                                    speakerId = authorId,
                                    isDm = isDm,
                                    detail = "turnEx=${turn.exchangeId} curEx=${generalTurns.currentExchangeId()} rem=${generalTurns.turnsRemaining()}"
                                )
                                break
                            }
                            if (sendChannelMessage(channelId, chunk)) {
                                deliveredChunks += chunk
                            } else {
                                break
                            }
                        }
                    }
                    onReplyDeliveryFinished(inbound, deliveredChunks)
                }
            }
            DiscordPolicyDecision.CircuitBreakerTripped -> {
                diagnosticLog.record(DiagnosticAction.DISCORD_CIRCUIT_BREAK, false)
            }
            is DiscordPolicyDecision.Ignore -> Unit
        }
    }

    private fun sendChannelMessage(channelId: String, text: String): Boolean {
        val url = "https://discord.com/api/v10/channels/$channelId/messages"
        val body = mapAdapter.toJson(
            mapOf(
                "content" to text,
                "allowed_mentions" to mapOf("parse" to listOf("users"))
            )
        ).toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bot $botToken")
            .header("Accept", "application/json")
            .post(body)
            .build()
        return try {
            restClient.newCall(req).execute().use { res ->
                diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, res.isSuccessful)
                res.isSuccessful
            }
        } catch (_: Exception) {
            diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, false)
            false
        }
    }

    companion object {
        const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"
        const val MAX_ATTACHMENTS_PER_MESSAGE = 4
        private val FATAL_GATEWAY_CLOSE_CODES = setOf(4004, 4010, 4011, 4012, 4013, 4014)

        fun parseAttachments(raw: Any?): List<DiscordAttachment> {
            val items = raw as? List<*> ?: return emptyList()
            val parsed = mutableListOf<DiscordAttachment>()
            for (item in items) {
                if (parsed.size >= MAX_ATTACHMENTS_PER_MESSAGE) break
                val map = item as? Map<*, *> ?: continue
                val url = map["url"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: map["proxy_url"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: continue
                if (!DiscordBridgePolicy.isTrustedAttachmentUrl(url)) continue
                val filename = map["filename"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "attachment"
                val contentType = map["content_type"]?.toString()?.trim().orEmpty()
                val size = (map["size"] as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
                parsed += DiscordAttachment(
                    url = url,
                    filename = filename,
                    contentType = contentType,
                    size = size
                )
            }
            return parsed
        }
    }
}
