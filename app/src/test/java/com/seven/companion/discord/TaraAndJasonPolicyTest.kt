package com.seven.companion.discord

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
}
