package com.seven.companion.discord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TranscriptContinuityTest {
    private val taraChannel = "100000000000000010"
    private val taraUser = "100000000000000020"
    private val jasonChannel = "100000000000000030"
    private val coreChannel = "100000000000000040"
    private val partnerBot = "100000000000000050"

    @Test
    fun diagnoseScopeReasonCoversTaraMissingRuleAndJasonWall() {
        val guests = "$taraChannel:$taraUser"
        assertEquals(
            "guest-$taraChannel-$taraUser",
            TranscriptPolicy.scope(
                taraChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = false,
                core = coreChannel, partner = partnerBot, guests = guests
            )
        )
        assertEquals(
            "resolved_guest",
            DiscordContinuityDiagnostics.diagnoseScopeReason(
                taraChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = false,
                memoryEnabled = true, core = coreChannel, partner = partnerBot, guests = guests
            )
        )
        assertEquals(
            "missing_guest_rule",
            DiscordContinuityDiagnostics.diagnoseScopeReason(
                taraChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = false,
                memoryEnabled = true, core = coreChannel, partner = partnerBot, guests = ""
            )
        )
        assertNull(
            TranscriptPolicy.scope(
                jasonChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = true,
                core = coreChannel, partner = partnerBot, guests = "$jasonChannel:$taraUser"
            )
        )
        assertEquals(
            "private_channel_jason",
            DiscordContinuityDiagnostics.diagnoseScopeReason(
                jasonChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = true,
                memoryEnabled = true, core = coreChannel, partner = partnerBot, guests = "$jasonChannel:$taraUser"
            )
        )
        assertEquals(
            "memory_disabled",
            DiscordContinuityDiagnostics.diagnoseScopeReason(
                taraChannel, taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = false,
                memoryEnabled = false, core = coreChannel, partner = partnerBot, guests = guests
            )
        )
    }

    @Test
    fun continuityDiagnosticsMasksIdsAndStoresMetadataOnly() {
        DiscordContinuityDiagnostics.clear()
        DiscordContinuityDiagnostics.record(
            stage = "SCOPED_NOTES_RECALL",
            status = "ok",
            channelId = taraChannel,
            speakerId = taraUser,
            detail = "exists=true total=12 injected=4 chars=640"
        )
        val ev = DiscordContinuityDiagnostics.events.value.single()
        assertEquals("…0010", ev.channelTag)
        assertEquals("…0020", ev.speakerTag)
        assertFalse(ev.toString().contains(taraChannel))
        assertFalse(ev.toString().contains(taraUser))
        DiscordContinuityDiagnostics.clear()
    }
}
