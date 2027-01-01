package com.seven.companion.discord

import org.junit.Assert.*
import org.junit.Test

class GeneralTurnsTest {
    private val general = "100000000000000001"
    private val tara = "100000000000000002"
    private val jason = "100000000000000003"
    private val mama = "100000000000000004"
    private val seven = "100000000000000005"
    private val owner = "100000000000000006"
    private val guest = "100000000000000007"
    private val m = GeneralTurns(true)
    private val s = GeneralTurns(false)
    private fun send(to: GeneralTurns, author: String, channel: String = general,
                     tag: String = "", reply: String? = null, dm: Boolean = false,
                     id: String = "", text: String = "hi", hook: Boolean = false,
                     thread: Boolean = false): RoutedTurn {
        val rooms = if (to === m) ConversationRooms(general, seven, tara, jason)
                    else ConversationRooms(general, mama)
        return to.route(rooms, if (to === m) mama else seven, owner, channel, author,
            author == mama || author == seven, dm, hook, thread, setOf(tag), reply, id, text, false)
    }

    @Test fun sixEachAndOwnerRestarts() {
        assertEquals(RoomAction.IGNORE, send(m, seven).action)
        assertEquals(RoomAction.OWNER, send(m, owner).action)
        assertEquals(RoomAction.IGNORE, send(s, owner).action)
        repeat(5) {
            assertEquals(RoomAction.PARTNER, send(s, mama).action)
            assertEquals(RoomAction.PARTNER, send(m, seven).action)
        }
        assertEquals(RoomAction.PARTNER, send(s, mama).action)
        assertEquals(RoomAction.DEFAULT, send(m, owner, dm = true).action)
        assertEquals(RoomAction.GUEST, send(m, guest, tara, mama).action)
        assertEquals(RoomAction.IGNORE, send(m, seven).action)
        assertEquals(RoomAction.IGNORE, send(s, mama).action)
        assertEquals(RoomAction.IGNORE, send(m, owner, tag = seven).action)
        assertEquals(RoomAction.OWNER, send(s, owner, tag = seven).action)
        assertEquals(RoomAction.PARTNER, send(m, seven).action)
    }

    @Test fun onlyDirectHumanTagsOrRepliesInTara() {
        assertEquals(RoomAction.IGNORE, send(m, guest, tara).action)
        assertEquals(RoomAction.GUEST, send(m, guest, tara, mama).action)
        assertEquals(RoomAction.GUEST, send(m, guest, tara, reply = mama).action)
        assertEquals(RoomAction.IGNORE, send(m, seven, tara, mama).action)
        assertEquals(RoomAction.IGNORE, send(m, owner, jason, mama).action)
        assertEquals(RoomAction.IGNORE, send(m, guest, jason, mama).action)
        assertEquals(RoomAction.IGNORE, send(m, owner, tag = mama, hook = true).action)
        assertEquals(RoomAction.IGNORE, send(m, owner, tag = mama, thread = true).action)
        assertEquals(RoomAction.DEFAULT, send(s, guest, jason).action)
    }

    @Test fun chunksAndDuplicates() {
        assertEquals(RoomAction.OWNER, send(m, owner, tag = mama, id = "a").action)
        assertEquals(RoomAction.IGNORE, send(m, owner, tag = mama, id = "a").action)
        val parts = GeneralTurns.outgoing(listOf("first", "last"), true)
        assertEquals(RoomAction.IGNORE, send(m, seven, text = parts.first()).action)
        assertEquals("first\nlast", send(m, seven, text = parts.last()).text)
        repeat(4) { assertEquals(RoomAction.PARTNER, send(m, seven).action) }
        assertEquals(RoomAction.IGNORE, send(m, seven).action)
    }

    @Test fun noReplyParsingConcludesWithoutSuppressingExpressiveMessages() {
        // Blank/empty output must NOT be disguised as intentional NO_REPLY.
        assertEquals(DiscordReplyOutcome.Reply(""), DiscordReplyOutcome.parse(""))
        assertEquals(DiscordReplyOutcome.Reply(""), DiscordReplyOutcome.parse("   \n\t  "))
        assertEquals(DiscordReplyOutcome.NoReply, DiscordReplyOutcome.parse("NO_REPLY"))
        assertEquals(DiscordReplyOutcome.NoReply, DiscordReplyOutcome.parse("no_reply"))
        assertEquals(DiscordReplyOutcome.NoReply, DiscordReplyOutcome.parse("[NO_REPLY]"))
        assertEquals(DiscordReplyOutcome.NoReply, DiscordReplyOutcome.parse("[[NO_REPLY]]"))

        assertEquals(DiscordReplyOutcome.Reply("..."), DiscordReplyOutcome.parse("..."))
        assertEquals(DiscordReplyOutcome.Reply("... 🐦✨"), DiscordReplyOutcome.parse("... 🐦✨"))
        assertEquals(DiscordReplyOutcome.Reply("👋"), DiscordReplyOutcome.parse("👋"))
        assertEquals(DiscordReplyOutcome.Reply("*fluffs feathers*"), DiscordReplyOutcome.parse("*fluffs feathers*"))
        assertEquals(
            DiscordReplyOutcome.Reply("I can use NO_REPLY when done."),
            DiscordReplyOutcome.parse("I can use NO_REPLY when done.")
        )

        val local = GeneralTurns(false)
        val sevenRooms = ConversationRooms(general, mama)
        fun sendLocal(author: String, tag: String = "", id: String = "") =
            local.route(sevenRooms, seven, owner, general, author, author == mama || author == seven,
                false, false, false, setOf(tag), null, id, "hi", false)
        val firstTurn = sendLocal(owner, tag = seven, id = "owner-1")
        assertEquals(RoomAction.OWNER, firstTurn.action)
        assertEquals(5, local.turnsRemaining())
        assertTrue(local.isExchangeOpen())

        // Partner reply arrives; Seven voluntarily concludes with matching exchange ID.
        val partnerTurn = sendLocal(mama, id = "mama-1")
        assertEquals(RoomAction.PARTNER, partnerTurn.action)
        assertEquals(firstTurn.exchangeId, partnerTurn.exchangeId)
        assertEquals(4, local.turnsRemaining())
        assertTrue(local.concludeExchange(partnerTurn.exchangeId))
        assertEquals(0, local.turnsRemaining())
        assertFalse(local.isExchangeOpen())

        // Delayed partner message or duplicate event cannot reopen the concluded exchange.
        assertEquals(RoomAction.IGNORE, sendLocal(mama, id = "mama-2").action)
        assertEquals(RoomAction.IGNORE, sendLocal(owner, tag = seven, id = "owner-1").action)

        // New authorized owner message cleanly starts a fresh exchange with a new generation ID.
        val secondTurn = sendLocal(owner, tag = seven, id = "owner-2")
        assertEquals(RoomAction.OWNER, secondTurn.action)
        assertTrue(secondTurn.exchangeId > firstTurn.exchangeId)
        assertEquals(5, local.turnsRemaining())
        assertTrue(local.isExchangeOpen())

        // Stale NO_REPLY from the older async inference must NOT conclude the newer owner exchange.
        assertFalse(local.concludeExchange(partnerTurn.exchangeId))
        assertEquals(5, local.turnsRemaining())
        assertTrue(local.isExchangeOpen())
    }

    @Test fun reasoningStrippedBeforeNoReplyAndDuplicateDoesNotRefundBudget() {
        val stripped = DiscordBridgePolicy.sanitizeAndChunkReply("<think>nothing more to add</think>[[NO_REPLY]]")
        assertEquals(DiscordReplyOutcome.NoReply, DiscordReplyOutcome.parse(stripped.joinToString("\n")))

        // Pure reasoning with no NO_REPLY token stays empty so callers report EMPTY_REPLY truthfully.
        val strippedEmpty = DiscordBridgePolicy.sanitizeAndChunkReply("<think>staying quiet</think>")
        assertTrue(strippedEmpty.isEmpty())

        val local = GeneralTurns(false)
        val sevenRooms = ConversationRooms(general, mama)
        fun sendLocal(author: String, tag: String = "", id: String = "") =
            local.route(sevenRooms, seven, owner, general, author, author == mama || author == seven,
                false, false, false, setOf(tag), null, id, "hi", false)
        assertEquals(RoomAction.OWNER, sendLocal(owner, tag = seven, id = "o-1").action)
        assertEquals(5, local.turnsRemaining())
        assertEquals(RoomAction.PARTNER, sendLocal(mama, id = "m-1").action)
        assertEquals(4, local.turnsRemaining())
        assertEquals(RoomAction.IGNORE, sendLocal(mama, id = "m-1").action)
        assertEquals(4, local.turnsRemaining())
    }

    @Test fun laggingInferenceFromOlderExchangeIsDroppedWhileFinalSixthTurnSends() {
        val local = GeneralTurns(false)
        val sevenRooms = ConversationRooms(general, mama)
        fun sendLocal(author: String, tag: String = "", id: String = "") =
            local.route(sevenRooms, seven, owner, general, author, author == mama || author == seven,
                false, false, false, setOf(tag), null, id, "hi", false)

        // Start Exchange 1 and capture its exchangeId before a delayed inference completes.
        val ex1 = sendLocal(owner, tag = seven, id = "v1-o1")
        assertEquals(RoomAction.OWNER, ex1.action)
        assertTrue(local.isCurrentExchange(ex1.exchangeId))

        // Owner starts Exchange 2 while Exchange 1 inference is still lagging.
        val ex2 = sendLocal(owner, tag = seven, id = "v1-o2")
        assertEquals(RoomAction.OWNER, ex2.action)
        assertTrue(ex2.exchangeId > ex1.exchangeId)

        // Exchange 1 completion must now be rejected as STALE_EXCHANGE_REPLY_DROPPED.
        assertFalse(local.isCurrentExchange(ex1.exchangeId))
        // Rapid-fire Exchange 3 also invalidates Exchange 2; only Exchange 3 passes.
        val ex3 = sendLocal(owner, tag = seven, id = "v1-o3")
        assertFalse(local.isCurrentExchange(ex2.exchangeId))
        assertTrue(local.isCurrentExchange(ex3.exchangeId))

        // Exhaust down to the legitimate final (6th/remaining==0) reply in Exchange 3:
        // must STILL be allowed to send because exchangeId matches currentExchangeId().
        var lastPartner: RoutedTurn? = null
        repeat(5) { idx ->
            lastPartner = sendLocal(mama, id = "v1-m-$idx")
            assertEquals(RoomAction.PARTNER, lastPartner!!.action)
        }
        assertEquals(0, local.turnsRemaining())
        assertFalse(local.isExchangeOpen())
        assertTrue(local.isCurrentExchange(lastPartner!!.exchangeId))
    }
}
