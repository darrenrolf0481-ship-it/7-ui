package com.seven.companion.discord

import com.seven.companion.network.MemoryAudience
import com.seven.companion.network.SevenToolExecutionBackend
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the updated Discord memory policy (Tara continuity vs Jason isolation).
 */
class TaraAndJasonPolicyTest {
    private val taraChannel = "100000000000000010"
    private val taraUser = "100000000000000011"
    private val jasonChannel = "100000000000000020"
    private val jasonUser = "100000000000000021"
    private val otherChannel = "100000000000000030"
    private val guestsConfig = "$taraChannel:$taraUser"

    @Test
    fun configuredTaraPairQualifiesForNormalRoomVaultContinuity() {
        assertTrue(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = taraChannel,
                speaker = taraUser,
                owner = false,
                peer = false,
                dm = false,
                webhook = false,
                thread = false,
                privateChannel = false,
                guests = guestsConfig
            )
        )
    }

    @Test
    fun jasonAndProtectedContextsNeverMatchContinuityPair() {
        // Private (Jason) channel is always rejected even if accidentally listed in guests.
        assertFalse(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = jasonChannel,
                speaker = jasonUser,
                owner = false,
                peer = false,
                dm = false,
                webhook = false,
                thread = false,
                privateChannel = true,
                guests = "$guestsConfig\n$jasonChannel:$jasonUser"
            )
        )
        // DMs, webhooks, threads, and unconfigured channels never match.
        assertFalse(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = taraChannel, speaker = taraUser, owner = false, peer = false,
                dm = true, webhook = false, thread = false, privateChannel = false, guests = guestsConfig
            )
        )
        assertFalse(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = taraChannel, speaker = taraUser, owner = false, peer = false,
                dm = false, webhook = true, thread = false, privateChannel = false, guests = guestsConfig
            )
        )
        assertFalse(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = taraChannel, speaker = taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = true, privateChannel = false, guests = guestsConfig
            )
        )
        assertFalse(
            TranscriptPolicy.isConfiguredContinuityPair(
                channel = otherChannel, speaker = taraUser, owner = false, peer = false,
                dm = false, webhook = false, thread = false, privateChannel = false, guests = guestsConfig
            )
        )
    }

    @Test
    fun audienceVisibilityPreservesJasonWallAndPrivateStudyWhileAllowingTaraContinuity() {
        val jasonTag = "[SAGE-7:SPIRITUAL-SOCIETY], channel:$jasonChannel, speaker:$jasonUser"
        val taraTag = "${SevenToolExecutionBackend.DISCORD_CONTINUITY_TAG}, channel:$taraChannel, speaker:$taraUser, role:guest"
        val identityTag = "identity, core"
        val privateTag = "private, owner-only"
        val otherChannelTag = "channel:$otherChannel, speaker:100000000000000099"

        // Tara continuity memory is visible in both Tara's Discord channel and Seven's native app.
        assertTrue(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Tara chat", taraTag, MemoryAudience.DISCORD_CONTINUITY))
        assertTrue(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Tara chat", taraTag, MemoryAudience.OWNER_PRIVATE))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Tara chat", taraTag, MemoryAudience.DISCORD_GUEST))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Tara chat", taraTag, MemoryAudience.DISCORD_JASON))

        // Jason's wall stays strictly isolated to DISCORD_JASON only.
        assertTrue(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Jason note", jasonTag, MemoryAudience.DISCORD_JASON))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Jason note", jasonTag, MemoryAudience.DISCORD_CONTINUITY))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Jason note", jasonTag, MemoryAudience.DISCORD_GUEST))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Jason note", jasonTag, MemoryAudience.OWNER_PRIVATE))

        // Darren's private vault stays unreachable on all non-DM Discord turns.
        assertTrue(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Owner secret", privateTag, MemoryAudience.OWNER_PRIVATE))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Owner secret", privateTag, MemoryAudience.DISCORD_CONTINUITY))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Owner secret", privateTag, MemoryAudience.DISCORD_GUEST))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Owner secret", privateTag, MemoryAudience.DISCORD_JASON))

        // Identity core stays visible; unrelated other-channel memories stay hidden from Tara.
        assertTrue(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Who I am", identityTag, MemoryAudience.DISCORD_CONTINUITY))
        assertFalse(SevenToolExecutionBackend.isMemoryVisibleForAudiencePolicy("Other room", otherChannelTag, MemoryAudience.DISCORD_CONTINUITY))
    }
}
