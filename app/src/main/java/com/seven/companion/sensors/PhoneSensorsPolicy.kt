package com.seven.companion.sensors

import kotlin.math.max
import kotlin.math.round

object PhoneSensorsPolicy {

    const val MAX_TTS_LENGTH = 400
    const val MIN_TTS_LENGTH = 1
    const val MAX_CAMERA_LONG_SIDE_PX = 1024
    const val LOCATION_TIMEOUT_MS = 10_000L

    fun roundCoarseCoordinate(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return round(value * 100.0) / 100.0
    }

    fun validateTtsText(raw: String): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.length < MIN_TTS_LENGTH) {
            return Result.failure(IllegalArgumentException("TTS text must be at least $MIN_TTS_LENGTH character."))
        }
        if (trimmed.length > MAX_TTS_LENGTH) {
            return Result.failure(IllegalArgumentException("TTS text exceeds maximum length ($MAX_TTS_LENGTH chars)."))
        }
        return Result.success(trimmed)
    }

    fun computeDownscaleDimensions(
        width: Int,
        height: Int,
        maxLongSide: Int = MAX_CAMERA_LONG_SIDE_PX
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val longSide = max(width, height)
        if (longSide <= maxLongSide) return width to height
        val scale = maxLongSide.toDouble() / longSide.toDouble()
        val newW = max(1, round(width * scale).toInt())
        val newH = max(1, round(height * scale).toInt())
        return newW to newH
    }

    fun requireSensorEnabled(enabled: Boolean, sensorName: String): Result<Unit> {
        return if (enabled) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Sensor '$sensorName' is switched OFF."))
        }
    }
}
