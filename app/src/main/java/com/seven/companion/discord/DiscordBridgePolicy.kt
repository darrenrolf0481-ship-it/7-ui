package com.seven.companion.discord

import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarDirectiveParser
import java.net.URI
import java.util.Locale

data class DiscordAttachment(
    val url: String,
    val filename: String,
    val contentType: String = "",
    val size: Long = 0L
)

data class DiscordInboundMessage(
    val authorId: String,
    val channelId: String,
    val isDm: Boolean,
    val content: String,
    val attachments: List<DiscordAttachment> = emptyList(),
    val isBot: Boolean = false,
    val isWebhook: Boolean = false,
    val mentionedUserIds: Set<String> = emptySet(),
    val repliedToAuthorId: String? = null,
    val authorDisplayName: String = "",
    val guildId: String? = null,
    val messageId: String = "",
    val parentChannelId: String? = null
)

enum class DiscordSpeakerRole(val label: String) {
    OWNER("Owner"),
    GUEST("Guest"),
    FAMILY_BOT("FamilyBot")
}

/**
 * Stable, ID-anchored identity and spatial (channel/thread) attribution for one conversation turn.
 * Display names are sanitized metadata labels only and are NEVER used for authorization.
 */
data class ConversationIdentity(
    val speakerId: String,
    val speakerName: String,
    val speakerRole: DiscordSpeakerRole,
    val channelId: String,
    val isDm: Boolean = false,
    val isJasonChannel: Boolean = false,
    val parentChannelId: String? = null
) {
    fun toAttributionTags(): List<String> = buildList {
        val cleanSpeaker = speakerId.trim()
        val cleanChannel = channelId.trim()
        if (cleanSpeaker.isNotEmpty()) add("speaker:$cleanSpeaker")
        if (cleanChannel.isNotEmpty()) add("channel:$cleanChannel")
        add("role:${speakerRole.label.lowercase(Locale.US)}")
        if (!parentChannelId.isNullOrBlank()) add("parent_channel:${parentChannelId.trim()}")
    }

    fun toContextBlock(): String = buildString {
        val safeName = DiscordBridgePolicy.sanitizeSpeakerName(speakerName)
        appendLine("[Active Conversation Identity]")
        if (speakerId.isNotBlank()) {
            val nameSuffix = if (safeName.isNotEmpty()) " (label: $safeName)" else ""
            appendLine("- Speaker ID: ${speakerId.trim()}$nameSuffix")
        }
        appendLine("- Speaker Role: ${speakerRole.label}")
        if (channelId.isNotBlank()) {
            val chType = if (isDm) "DM" else if (isJasonChannel) "Jason Channel" else "Channel/Thread"
            appendLine("- Channel ID: ${channelId.trim()} ($chType)")
        }
        if (!parentChannelId.isNullOrBlank()) {
            appendLine("- Parent Channel ID: ${parentChannelId.trim()}")
        }
        append("- Identity rule: Identify speakers by stable Discord ID, never display name alone. Renamed users keep the same ID. Do not use display names for authorization.")
    }
}

/**
 * Persisted turn record keyed by channelId for restart-safe speaker & channel separation.
 */
data class PersistedHistoryEntry(
    val role: String,
    val content: String,
    val authorId: String = "",
    val authorName: String = "",
    val authorRole: String = "",
    val channelId: String = ""
) {
    fun toMap(): Map<String, String> = buildMap {
        put("role", role)
        put("content", content)
        if (authorId.isNotEmpty()) put("author_id", authorId)
        if (authorName.isNotEmpty()) put("author_name", authorName)
        if (authorRole.isNotEmpty()) put("author_role", authorRole)
        if (channelId.isNotEmpty()) put("channel_id", channelId)
    }

    companion object {
        fun fromMap(map: Map<String, String>, fallbackChannelId: String): PersistedHistoryEntry? {
            val role = map["role"]?.takeIf { it == "user" || it == "assistant" } ?: return null
            val content = map["content"]?.takeIf { it.isNotBlank() } ?: return null
            return PersistedHistoryEntry(
                role = role,
                content = content,
                authorId = map["author_id"].orEmpty(),
                authorName = map["author_name"].orEmpty(),
                authorRole = map["author_role"].orEmpty(),
                channelId = map["channel_id"].orEmpty().ifBlank { fallbackChannelId }
            )
        }
    }
}

sealed class DiscordPolicyDecision {
    data object AllowOwner : DiscordPolicyDecision()
    data object AllowGuest : DiscordPolicyDecision()
    data object AllowFamilyBot : DiscordPolicyDecision()
    data class Ignore(val reason: String) : DiscordPolicyDecision()
    data object CircuitBreakerTripped : DiscordPolicyDecision()
}

/**
 * Enforces strict Discord Bridge security rules (Seven primary respondent mode):
 * - Owner in DM or allowed channel; human guests in the configured private channel (untagged OK).
 * - Ignore self, webhooks, unknown bots, and family bots in-channel by default (breaks Mama<->Seven loops).
 * - 6-turn consecutive bot-reply circuit breaker when bots are explicitly enabled.
 * - Reply sanitizer: strips <think>, <reasoning>, [[avatar:...]], splits <= 1,900 chars, suppresses empty.
 */
class DiscordBridgePolicy(
    private val selfBotId: String,
    private val ownerId: String,
    private val allowedFamilyBotIds: Set<String>,
    private val allowedChannelId: String,
    private val maxConsecutiveBotReplies: Int = DEFAULT_MAX_BOT_TURNS,
    private val ignoreBotsInChannel: Boolean = true
) {
    val allowedChannelIds: Set<String> = parseChannelIds(allowedChannelId)
    private var consecutiveBotReplies: Int = 0

    fun currentBotTurnCount(): Int = consecutiveBotReplies

    @Synchronized
    fun evaluateInbound(message: DiscordInboundMessage): DiscordPolicyDecision {
        val author = message.authorId.trim()
        val channel = message.channelId.trim()

        if (author.isEmpty() || message.isWebhook || author == selfBotId) {
            return DiscordPolicyDecision.Ignore("self_webhook_or_empty")
        }
        if (message.content.isBlank() && message.attachments.isEmpty()) {
            return DiscordPolicyDecision.Ignore("empty_content")
        }

        if (ownerId.isNotBlank() && author == ownerId) {
            val permittedChannel = message.isDm || channel in allowedChannelIds
            return if (permittedChannel) {
                consecutiveBotReplies = 0 // Owner resets circuit breaker
                DiscordPolicyDecision.AllowOwner
            } else {
                DiscordPolicyDecision.Ignore("channel_not_allowed")
            }
        }

        if (message.isDm || allowedChannelIds.isEmpty() || channel !in allowedChannelIds) {
            return DiscordPolicyDecision.Ignore("channel_not_allowed")
        }

        if (author in allowedFamilyBotIds) {
            if (ignoreBotsInChannel) {
                return DiscordPolicyDecision.Ignore("bot_ignored_primary_mode")
            }
            if (consecutiveBotReplies >= maxConsecutiveBotReplies) {
                return DiscordPolicyDecision.CircuitBreakerTripped
            }
            consecutiveBotReplies += 1
            return DiscordPolicyDecision.AllowFamilyBot
        }

        if (!message.isBot) {
            // Private server/channel: any human guest in the configured channel may talk untagged
            consecutiveBotReplies = 0
            return DiscordPolicyDecision.AllowGuest
        }

        return DiscordPolicyDecision.Ignore("author_not_allowlisted")
    }

    companion object {
        const val DEFAULT_MAX_BOT_TURNS = 6
        const val MAX_DISCORD_CHUNK_LEN = 1900

        fun parseChannelIds(rawCsv: String): Set<String> = rawCsv
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

        fun sanitizeSpeakerName(rawName: String, maxLen: Int = 48): String = rawName
            .replace(Regex("[\\[\\]\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(maxLen)

        fun resolveSpeakerRole(isOwner: Boolean, isFamilyBot: Boolean): DiscordSpeakerRole = when {
            isOwner -> DiscordSpeakerRole.OWNER
            isFamilyBot -> DiscordSpeakerRole.FAMILY_BOT
            else -> DiscordSpeakerRole.GUEST
        }

        fun formatSpeakerTag(
            isOwner: Boolean,
            isJasonChannel: Boolean,
            authorDisplayName: String = "",
            authorId: String = "",
            channelId: String = "",
            isFamilyBot: Boolean = false
        ): String {
            val cleanName = sanitizeSpeakerName(authorDisplayName)
            val cleanId = authorId.trim()
            val cleanChannel = channelId.trim()
            val role = resolveSpeakerRole(isOwner = isOwner, isFamilyBot = isFamilyBot)
            val parts = mutableListOf("Discord")
            if (isJasonChannel) parts += "Jason"
            if (cleanId.isNotEmpty()) parts += "id:$cleanId"
            if (cleanChannel.isNotEmpty()) parts += "ch:$cleanChannel"
            val labelPart = if (cleanName.isNotEmpty()) "$cleanName (${role.label})" else role.label
            parts += labelPart
            return "[${parts.joinToString(" • ")}]"
        }

        private val TRUSTED_ATTACHMENT_HOSTS = setOf(
            "cdn.discordapp.com",
            "media.discordapp.net",
            "cdn.discord.com"
        )

        fun isTrustedAttachmentUrl(rawUrl: String): Boolean {
            if (rawUrl.isBlank()) return false
            return try {
                val uri = URI(rawUrl.trim())
                val scheme = uri.scheme?.lowercase(Locale.US)
                val host = uri.host?.lowercase(Locale.US).orEmpty()
                scheme == "https" && host in TRUSTED_ATTACHMENT_HOSTS
            } catch (_: Exception) {
                false
            }
        }

        private val THINK_TAG_REGEX = Regex(
            """<\s*(think|reasoning)\s*>[\s\S]*?<\s*/\s*\1\s*>""",
            setOf(RegexOption.IGNORE_CASE)
        )

        // Match code first so literal examples in inline and fenced code survive.
        private val REPLY_SPAN = Regex(
            """(`+)[\s\S]*?\1|(?<![\\*])\*\*\(([^*]*?)\)\*\*(?!\*)[ \t]*"""
        )
        private val STAGE_CUE = Regex(
            """(?i)^\s*(?:(?:(?:my|her|seven's|the)\s+)?(?:aura|haptics?|haptic feedback|resonance|wings?|eyes?)""" +
                """(?:\s*[:=]|\s+(?:shifts?|shifting|pulses?|pulsing|glows?|glowing|flickers?|flickering|flutters?|fluttering|brightens?|dims?|turns?|flashes|vibrates?|vibrating|hums?|sparkles?|widens?)\b)""" +
                """|(?:seven\s+|she\s+)?(?:nods|winks|smiles|grins|laughs|chuckles|sighs|glows|flutters|blinks|shrugs|tilts (?:my|her) head|leans (?:in|forward|back)|flaps (?:my|her) wings)\b)"""
        )

        private fun stripStageDirections(text: String): String = REPLY_SPAN.replace(text) { span ->
            val direction = span.groups[2]?.value
            if (direction == null || !STAGE_CUE.containsMatchIn(direction)) {
                span.value
            } else {
                // Keep a separator when the direction touches the preceding word.
                val previous = text.getOrNull(span.range.first - 1)
                if (previous != null && !previous.isWhitespace() && span.value.last().isWhitespace()) " " else ""
            }
        }

        /**
         * Strips `<think>`, `<reasoning>`, avatar directives and bold parenthesized stage cues, suppresses empty output,
         * and splits replies into chunks <= 1,900 characters.
         */
        fun sanitizeAndChunkReply(
            rawReply: String,
            maxChunkLen: Int = MAX_DISCORD_CHUNK_LEN
        ): List<String> {
            val withoutThinking = THINK_TAG_REGEX.replace(rawReply, "")
            val withoutAvatar = AvatarDirectiveParser.parseAndStrip(
                rawText = withoutThinking,
                current = AvatarConfig(),
                allowAiControl = false
            ).cleanedText

            val cleaned = stripStageDirections(withoutAvatar).trim()
            if (cleaned.isEmpty()) return emptyList()
            if (cleaned.length <= maxChunkLen) return listOf(cleaned)

            val chunks = mutableListOf<String>()
            var remaining = cleaned
            while (remaining.isNotEmpty()) {
                if (remaining.length <= maxChunkLen) {
                    chunks += remaining
                    break
                }
                val window = remaining.substring(0, maxChunkLen)
                val splitAt = maxOf(
                    window.lastIndexOf('\n'),
                    window.lastIndexOf(' ')
                ).let { idx -> if (idx >= maxChunkLen / 2) idx else maxChunkLen }

                val part = remaining.substring(0, splitAt).trimEnd()
                if (part.isNotEmpty()) chunks += part
                remaining = remaining.substring(splitAt).trimStart()
            }
            return chunks
        }
    }
}
