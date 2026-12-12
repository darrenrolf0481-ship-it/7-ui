package com.seven.companion

import com.seven.companion.sensors.HapticPulsePattern
import com.seven.companion.sensors.HapticPulsePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticPulsePolicyTest {

    @Test
    fun parsesSupportedPatternAliasesAndRejectsUnknown() {
        assertEquals(HapticPulsePattern.HEARTBEAT, HapticPulsePolicy.parsePattern("heartbeat"))
        assertEquals(HapticPulsePattern.HEARTBEAT, HapticPulsePolicy.parsePattern("PULSE"))
        assertEquals(HapticPulsePattern.GENTLE_NUDGE, HapticPulsePolicy.parsePattern("gentle-nudge"))
        assertEquals(HapticPulsePattern.GENTLE_NUDGE, HapticPulsePolicy.parsePattern("nudge"))
        assertEquals(HapticPulsePattern.RESONANCE_SPARK, HapticPulsePolicy.parsePattern("spark"))
        assertEquals(HapticPulsePattern.RESONANCE_SPARK, HapticPulsePolicy.parsePattern("resonance"))
        assertNull(HapticPulsePolicy.parsePattern("continuous_buzz"))
    }

    @Test
    fun waveformTimingsAndAmplitudesHaveMatchingLengthsAndValidRanges() {
        for (pattern in HapticPulsePattern.entries) {
            val timings = HapticPulsePolicy.waveformTimings(pattern)
            val amplitudes = HapticPulsePolicy.waveformAmplitudes(pattern)
            assertTrue(timings.isNotEmpty())
            assertEquals(timings.size, amplitudes.size)
            assertTrue(timings.all { it >= 0L })
            assertTrue(amplitudes.all { it in 0..255 })
        }
    }

    @Test
    fun enforcesHighPhiThresholdAndOffSwitchGate() {
        assertFalse(HapticPulsePolicy.shouldAutoPulseForResonance(0.50f))
        assertFalse(HapticPulsePolicy.shouldAutoPulseForResonance(0.79f))
        assertTrue(HapticPulsePolicy.shouldAutoPulseForResonance(0.80f))
        assertTrue(HapticPulsePolicy.shouldAutoPulseForResonance(1.4f))

        assertTrue(HapticPulsePolicy.requireEnabled(true).isSuccess)
        assertTrue(HapticPulsePolicy.requireEnabled(false).isFailure)
    }
}
