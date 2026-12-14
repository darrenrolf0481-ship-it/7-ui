package com.seven.companion

import com.seven.companion.avatar.AvatarAura
import com.seven.companion.avatar.AvatarConfig
import com.seven.companion.avatar.AvatarDirectiveParser
import com.seven.companion.avatar.AvatarMood
import com.seven.companion.avatar.AvatarPalette
import com.seven.companion.sensors.HapticPulsePattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarDirectiveParserTest {

    @Test
    fun parsesAppliesClampsAndStripsWhenAiControlEnabled() {
        val initial = AvatarConfig(mood = AvatarMood.CALM, energy = 0.4f, phi = 0.5f)
        val raw = "Hello there! [[avatar: mood=curious, palette=amber_pulse, aura=solar_flare, energy=1.8, phi=0.88, haptic=heartbeat]] How can I help?"

        val res = AvatarDirectiveParser.parseAndStrip(raw, initial, allowAiControl = true)

        assertTrue(res.directiveFound)
        assertTrue(res.applied)
        assertEquals("Hello there!  How can I help?", res.cleanedText)
        assertEquals(AvatarMood.CURIOUS, res.config.mood)
        assertEquals(AvatarPalette.AMBER_PULSE, res.config.palette)
        assertEquals(AvatarAura.SOLAR_FLARE, res.config.aura)
        assertEquals(1.0f, res.config.energy, 0.0001f)
        assertEquals(0.88f, res.config.phi, 0.0001f)
        assertEquals(HapticPulsePattern.HEARTBEAT, res.requestedHaptic)
    }

    @Test
    fun stripsDirectiveWithoutApplyingWhenAiControlLocked() {
        val initial = AvatarConfig(mood = AvatarMood.CALM, palette = AvatarPalette.NEON_CYAN, energy = 0.5f, phi = 0.45f)
        val raw = "[[avatar: mood=alert, palette=crimson_synth, energy=-0.9, phi=0.95, haptic=spark]] Staying calm."

        val res = AvatarDirectiveParser.parseAndStrip(raw, initial, allowAiControl = false)

        assertTrue(res.directiveFound)
        assertFalse(res.applied)
        assertEquals("Staying calm.", res.cleanedText)
        assertEquals(AvatarMood.CALM, res.config.mood)
        assertEquals(AvatarPalette.NEON_CYAN, res.config.palette)
        assertEquals(0.5f, res.config.energy, 0.0001f)
        assertEquals(0.45f, res.config.phi, 0.0001f)
        assertNull(res.requestedHaptic)
    }

    @Test
    fun ignoresNonFiniteEnergyAndPhiAndSerializesSafely() {
        val initial = AvatarConfig(energy = Float.NaN, phi = Float.POSITIVE_INFINITY)
        val clamped = initial.clamped()
        assertTrue(clamped.energy.isFinite() && clamped.energy in 0f..1f)
        assertTrue(clamped.phi.isFinite() && clamped.phi in 0f..1f)

        val res = AvatarDirectiveParser.parseAndStrip(
            rawText = "Hello [[avatar: energy=NaN, phi=Infinity, mood=calm]]",
            current = clamped,
            allowAiControl = true
        )
        assertTrue(res.config.energy.isFinite())
        assertTrue(res.config.phi.isFinite())
        val json = AvatarConfig.toJson(res.config)
        assertTrue(json.contains("\"mood\""))
    }
}
