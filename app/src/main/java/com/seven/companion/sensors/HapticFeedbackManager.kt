package com.seven.companion.sensors

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.EncryptedSettingsManager

enum class HapticPulsePattern(val wireName: String, val displayName: String) {
    HEARTBEAT("heartbeat", "Heartbeat"),
    GENTLE_NUDGE("nudge", "Gentle Nudge"),
    RESONANCE_SPARK("spark", "Resonance Spark")
}

/**
 * Pure JVM-testable policy for sensory haptic pulses.
 */
object HapticPulsePolicy {

    const val HIGH_RESONANCE_PHI_THRESHOLD: Float = 0.80f

    fun parsePattern(raw: String): HapticPulsePattern? {
        return when (raw.trim().lowercase().replace('-', '_')) {
            "heartbeat", "heart", "pulse", "lub_dub" -> HapticPulsePattern.HEARTBEAT
            "nudge", "gentle", "gentle_nudge", "tap", "attention" -> HapticPulsePattern.GENTLE_NUDGE
            "spark", "resonance", "resonance_spark", "shimmer", "phi" -> HapticPulsePattern.RESONANCE_SPARK
            else -> null
        }
    }

    /**
     * Timings in milliseconds (delay, on, off, on, ...).
     */
    fun waveformTimings(pattern: HapticPulsePattern): LongArray = when (pattern) {
        // Warm lub-dub double thump
        HapticPulsePattern.HEARTBEAT -> longArrayOf(0L, 65L, 95L, 115L)
        // Subtle, quiet attention nudge
        HapticPulsePattern.GENTLE_NUDGE -> longArrayOf(0L, 45L, 70L, 35L)
        // Shimmering triple-tap crescendo for high-phi resonance
        HapticPulsePattern.RESONANCE_SPARK -> longArrayOf(0L, 32L, 52L, 48L, 52L, 72L)
    }

    /**
     * Amplitudes (0..255) matching [waveformTimings] length 1:1.
     */
    fun waveformAmplitudes(pattern: HapticPulsePattern): IntArray = when (pattern) {
        HapticPulsePattern.HEARTBEAT -> intArrayOf(0, 145, 0, 215)
        HapticPulsePattern.GENTLE_NUDGE -> intArrayOf(0, 95, 0, 75)
        HapticPulsePattern.RESONANCE_SPARK -> intArrayOf(0, 110, 0, 165, 0, 225)
    }

    fun shouldAutoPulseForResonance(
        phi: Float,
        threshold: Float = HIGH_RESONANCE_PHI_THRESHOLD
    ): Boolean = phi.coerceIn(0f, 1f) >= threshold

    fun requireEnabled(enabled: Boolean): Result<Unit> =
        if (enabled) Result.success(Unit)
        else Result.failure(IllegalStateException("Sensory Haptics is OFF in Settings."))
}

/**
 * Triggers short, tactile Android haptic pulses via Vibrator / VibratorManager.
 * Strictly gated by [EncryptedSettingsManager.state] `sensorHapticsEnabled` (OFF by default).
 */
class HapticFeedbackManager(
    context: Context,
    private val settings: EncryptedSettingsManager,
    private val diagnosticLog: DiagnosticLog
) {
    private val appContext = context.applicationContext

    fun pulse(pattern: HapticPulsePattern): Result<String> {
        HapticPulsePolicy.requireEnabled(settings.state.value.sensorHapticsEnabled)
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, false)
                return Result.failure(it)
            }

        val vibrator = resolveVibrator()
        if (vibrator == null || !vibrator.hasVibrator()) {
            diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, false)
            return Result.failure(IllegalStateException("Device vibrator hardware is unavailable."))
        }

        return try {
            val timings = HapticPulsePolicy.waveformTimings(pattern)
            val amplitudes = HapticPulsePolicy.waveformAmplitudes(pattern)
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            vibrator.vibrate(effect)
            diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, true)
            Result.success("Sent ${pattern.displayName} haptic pulse.")
        } catch (e: SecurityException) {
            diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, false)
            Result.failure(IllegalStateException("Vibration permission denied."))
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, false)
            Result.failure(e)
        }
    }

    fun pulseByName(rawPattern: String): Result<String> {
        val pattern = HapticPulsePolicy.parsePattern(rawPattern)
            ?: run {
                diagnosticLog.record(DiagnosticAction.SENSOR_HAPTIC, false)
                return Result.failure(
                    IllegalArgumentException("Unsupported haptic pattern. Use heartbeat, nudge, or spark.")
                )
            }
        return pulse(pattern)
    }

    @Suppress("DEPRECATION")
    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
