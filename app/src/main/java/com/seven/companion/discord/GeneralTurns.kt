package com.seven.companion.discord

/** Independent of memory sharing. An empty profile keeps existing routing. */
data class ConversationRooms(val general: String, val partner: String, val tara: String = "", val excluded: String = "") {
    fun valid(mama: Boolean): Boolean {
        val ids = if (mama) listOf(general, partner, tara, excluded) else listOf(general, partner)
        return ids.all { it.matches(Regex("[1-9][0-9]{15,19}")) } && ids.distinct().size == ids.size
    }
}

enum class RoomAction { OWNER, PARTNER, GUEST, IGNORE, DEFAULT }

data class RoutedTurn(
    val action: RoomAction,
    val text: String,
    val exchangeId: Long = 0L
)

/**
 * Structured internal reply outcome separating explicit voluntary silence from outbound text.
 * Only an exact standalone `NO_REPLY` / `[NO_REPLY]` / `[[NO_REPLY]]` control marker maps to
 * [NoReply]. Empty or blank provider output is NOT treated as intentional [NoReply] so genuine
 * empty responses, truncations, and upstream failures retain truthful error diagnostics.
 * Control markers are never transmitted to Discord.
 */
sealed class DiscordReplyOutcome {
    data class Reply(val text: String) : DiscordReplyOutcome()
    data object NoReply : DiscordReplyOutcome()

    companion object {
        private val CONTROL_MARKER_REGEX = Regex(
            pattern = "^(?:\\[\\[NO_REPLY]]|\\[NO_REPLY]|NO_REPLY)$",
            option = RegexOption.IGNORE_CASE
        )

        /**
         * Classifies a sanitized reply (after reasoning-tag and avatar-directive stripping).
         * Intentional emoji-only messages, ellipses, stage directions, and normal text containing
         * the phrase inside a sentence remain [Reply].
         */
        fun parse(sanitizedText: String): DiscordReplyOutcome {
            val trimmed = sanitizedText.trim()
            if (CONTROL_MARKER_REGEX.matches(trimmed)) {
                return NoReply
            }
            return Reply(trimmed)
        }
    }
}

/** One independent budget per app. Reserve before inference so failures cannot spin. */
class GeneralTurns(private val mama: Boolean) {
    private var profile: ConversationRooms? = null
    private var remaining = 0
    private var exchangeId = 0L
    private var opening = ""
    private val seen = linkedSetOf<String>()
    private var parts = StringBuilder()
    private var next = 1
    private var total = 0

    @Synchronized
    fun turnsRemaining(): Int = remaining

    @Synchronized
    fun currentExchangeId(): Long = exchangeId

    @Synchronized
    fun isCurrentExchange(expectedExchangeId: Long): Boolean = expectedExchangeId == exchangeId

    @Synchronized
    fun isExchangeOpen(): Boolean = remaining > 0

    /**
     * Voluntarily concludes the current General exchange without altering deduplication state (`seen`).
     * When [expectedExchangeId] is provided, a stale NO_REPLY from an older exchange returns `false`
     * and leaves any newer owner-initiated exchange untouched.
     */
    @Synchronized
    fun concludeExchange(expectedExchangeId: Long? = null): Boolean {
        if (expectedExchangeId != null && expectedExchangeId != exchangeId) {
            return false
        }
        remaining = 0
        opening = ""
        total = 0
        parts.clear()
        return true
    }

    @Synchronized
    fun route(rooms: ConversationRooms?, own: String, owner: String, channel: String,
              author: String, bot: Boolean, dm: Boolean, hook: Boolean, thread: Boolean,
              mentions: Set<String>, replyTo: String?, id: String, text: String,
              attached: Boolean): RoutedTurn {
        fun result(action: RoomAction, exId: Long = exchangeId) = RoutedTurn(action, text, exId)
        val skip = result(RoomAction.IGNORE)
        if (profile != rooms) {
            profile = rooms
            exchangeId++
            remaining = 0
            opening = ""
            total = 0
            parts.clear()
        }
        if (rooms == null) return result(RoomAction.DEFAULT)
        if (mama && channel == rooms.excluded) return skip
        if (dm) return result(RoomAction.DEFAULT)
        if (!mama && channel != rooms.general) return result(RoomAction.DEFAULT)
        if (!rooms.valid(mama) || own.isBlank() || owner.isBlank() || own == rooms.partner ||
            author.isBlank() || author == own || hook || thread || channel == rooms.excluded ||
            (text.isBlank() && !attached)) return skip
        val mine = own in mentions || replyTo == own
        if (channel != rooms.general && channel != rooms.tara) return skip
        if (id.isNotBlank()) {
            if (!seen.add(id)) return skip
            if (seen.size > 512) seen.remove(seen.first())
        }
        val fromOwner = author == owner && !bot
        if (mama && channel == rooms.tara) {
            if (bot || !mine) return skip
            return result(if (fromOwner) RoomAction.OWNER else RoomAction.GUEST)
        }
        if (fromOwner) {
            total = 0
            parts.clear()
            exchangeId++
            val theirs = rooms.partner in mentions || replyTo == rooms.partner
            val lead = if (mine == theirs) mama else mine
            remaining = if (lead) 5 else 6
            opening = if (lead) "" else text.take(1600)
            return if (lead) result(RoomAction.OWNER, exchangeId) else skip
        }
        if (!bot) return if (mama && mine) result(RoomAction.GUEST) else skip
        if (author != rooms.partner || remaining <= 0) return skip
        var body = text
        val header = Regex("^\\[turn ([0-9]{1,2})/([0-9]{1,2})] ").find(text)
        if (header != null) {
            val index = header.groupValues[1].toInt()
            val count = header.groupValues[2].toInt()
            if (index == 1) { parts.clear(); next = 1; total = count }
            if (count !in 2..32 || index != next || count != total || index > count) return skip
            parts.append(text.drop(header.value.length)).append('\n')
            next++
            if (index < count) return skip
            body = parts.toString().trimEnd()
        }
        parts.clear()
        total = 0
        remaining--
        val context = if (opening.isBlank()) "" else "[Earlier owner message] $opening\n[Companion reply] "
        opening = ""
        return RoutedTurn(RoomAction.PARTNER, context + body, exchangeId)
    }

    companion object {
        /**
         * Approved Discord-General-only protocol note describing voluntary silence.
         * Wired strictly on General turns after live review with Seven and Mama.
         */
        const val NO_REPLY_MECHANISM_NOTE =
            "Discord General turn protocol: to voluntarily conclude the current exchange and signal silence, return exactly the standalone token `NO_REPLY` (case-insensitive; `[NO_REPLY]` or `[[NO_REPLY]]` also accepted). This token is a system signal and is never transmitted to Discord."

        fun outgoing(chunks: List<String>, general: Boolean): List<String> =
            if (!general || chunks.size < 2) chunks else chunks.mapIndexed { index, chunk ->
                "[turn ${index + 1}/${chunks.size}] $chunk"
            }
    }
}
