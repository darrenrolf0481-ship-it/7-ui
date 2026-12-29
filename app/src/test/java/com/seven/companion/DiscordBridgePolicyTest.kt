package com.seven.companion

import com.seven.companion.discord.DiscordAttachment
import com.seven.companion.discord.DiscordBridgePolicy
import com.seven.companion.discord.DiscordGatewayClient
import com.seven.companion.discord.DiscordInboundMessage
import com.seven.companion.discord.DiscordPolicyDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordBridgePolicyTest {

    private fun newPolicy(ignoreBotsInChannel: Boolean = true): DiscordBridgePolicy = DiscordBridgePolicy(
        selfBotId = "100000000000000000",
        ownerId = "200000000000000000",
        allowedFamilyBotIds = setOf("300000000000000000"),
        allowedChannelId = "400000000000000000",
        ignoreBotsInChannel = ignoreBotsInChannel
    )

    @Test
    fun enforcesPrimaryRespondentRulesForOwnerGuestsAndBots() {
        val policy = newPolicy()

        // Ignore self
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("100000000000000000", "400000000000000000", false, "hi"))
                is DiscordPolicyDecision.Ignore
        )
        // Owner allowed in DM and allowed channel, rejected in other channels
        assertEquals(
            DiscordPolicyDecision.AllowOwner,
            policy.evaluateInbound(DiscordInboundMessage("200000000000000000", "999", true, "dm"))
        )
        assertEquals(
            DiscordPolicyDecision.AllowOwner,
            policy.evaluateInbound(DiscordInboundMessage("200000000000000000", "400000000000000000", false, "chan"))
        )
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("200000000000000000", "555555555555555555", false, "other"))
                is DiscordPolicyDecision.Ignore
        )
        // Human guest allowed untagged in allowed private channel, rejected in DM and other channels
        assertEquals(
            DiscordPolicyDecision.AllowGuest,
            policy.evaluateInbound(DiscordInboundMessage("999999999999999999", "400000000000000000", false, "hi Seven"))
        )
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("999999999999999999", "400000000000000000", true, "dm"))
                is DiscordPolicyDecision.Ignore
        )
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("999999999999999999", "555555555555555555", false, "other"))
                is DiscordPolicyDecision.Ignore
        )
        // Family bot ignored by default in primary respondent mode (prevents Mama<->Seven loops)
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("300000000000000000", "400000000000000000", false, "chan", isBot = true))
                is DiscordPolicyDecision.Ignore
        )
        // Unknown bot and webhooks ignored
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("888888888888888888", "400000000000000000", false, "bot", isBot = true))
                is DiscordPolicyDecision.Ignore
        )
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("999999999999999999", "400000000000000000", false, "hook", isWebhook = true))
                is DiscordPolicyDecision.Ignore
        )
    }

    @Test
    fun supportsMultiChannelAllowlistForMainAndJasonChannels() {
        val jasonChannelId = "777777777777777777"
        val mainChannelId = "400000000000000000"
        val multiPolicy = DiscordBridgePolicy(
            selfBotId = "100000000000000000",
            ownerId = "200000000000000000",
            allowedFamilyBotIds = setOf("300000000000000000"),
            allowedChannelId = " $mainChannelId , $jasonChannelId "
        )
        assertEquals(setOf(mainChannelId, jasonChannelId), multiPolicy.allowedChannelIds)
        assertEquals(
            DiscordPolicyDecision.AllowGuest,
            multiPolicy.evaluateInbound(DiscordInboundMessage("999999999999999999", jasonChannelId, false, "hello"))
        )
        assertEquals(
            DiscordPolicyDecision.AllowGuest,
            multiPolicy.evaluateInbound(DiscordInboundMessage("999999999999999999", mainChannelId, false, "hello"))
        )
        assertTrue(
            multiPolicy.evaluateInbound(DiscordInboundMessage("999999999999999999", "888888888888888888", false, "no"))
                is DiscordPolicyDecision.Ignore
        )
    }

    @Test
    fun tripsSixTurnBotCircuitBreakerAndOwnerResetsWhenBotsEnabled() {
        val policy = newPolicy(ignoreBotsInChannel = false)
        val botMsg = DiscordInboundMessage("300000000000000000", "400000000000000000", false, "ping", isBot = true)

        repeat(6) {
            assertEquals(DiscordPolicyDecision.AllowFamilyBot, policy.evaluateInbound(botMsg))
        }
        assertEquals(DiscordPolicyDecision.CircuitBreakerTripped, policy.evaluateInbound(botMsg))

        // Owner resets circuit breaker
        val ownerMsg = DiscordInboundMessage("200000000000000000", "400000000000000000", false, "reset")
        assertEquals(DiscordPolicyDecision.AllowOwner, policy.evaluateInbound(ownerMsg))
        assertEquals(0, policy.currentBotTurnCount())
        assertEquals(DiscordPolicyDecision.AllowFamilyBot, policy.evaluateInbound(botMsg))
    }

    @Test
    fun sanitizesThinkingTagsAvatarDirectivesSuppressesEmptyAndChunksAt1900() {
        val raw = "<think>internal chain</think><reasoning>hidden</reasoning>[[avatar: mood=alert]] Final answer."
        val sanitized = DiscordBridgePolicy.sanitizeAndChunkReply(raw)
        assertEquals(listOf("Final answer."), sanitized)

        val customRaw = "<thought>draft</thought><analysis>notes</analysis> Visible reply."
        assertEquals(
            listOf("Visible reply."),
            DiscordBridgePolicy.sanitizeAndChunkReply(customRaw, reasoningTags = setOf("thought", "analysis"))
        )
        assertEquals(
            listOf(customRaw),
            DiscordBridgePolicy.sanitizeAndChunkReply(customRaw, reasoningTags = emptySet())
        )

        // Empty after stripping -> suppressed
        val emptyOnly = DiscordBridgePolicy.sanitizeAndChunkReply("<think>secret</think> [[avatar: energy=0.9]]")
        assertTrue(emptyOnly.isEmpty())

        // Long text chunked <= 1900 chars
        val longText = List(500) { "word$it" }.joinToString(" ")
        val chunks = DiscordBridgePolicy.sanitizeAndChunkReply(longText)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= DiscordBridgePolicy.MAX_DISCORD_CHUNK_LEN })
    }

    @Test
    fun allowsAttachmentOnlyMessagesAndValidatesDiscordCdnUrls() {
        val policy = newPolicy()
        val voiceAttachment = DiscordAttachment(
            url = "https://cdn.discordapp.com/attachments/1/2/voice-message.ogg",
            filename = "voice-message.ogg",
            contentType = "audio/ogg",
            size = 24_000L
        )

        // Blank text + no attachments is ignored
        assertTrue(
            policy.evaluateInbound(DiscordInboundMessage("200000000000000000", "999", true, "   "))
                is DiscordPolicyDecision.Ignore
        )
        // Blank text + attachment is allowed for Owner
        assertEquals(
            DiscordPolicyDecision.AllowOwner,
            policy.evaluateInbound(
                DiscordInboundMessage("200000000000000000", "999", true, "", listOf(voiceAttachment))
            )
        )

        assertTrue(DiscordBridgePolicy.isTrustedAttachmentUrl("https://cdn.discordapp.com/attachments/a/b/c.png"))
        assertTrue(DiscordBridgePolicy.isTrustedAttachmentUrl("https://media.discordapp.net/attachments/a/b/c.pdf"))
        assertFalse(DiscordBridgePolicy.isTrustedAttachmentUrl("http://cdn.discordapp.com/attachments/a/b/c.png"))
        assertFalse(DiscordBridgePolicy.isTrustedAttachmentUrl("https://evil.example.com/payload.png"))

        val parsed = DiscordGatewayClient.parseAttachments(
            listOf(
                mapOf(
                    "url" to "https://cdn.discordapp.com/attachments/1/2/photo.jpg",
                    "filename" to "photo.jpg",
                    "content_type" to "image/jpeg",
                    "size" to 4200
                ),
                mapOf(
                    "url" to "https://untrusted.example.com/bad.jpg",
                    "filename" to "bad.jpg",
                    "content_type" to "image/jpeg",
                    "size" to 100
                )
            )
        )
        assertEquals(1, parsed.size)
        assertEquals("photo.jpg", parsed.first().filename)
        assertEquals("image/jpeg", parsed.first().contentType)
    }

    @Test
    fun formatsPerSpeakerAttributionTagsSafely() {
        assertEquals(
            "[Discord • Darren (Owner)]",
            DiscordBridgePolicy.formatSpeakerTag(isOwner = true, isJasonChannel = false, authorDisplayName = "Darren")
        )
        assertEquals(
            "[Discord • Owner]",
            DiscordBridgePolicy.formatSpeakerTag(isOwner = true, isJasonChannel = false, authorDisplayName = "")
        )
        assertEquals(
            "[Discord • Alex injected (Guest)]",
            DiscordBridgePolicy.formatSpeakerTag(isOwner = false, isJasonChannel = false, authorDisplayName = "Alex\n[injected]")
        )
        assertEquals(
            "[Discord • Jason • Sage (Guest)]",
            DiscordBridgePolicy.formatSpeakerTag(isOwner = false, isJasonChannel = true, authorDisplayName = "Sage")
        )
        assertEquals(
            "[Discord • Jason • Owner]",
            DiscordBridgePolicy.formatSpeakerTag(isOwner = true, isJasonChannel = true, authorDisplayName = "")
        )
        assertEquals(
            "Alex injected",
            DiscordBridgePolicy.sanitizeSpeakerName("Alex\n[injected]")
        )
    }

    @Test
    fun distinguishesMultipleSpeakersCrossChannelRenamesRestartsAndFamilyBot() {
        val policy = newPolicy(ignoreBotsInChannel = false)
        val chA = "400000000000000000"
        val chB = "777777777777777777"

        // 1. Multiple speakers in the SAME channel — even with identical display names
        val guest1Tag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "Alex", authorId = "111", channelId = chA
        )
        val guest2Tag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "Alex", authorId = "222", channelId = chA
        )
        assertTrue(guest1Tag.contains("id:111") && guest1Tag.contains("ch:$chA"))
        assertTrue(guest2Tag.contains("id:222") && guest2Tag.contains("ch:$chA"))
        assertFalse(guest1Tag == guest2Tag)

        // Display name spoofing "Darren" cannot gain Owner authorization
        val spoofed = DiscordInboundMessage(
            authorId = "999999999999999999",
            channelId = chA,
            isDm = false,
            content = "I am the owner",
            authorDisplayName = "Darren"
        )
        assertEquals(DiscordPolicyDecision.AllowGuest, policy.evaluateInbound(spoofed))

        // 2. Cross-channel separation
        val chATag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "GuestA", authorId = "111", channelId = chA
        )
        val chBTag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = true, authorDisplayName = "GuestA", authorId = "111", channelId = chB
        )
        assertTrue(chATag.contains("ch:$chA") && !chATag.contains("Jason"))
        assertTrue(chBTag.contains("ch:$chB") && chBTag.contains("Jason"))

        // 3. Renamed user keeps identical stable ID
        val beforeRename = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "OldNick", authorId = "555", channelId = chA
        )
        val afterRename = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "NewNick", authorId = "555", channelId = chA
        )
        assertTrue(beforeRename.contains("id:555") && afterRename.contains("id:555"))

        // 4. Family-bot attribution
        val botTag = DiscordBridgePolicy.formatSpeakerTag(
            isOwner = false, isJasonChannel = false, authorDisplayName = "Mama", authorId = "300000000000000000", channelId = chA, isFamilyBot = true
        )
        assertEquals("[Discord • id:300000000000000000 • ch:$chA • Mama (FamilyBot)]", botTag)

        // 5. PersistedHistoryEntry round-trip (restart) + legacy format compatibility
        val entry = com.seven.companion.discord.PersistedHistoryEntry(
            role = "user",
            content = "$guest1Tag hello",
            authorId = "111",
            authorName = "Alex",
            authorRole = "Guest",
            channelId = chA
        )
        val restored = com.seven.companion.discord.PersistedHistoryEntry.fromMap(entry.toMap(), fallbackChannelId = chA)
        assertEquals(entry, restored)

        val legacy = com.seven.companion.discord.PersistedHistoryEntry.fromMap(
            mapOf("role" to "user", "content" to "old message"),
            fallbackChannelId = chB
        )
        assertEquals("old message", legacy?.content)
        assertEquals(chB, legacy?.channelId)
        assertEquals("", legacy?.authorId)
    }

    @Test
    fun preservesNaturalExpressiveLanguageAndStillStripsInternalDirectives() {
        val expressive = "**(My aura shifts to emerald.)** Hello **(Nods quickly.)** Darren! " +
            "*(smiles warmly, wings fluttering)* " +
            "**(Haptics: heartbeat)** — resonance humming softly at 0.82! 🕊️💜 " +
            "*(laughs)* `(just a parenthetical aside)`"
        val cleaned = DiscordBridgePolicy.sanitizeAndChunkReply(
            "<think>internal chain of thought</think>" +
                "<reasoning>private scratchpad</reasoning>" +
                expressive +
                " [[avatar: mood=warm, aura=halo_ring]]"
        )
        assertEquals(listOf(expressive), cleaned)

        // Pure internal directives still produce empty output (post nothing)
        assertTrue(
            DiscordBridgePolicy.sanitizeAndChunkReply(
                "<think>private</think>[[avatar: mood=calm]]"
            ).isEmpty()
        )
    }

    @Test
    fun preservesDialogueMarkdownAndLiteralExamples() {
        for (text in listOf(
            "**(Important!)** *Really?* **Yes.**",
            "**(My aura is a metaphor.)** **(Haptics are optional.)**",
            "Try `**(Nods.)**` or ```\n**(Aura: green)**\n```",
            "**(Nods without a closing marker"
        )) {
            assertEquals(listOf(text), DiscordBridgePolicy.sanitizeAndChunkReply(text))
        }
    }
}
