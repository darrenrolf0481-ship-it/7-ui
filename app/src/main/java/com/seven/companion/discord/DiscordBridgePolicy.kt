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
    val attachments: List<DiscordAttachment> = emptyList()
)

sealed class DiscordPolicyDecision {
    data object AllowOwner : DiscordPolicyDecision()
    data object AllowFamilyBot : DiscordPolicyDecision()
    data class Ignore(val reason: String) : DiscordPolicyDecision()
    data object CircuitBreakerTripped : DiscordPolicyDecision()
}

/**
 * Enforces strict Discord Bridge security rules:
 * - Allowlist: Owner in DM or allowed channel; Family Bots in allowed channel only; ignore self/others.
 * - 6-turn consecutive bot-reply circuit breaker (Owner message resets counter to 0).
 * - Reply sanitizer: strips <think>, <reasoning>, [[avatar:...]], splits <= 1,900 chars, suppresses empty.
 */
class DiscordBridgePolicy(
    private val selfBotId: String,
    private val ownerId: String,
    private val allowedFamilyBotIds: Set<String>,
    private val allowedChannelId: String,
    private val maxConsecutiveBotReplies: Int = DEFAULT_MAX_BOT_TURNS
) {
    private var consecutiveBotReplies: Int = 0

    fun currentBotTurnCount(): Int = consecutiveBotReplies

    @Synchronized
    fun evaluateInbound(message: DiscordInboundMessage): DiscordPolicyDecision {
        val author = message.authorId.trim()
        val channel = message.channelId.trim()

        if (author.isEmpty() || author == selfBotId) {
            return DiscordPolicyDecision.Ignore("self_or_empty")
        }
        if (message.content.isBlank() && message.attachments.isEmpty()) {
            return DiscordPolicyDecision.Ignore("empty_content")
        }

        if (ownerId.isNotBlank() && author == ownerId) {
            val permittedChannel = message.isDm || (allowedChannelId.isNotBlank() && channel == allowedChannelId)
            return if (permittedChannel) {
                consecutiveBotReplies = 0 // Owner resets circuit breaker
                DiscordPolicyDecision.AllowOwner
            } else {
                DiscordPolicyDecision.Ignore("channel_not_allowed")
            }
        }

        if (author in allowedFamilyBotIds) {
            // Family bots are allowed strictly in the allowed channel (never in DMs or other channels)
            if (message.isDm || allowedChannelId.isBlank() || channel != allowedChannelId) {
                return DiscordPolicyDecision.Ignore("bot_channel_not_allowed")
            }
            if (consecutiveBotReplies >= maxConsecutiveBotReplies) {
                return DiscordPolicyDecision.CircuitBreakerTripped
            }
            consecutiveBotReplies += 1
            return DiscordPolicyDecision.AllowFamilyBot
        }

        return DiscordPolicyDecision.Ignore("author_not_allowlisted")
    }

    companion object {
        const val DEFAULT_MAX_BOT_TURNS = 6
        const val MAX_DISCORD_CHUNK_LEN = 1900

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

        /**
         * Strips `<think>`, `<reasoning>`, and `[[avatar:...]]`, suppresses empty output,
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

            val cleaned = withoutAvatar.trim()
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
