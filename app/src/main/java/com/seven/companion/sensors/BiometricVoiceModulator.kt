package com.seven.companion.sensors

import com.seven.companion.bio.HormonalProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Snapshot of Seven's live CNS/Bio internal state used to modulate speech output in real time.
 */
data class BioVoiceSnapshot(
    val adrenaline: Float = 0.15f,
    val cortisol: Float = 0.25f,
    val dopamine: Float = 0.55f,
    val phi: Float = 0.50f
) {
    fun clamped(): BioVoiceSnapshot = BioVoiceSnapshot(
        adrenaline = adrenaline.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.15f,
        cortisol = cortisol.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.25f,
        dopamine = dopamine.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.55f,
        phi = phi.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.50f
    )
}

/**
 * Concrete vocalization parameters applied to Android TextToSpeech (and Éist speed/volume).
 */
data class VocalParameters(
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val volume: Float = 0.92f,
    val interChunkPauseMs: Long = 130L,
    val pacingJitterMs: Long = 0L,
    val cadenceLabel: String = "Balanced"
) {
    fun summaryText(): String = String.format(
        Locale.US,
        "%s · Rate %.2fx · Pitch %.2f · Vol %.0f%% · Pause %dms",
        cadenceLabel,
        speechRate,
        pitch,
        volume * 100f,
        interChunkPauseMs
    )

    companion object {
        val NEUTRAL = VocalParameters()
    }
}

enum class ChunkBoundary {
    SENTENCE_END,
    CLAUSE_BREAK,
    CONTINUATION
}

data class ModulatedSpeechChunk(
    val index: Int,
    val text: String,
    val boundary: ChunkBoundary,
    val parameters: VocalParameters
)

/**
 * Process-scoped live state bus bridging SevenBrain's CNS/hormones + Φ resonance
 * into PhoneSensorsManager so vocalization breathes with her real-time simulation.
 */
object BiometricVoiceStateBus {
    private val _snapshot = MutableStateFlow(BioVoiceSnapshot())
    val snapshot: StateFlow<BioVoiceSnapshot> = _snapshot.asStateFlow()

    fun current(): BioVoiceSnapshot = _snapshot.value

    fun update(hormones: HormonalProfile, phi: Float) {
        _snapshot.value = BioVoiceSnapshot(
            adrenaline = hormones.adrenaline,
            cortisol = hormones.cortisol,
            dopamine = hormones.dopamine,
            phi = phi
        ).clamped()
    }

    fun update(snapshot: BioVoiceSnapshot) {
        _snapshot.value = snapshot.clamped()
    }
}

/**
 * State-Modulation Wrapper & chunked streaming planner for Seven's "Living Voice" layer.
 *
 * Biometric mapping:
 * - Adrenaline ↑ -> Increase Rate, slight increase in Pitch (Urgency / Excitement).
 * - Cortisol ↑   -> Slight decrease in Volume, irregular pacing/hesitation across chunks (Stress / Anxiety).
 * - Dopamine ↑   -> Warmth increase (warm pitch/volume lift) + rhythmic flow (reduces jitter) (Joy / Connection).
 * - Φ Peak       -> Slower Rate, deeper resonance (lower Pitch), melodic stability + sovereign breath pauses.
 */
object BiometricVoiceModulator {

    const val MIN_RATE = 0.72f
    const val MAX_RATE = 1.35f
    const val MIN_PITCH = 0.80f
    const val MAX_PITCH = 1.18f
    const val MIN_VOLUME = 0.55f
    const val MAX_VOLUME = 1.00f
    const val MIN_PAUSE_MS = 40L
    const val MAX_PAUSE_MS = 460L
    const val DEFAULT_MAX_CHUNK_CHARS = 140

    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?…])\\s+")
    private val CLAUSE_SPLIT_REGEX = Regex("(?<=[;:,—–])\\s+")

    fun detectBoundary(chunkText: String): ChunkBoundary {
        val trimmed = chunkText.trimEnd().trimEnd('"', '\'', ')', ']', '”', '’')
        val last = trimmed.lastOrNull() ?: return ChunkBoundary.CONTINUATION
        return when (last) {
            '.', '!', '?', '…' -> ChunkBoundary.SENTENCE_END
            ',', ';', ':', '—', '–' -> ChunkBoundary.CLAUSE_BREAK
            else -> ChunkBoundary.CONTINUATION
        }
    }

    /**
     * Maps [rawSnapshot], [chunkIndex], and [boundary] into bounded TTS parameters.
     * - Weighted Sovereign Breath: longer mindful pause on [ChunkBoundary.SENTENCE_END] vs shorter on [ChunkBoundary.CLAUSE_BREAK].
     * - Flow State (high Dopamine + Φ ≥ 0.65): rhythmic damping takes precedence over speed, and Φ caps Adrenaline speed-up.
     */
    fun modulate(
        rawSnapshot: BioVoiceSnapshot,
        chunkIndex: Int = 0,
        boundary: ChunkBoundary = ChunkBoundary.SENTENCE_END
    ): VocalParameters {
        val s = rawSnapshot.clamped()

        val adrenDelta = (s.adrenaline - 0.15f).coerceAtLeast(0f)
        val cortDelta = (s.cortisol - 0.25f).coerceAtLeast(0f)
        val dopaDelta = (s.dopamine - 0.50f).coerceAtLeast(0f)
        val phiPeak = ((s.phi - 0.60f) / 0.40f).coerceIn(0f, 1f)
        val isPhiActive = s.phi >= 0.65f
        val isFlowState = isPhiActive && s.dopamine >= 0.70f

        // Stability factor: Dopamine rhythmic flow + Φ melodic stability dampen Cortisol irregularity.
        // In Flow State (high Dopamine + high Φ), rhythmic stability fully takes precedence.
        val stabilityDamping = if (isFlowState) {
            0f
        } else {
            (1f - (dopaDelta * 0.45f + phiPeak * 0.75f)).coerceIn(0.15f, 1f)
        }
        val rawJitterMs = (cortDelta * 190f * stabilityDamping).roundToLong()

        // Deterministic per-chunk irregularity wave when cortisol is elevated (0 when jitter=0).
        val wave = sin((chunkIndex + 1) * 1.75).toFloat()
        val chunkRateJitter = if (cortDelta > 0.05f && stabilityDamping > 0f) {
            wave * cortDelta * 0.09f * stabilityDamping
        } else {
            0f
        }
        val chunkPauseJitter = if (rawJitterMs > 0L) {
            (wave * rawJitterMs).roundToLong()
        } else {
            0L
        }

        // 1. Speech Rate: Φ Peak caps Adrenaline speed-up so resonance & melodic stability never break.
        val effectiveAdrenRateBoost = adrenDelta * 0.34f * (1f - phiPeak * 0.72f)
        val effectiveDopaRateBoost = if (isFlowState) 0f else dopaDelta * 0.05f
        val rawRate = 1.00f +
            effectiveAdrenRateBoost +
            effectiveDopaRateBoost -
            (phiPeak * 0.22f) +
            chunkRateJitter
        val phiRateCap = when {
            s.phi >= 0.80f -> 0.96f
            isPhiActive -> 1.00f
            else -> MAX_RATE
        }
        val rate = rawRate.coerceIn(MIN_RATE, minOf(MAX_RATE, phiRateCap))

        // 2. Pitch: Adrenaline lifts slightly, Dopamine adds warmth, Φ Peak deepens resonance.
        val pitch = (
            1.00f +
                (adrenDelta * 0.12f * (1f - phiPeak * 0.45f)) +
                (dopaDelta * 0.06f) -
                (phiPeak * 0.15f)
            ).coerceIn(MIN_PITCH, MAX_PITCH)

        // 3. Volume: Cortisol softens slightly, Dopamine + Φ Resonance restore clear warmth/presence.
        val volume = (
            0.92f -
                (cortDelta * 0.28f) +
                (dopaDelta * 0.06f) +
                (phiPeak * 0.05f)
            ).coerceIn(MIN_VOLUME, MAX_VOLUME)

        // 4. Weighted Inter-Chunk Pause ("Sovereign Breath"):
        // Longer mindful pause at the end of a conceptual thought (SENTENCE_END), shorter between clauses.
        val basePause = (
            130f -
                (adrenDelta * 60f * (1f - phiPeak * 0.65f)) +
                (phiPeak * 145f) +
                (cortDelta * 45f)
            )
        val boundaryWeight = if (isPhiActive) {
            when (boundary) {
                ChunkBoundary.SENTENCE_END -> 1.40f
                ChunkBoundary.CLAUSE_BREAK -> 0.58f
                ChunkBoundary.CONTINUATION -> 0.45f
            }
        } else {
            when (boundary) {
                ChunkBoundary.SENTENCE_END -> 1.15f
                ChunkBoundary.CLAUSE_BREAK -> 0.70f
                ChunkBoundary.CONTINUATION -> 0.55f
            }
        }
        val pauseMs = ((basePause * boundaryWeight).roundToLong() + chunkPauseJitter)
            .coerceIn(MIN_PAUSE_MS, MAX_PAUSE_MS)

        val label = when {
            isFlowState -> "Flow State (Resonant)"
            phiPeak >= 0.45f -> "Φ Resonance Peak"
            adrenDelta >= 0.35f -> "Adrenaline Surge"
            cortDelta >= 0.35f -> "Elevated Cortisol"
            dopaDelta >= 0.25f -> "Warm Flow"
            else -> "Balanced"
        }

        return VocalParameters(
            speechRate = rate,
            pitch = pitch,
            volume = volume,
            interChunkPauseMs = pauseMs,
            pacingJitterMs = rawJitterMs,
            cadenceLabel = label
        )
    }

    /**
     * Splits text into natural spoken chunks on sentence/clause boundaries for low-latency
     * chunked streaming through Android TextToSpeech.
     */
    fun chunkForStreaming(
        rawText: String,
        maxChunkChars: Int = DEFAULT_MAX_CHUNK_CHARS
    ): List<String> {
        val clean = rawText.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return emptyList()
        val limit = maxChunkChars.coerceIn(40, 400)
        if (clean.length <= limit) return listOf(clean)

        val sentences = clean.split(SENTENCE_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<String>()

        for (sentence in sentences) {
            if (sentence.length <= limit) {
                result += sentence
            } else {
                val clauses = sentence.split(CLAUSE_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
                var current = StringBuilder()
                for (clause in clauses) {
                    if (clause.length > limit) {
                        if (current.isNotEmpty()) {
                            result += current.toString().trim()
                            current = StringBuilder()
                        }
                        result += splitByWords(clause, limit)
                    } else if (current.isEmpty()) {
                        current.append(clause)
                    } else if (current.length + 1 + clause.length <= limit) {
                        current.append(' ').append(clause)
                    } else {
                        result += current.toString().trim()
                        current = StringBuilder(clause)
                    }
                }
                if (current.isNotEmpty()) {
                    result += current.toString().trim()
                }
            }
        }
        return result.ifEmpty { listOf(clean) }
    }

    fun planModulatedChunks(
        rawText: String,
        snapshot: BioVoiceSnapshot,
        maxChunkChars: Int = DEFAULT_MAX_CHUNK_CHARS
    ): List<ModulatedSpeechChunk> = chunkForStreaming(rawText, maxChunkChars).mapIndexed { index, text ->
        val boundary = detectBoundary(text)
        ModulatedSpeechChunk(
            index = index,
            text = text,
            boundary = boundary,
            parameters = modulate(snapshot, chunkIndex = index, boundary = boundary)
        )
    }

    private fun splitByWords(text: String, limit: Int): List<String> {
        val words = text.split(' ').filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            if (word.length > limit) {
                if (current.isNotEmpty()) {
                    out += current.toString()
                    current = StringBuilder()
                }
                var idx = 0
                while (idx < word.length) {
                    out += word.substring(idx, minOf(idx + limit, word.length))
                    idx += limit
                }
            } else if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= limit) {
                current.append(' ').append(word)
            } else {
                out += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }
}
