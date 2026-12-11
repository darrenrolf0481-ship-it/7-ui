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

/**
 * Lightweight Discord Gateway v10 WebSocket + REST client reusing OkHttp and Moshi (no Discord SDK).
 * Strictly never logs Discord message contents or usernames.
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
    private val onMessageForLlm: suspend (DiscordInboundMessage) -> String
) {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private var webSocket: WebSocket? = null
    private var heartbeatJob: Job? = null
    private var lastSequence: Long? = null
    private var policy: DiscordBridgePolicy? = null

    fun connect() {
        val request = Request.Builder()
            .url(GATEWAY_URL)
            .build()

        onStatusChanged("CONNECTING")
        webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                diagnosticLog.record(DiagnosticAction.DISCORD_GATEWAY, true)
                onStatusChanged("HANDSHAKING")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handlePayload(webSocket, text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                diagnosticLog.record(DiagnosticAction.DISCORD_GATEWAY, false)
                heartbeatJob?.cancel()
                onStatusChanged("DISCONNECTED")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                heartbeatJob?.cancel()
                onStatusChanged("STOPPED")
            }
        })
    }

    fun disconnect() {
        heartbeatJob?.cancel()
        webSocket?.close(1000, "User stopped")
        webSocket = null
        onStatusChanged("STOPPED")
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
                sendIdentify(ws)
            }
            1 -> { // HEARTBEAT REQUEST
                sendHeartbeat(ws)
            }
            0 -> { // DISPATCH
                val eventType = root["t"]?.toString()
                val d = root["d"] as? Map<*, *> ?: return
                when (eventType) {
                    "READY" -> {
                        val user = d["user"] as? Map<*, *>
                        val selfId = user?.get("id")?.toString().orEmpty()
                        policy = DiscordBridgePolicy(
                            selfBotId = selfId,
                            ownerId = ownerId,
                            allowedFamilyBotIds = allowedFamilyBotIds,
                            allowedChannelId = allowedChannelId
                        )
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
            while (isActive) {
                delay(intervalMs)
                sendHeartbeat(ws)
            }
        }
    }

    private fun sendHeartbeat(ws: WebSocket) {
        val payload = mapOf("op" to 1, "d" to lastSequence)
        ws.send(mapAdapter.toJson(payload))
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

    private fun handleMessageCreate(d: Map<*, *>) {
        val activePolicy = policy ?: return
        val author = d["author"] as? Map<*, *> ?: return
        val authorId = author["id"]?.toString().orEmpty()
        val channelId = d["channel_id"]?.toString().orEmpty()
        val isDm = d["guild_id"] == null
        val content = d["content"]?.toString().orEmpty()

        val inbound = DiscordInboundMessage(
            authorId = authorId,
            channelId = channelId,
            isDm = isDm,
            content = content
        )

        when (activePolicy.evaluateInbound(inbound)) {
            is DiscordPolicyDecision.AllowOwner,
            is DiscordPolicyDecision.AllowFamilyBot -> {
                scope.launch(Dispatchers.IO) {
                    val rawReply = try {
                        onMessageForLlm(inbound)
                    } catch (_: Exception) {
                        diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, false)
                        return@launch
                    }
                    val chunks = DiscordBridgePolicy.sanitizeAndChunkReply(rawReply)
                    if (chunks.isEmpty()) return@launch
                    for (chunk in chunks) {
                        sendChannelMessage(channelId, chunk)
                    }
                }
            }
            DiscordPolicyDecision.CircuitBreakerTripped -> {
                diagnosticLog.record(DiagnosticAction.DISCORD_CIRCUIT_BREAK, false)
            }
            is DiscordPolicyDecision.Ignore -> Unit
        }
    }

    private fun sendChannelMessage(channelId: String, text: String) {
        val url = "https://discord.com/api/v10/channels/$channelId/messages"
        val body = mapAdapter.toJson(mapOf("content" to text)).toRequestBody(jsonMediaType)
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bot $botToken")
            .header("Accept", "application/json")
            .post(body)
            .build()
        try {
            restClient.newCall(req).execute().use { res ->
                diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, res.isSuccessful)
            }
        } catch (_: Exception) {
            diagnosticLog.record(DiagnosticAction.DISCORD_REPLY, false)
        }
    }

    companion object {
        const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"
    }
}
