package com.seven.companion.agent

import com.seven.companion.data.ChatMessageEntity
import com.seven.companion.data.EligibilityDecision
import com.seven.companion.data.JournalEntity
import com.seven.companion.data.MemoryAuditProjection
import com.seven.companion.data.MemoryAuditRunner
import com.seven.companion.data.MemoryAuditState
import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.SecurityContextPolicy
import com.seven.companion.ui.SevenViewModel

internal interface SevenGatewayBackend {
    fun isSending(): Boolean
    suspend fun messages(limit: Int = 50): List<ChatMessageEntity>
    fun memories(): List<MemoryEntity>
    suspend fun memoryAudit(): MemoryAuditState = MemoryAuditRunner.run(
        readRows = {
            memories().map {
                MemoryAuditProjection(
                    id = it.id,
                    provenance = it.provenance,
                    isQuarantined = it.isQuarantined,
                    pinned = it.pinned
                )
            }
        }
    )
    fun journals(): List<JournalEntity>
    fun cancelActiveChat()
    suspend fun sendChat(prompt: String): Result<String>
}

internal class ViewModelSevenGatewayBackend(private val vm: SevenViewModel) : SevenGatewayBackend {
    override fun isSending(): Boolean = vm.isSending.value
    override suspend fun messages(limit: Int): List<ChatMessageEntity> = vm.gatewayMessagesSnapshot(limit)
    override fun memories(): List<MemoryEntity> = vm.memories.value
    override suspend fun memoryAudit(): MemoryAuditState = vm.gatewayMemoryAudit()
    override fun journals(): List<JournalEntity> = vm.journals.value
    override fun cancelActiveChat() = vm.cancelActiveChatTurn()
    override suspend fun sendChat(prompt: String): Result<String> = vm.sendGatewayChat(prompt)
}

internal class AgentWorkspace(
    private val backend: SevenGatewayBackend,
    val breaker: AgentCircuitBreaker = AgentCircuitBreaker(onTrip = { backend.cancelActiveChat() }),
    private val onRevokeChatToken: ((String) -> String)? = null,
    private val ttlRemainingProvider: (() -> Long)? = null,
    private val lastIncidentLogProvider: (() -> String)? = null
) {
    private val tools = AgentTools()

    init {
        tools.tool(
            "memory_audit",
            "Read-only aggregate inventory of Seven's local memories table (counts only; no IDs, titles, bodies, or raw unknown labels).",
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            when (val state = backend.memoryAudit()) {
                is MemoryAuditState.Ready -> state.report.toAggregateJsonMap()
                is MemoryAuditState.Unavailable -> throw AgentError(
                    "audit_unavailable",
                    "Audit unavailable: ${state.safeReason}",
                    503
                )
                MemoryAuditState.Idle,
                MemoryAuditState.Loading -> throw AgentError(
                    "audit_unavailable",
                    "Audit unavailable: not_ready",
                    503
                )
            }
        }

        tools.tool(
            "status",
            "Inspect Seven's gateway scope, TTL, turn guard, and counts (never exposes secrets).",
            requiredScope = TokenScope.READ_CHAT
        ) { callerScope ->
            val snap = breaker.snapshot()
            json(
                "companion" to "Seven",
                "tokenScope" to callerScope.wireName,
                "ttlRemainingSec" to (ttlRemainingProvider?.invoke() ?: 0L),
                "isSending" to backend.isSending(),
                "messageCount" to backend.messages(60).size,
                "memoryCount" to backend.memories().size,
                "journalCount" to backend.journals().size,
                "lastIncidentLog" to (lastIncidentLogProvider?.invoke() ?: ""),
                "breaker" to json(
                    "turnsUsed" to snap.turnsUsed,
                    "maxTurns" to snap.maxTurns,
                    "burstCount" to snap.burstCount,
                    "burstLimit" to snap.burstLimit,
                    "tripped" to snap.tripped,
                    "tripReason" to snap.tripReason
                )
            )
        }

        tools.tool(
            "messages",
            "Read recent Seven chat messages.",
            count("limit", min = 1, max = 50, required = false),
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            val limit = optInt("limit", 20)
            json(
                "messages" to backend.messages(limit).takeLast(limit).map { m ->
                    json("id" to m.id, "role" to m.role, "content" to m.content, "timestamp" to m.timestamp)
                }
            )
        }

        tools.tool(
            "memories",
            "Read or search Seven's local Memory Vault (read-only).",
            string("query", required = false, max = 200),
            count("limit", min = 1, max = 50, required = false),
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            val q = optString("query", "").trim().lowercase()
            val limit = optInt("limit", 20)
            val rows = backend.memories()
                .filter { isRecallEligible(it.id, it.provenance, it.isQuarantined) }
                .filter {
                    q.isEmpty() || it.title.lowercase().contains(q) || it.body.lowercase().contains(q) || it.tags.lowercase().contains(q)
                }.take(limit)
            json(
                "memories" to rows.map { m ->
                    val decision = SecurityContextPolicy.evaluateEligibility(m.id, m.provenance, m.isQuarantined)
                    val body = if (decision is EligibilityDecision.IncludeAsLabeledTranscript) {
                        "[RAW TRANSCRIPT — NOT VERIFIED FACT] ${m.body}"
                    } else m.body
                    json("id" to m.id, "title" to m.title, "body" to body, "tags" to m.tags, "pinned" to m.pinned, "provenance" to m.provenance)
                }
            )
        }

        tools.tool(
            "journals",
            "Read recent Seven daily journal entries (read-only).",
            count("limit", min = 1, max = 30, required = false),
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            val limit = optInt("limit", 10)
            json(
                "journals" to backend.journals()
                    .filter { isRecallEligible(it.date, it.provenance, it.isQuarantined) }
                    .take(limit).map { j ->
                        val decision = SecurityContextPolicy.evaluateEligibility(j.date, j.provenance, j.isQuarantined)
                        val body = if (decision is EligibilityDecision.IncludeAsLabeledTranscript) {
                            "[RAW TRANSCRIPT — NOT VERIFIED FACT] ${j.body}"
                        } else j.body
                        json("date" to j.date, "title" to j.title, "body" to body, "updatedAt" to j.updatedAt, "provenance" to j.provenance)
                    }
            )
        }

        tools.tool(
            "send_chat",
            "Send a direct chat turn to Seven (loop-guarded, single-flight, no autonomous sensors).",
            string("prompt", required = true, max = 8_000),
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            if (backend.isSending()) throw AgentError("busy", "Seven is already replying.", 409)
            breaker.acquireTurn()
            val result = backend.sendChat(reqString("prompt"))
            result.fold(
                onSuccess = { reply ->
                    breaker.recordOutcome(true)
                    json("reply" to reply)
                },
                onFailure = { err ->
                    breaker.recordOutcome(false)
                    throw AgentError("chat_failed", err.message ?: "Chat turn failed.", 502)
                }
            )
        }

        tools.tool(
            "stop_chat",
            "Cancel an active Seven chat turn.",
            requiredScope = TokenScope.READ_CHAT
        ) { _ ->
            backend.cancelActiveChat()
            json("stopped" to true)
        }

        tools.tool(
            "revoke_chat_token",
            "Operator kill switch: hard-revoke ONLY the bridged chat_read token (instant 401).",
            string("reason", required = false, max = 120),
            requiredScope = TokenScope.ADMIN_CLI
        ) { _ ->
            val reason = optString("reason", "operator_yanked_chat").ifBlank { "operator_yanked_chat" }
            val logPath = onRevokeChatToken?.invoke(reason) ?: ""
            json("revoked" to true, "scope" to TokenScope.READ_CHAT.wireName, "incidentLog" to logPath)
        }
    }

    private fun isRecallEligible(id: String, provenance: String?, isQuarantined: Boolean): Boolean =
        SecurityContextPolicy.evaluateEligibility(id, provenance, isQuarantined) !is EligibilityDecision.Exclude

    suspend fun dispatch(request: Map<String, Any?>, callerScope: TokenScope = TokenScope.ADMIN_CLI): Map<String, Any?> =
        tools.dispatch(request, callerScope)
}
