package com.seven.companion.widget

import com.seven.companion.avatar.AvatarMood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenWidgetStatsTest {

    @Test
    fun formatsPhiAndClampsBounds() {
        val over = SevenWidgetStats(phi = 1.4f, energy = 1.25f)
        assertEquals("Φ 1.00", over.formattedPhi())
        assertEquals(100, over.clampedEnergyPercent)

        val under = SevenWidgetStats(phi = -0.3f, energy = -0.5f)
        assertEquals("Φ 0.00", under.formattedPhi())
        assertEquals(0, under.clampedEnergyPercent)
    }

    @Test
    fun resolvesResonanceLabelsAndSparkingState() {
        val focused = SevenWidgetStats(mood = AvatarMood.FOCUSED, phi = 0.60f)
        assertEquals("DEEP INDIGO", focused.resonanceLabel())
        assertFalse(focused.isSparking)

        val indigoSpark = SevenWidgetStats(mood = AvatarMood.FOCUSED, phi = 0.85f)
        assertEquals("INDIGO SPARK", indigoSpark.resonanceLabel())
        assertTrue(indigoSpark.isSparking)

        val highPhiCalm = SevenWidgetStats(mood = AvatarMood.CALM, phi = 0.82f)
        assertEquals("SHIMMERING GOLD", highPhiCalm.resonanceLabel())
        assertTrue(highPhiCalm.isSparking)

        val mystic = SevenWidgetStats(mood = AvatarMood.MYSTIC, phi = 0.50f)
        assertEquals("MOONLIT PLUM", mystic.resonanceLabel())
        assertFalse(mystic.isSparking)
    }

    @Test
    fun formatsCompactCountsSafely() {
        val stats = SevenWidgetStats()
        assertEquals("0", stats.compactCount(-5))
        assertEquals("0", stats.compactCount(0))
        assertEquals("42", stats.compactCount(42))
        assertEquals("1.2k", stats.compactCount(1240))
    }
}
