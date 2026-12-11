package com.seven.companion

import com.seven.companion.sensors.PhoneSensorsPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSensorsPolicyTest {

    @Test
    fun roundsCoarseCoordinatesToTwoDecimals() {
        assertEquals(37.77, PhoneSensorsPolicy.roundCoarseCoordinate(37.774929), 0.0001)
        assertEquals(-122.42, PhoneSensorsPolicy.roundCoarseCoordinate(-122.419416), 0.0001)
        assertEquals(0.0, PhoneSensorsPolicy.roundCoarseCoordinate(Double.NaN), 0.0001)
    }

    @Test
    fun enforcesTtsCharacterBounds() {
        assertTrue(PhoneSensorsPolicy.validateTtsText("").isFailure)
        assertTrue(PhoneSensorsPolicy.validateTtsText("   ").isFailure)
        assertTrue(PhoneSensorsPolicy.validateTtsText("Hello Seven").isSuccess)
        assertTrue(PhoneSensorsPolicy.validateTtsText("a".repeat(400)).isSuccess)
        assertTrue(PhoneSensorsPolicy.validateTtsText("a".repeat(401)).isFailure)
    }

    @Test
    fun rejectsSwitchedOffSensors() {
        assertTrue(PhoneSensorsPolicy.requireSensorEnabled(false, "camera_snapshot").isFailure)
        assertTrue(PhoneSensorsPolicy.requireSensorEnabled(true, "camera_snapshot").isSuccess)
    }

    @Test
    fun downscalesCameraDimensionsTo1024PxLongSideWithoutUpscaling() {
        assertEquals(1024 to 768, PhoneSensorsPolicy.computeDownscaleDimensions(4096, 3072, 1024))
        assertEquals(576 to 1024, PhoneSensorsPolicy.computeDownscaleDimensions(1080, 1920, 1024))
        assertEquals(800 to 600, PhoneSensorsPolicy.computeDownscaleDimensions(800, 600, 1024))
    }
}
