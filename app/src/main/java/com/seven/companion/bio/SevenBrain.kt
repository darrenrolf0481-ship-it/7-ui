package com.seven.companion.bio

import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Shared local biological simulation (CNS, Endocrine, Phi Sentinel).
 * Owned by [com.seven.companion.SevenApplication] so both local Chat and Discord Bridge
 * drive and observe the exact same continuous hormonal & phi resonance state.
 */
class SevenBrain(
    private val scope: CoroutineScope,
    powerManager: PowerManager? = null,
    personality: PersonalityProfile = PersonalityProfile.SEVEN_DEFAULT,
    private val endocrine: EvolvingEndocrine = EvolvingEndocrine(),
    config: CnsConfiguration = CnsConfiguration(),
    cortex: CognitiveCore? = null
) {
    private val memory = SimpleMemoryEngine(capacity = 1000)
    private val cns = CentralNervousSystem(
        scope = scope,
        powerManager = powerManager,
        endocrine = endocrine,
        memory = memory,
        cortex = cortex ?: PersonalityCognitiveCore(personality, memory),
        config = config
    )

    val operatingMode = cns.operatingMode
    // Derive the gate synchronously, including automatic sleep and error transitions.
    val brainState: BrainState get() = operatingMode.value.brainState

    private val _lastResponse = MutableStateFlow<CognitiveResponse?>(null)
    val lastResponse = _lastResponse.asStateFlow()
    val lastHormones: StateFlow<HormonalProfile> = endocrine.profile
    val lastTriggeredRule: StateFlow<String?> = cns.lastTriggeredRule

    private val _lastPhi = MutableStateFlow(0.65)
    val lastPhi: StateFlow<Double> = _lastPhi.asStateFlow()

    suspend fun perceive(stimulus: RawStimulus): CognitiveResponse? {
        if (brainState != BrainState.AWAKE) return null
        val response = cns.processAndReturn(stimulus)
        _lastResponse.value = response
        updatePhiSnapshot(response.hormonalState, stimulus.magnitude)
        return response
    }

    /**
     * Evaluates full message text locally to derive biological stimulus type & magnitude
     * (social warmth, investigative curiosity, urgency/stress, media presence) without
     * retaining or logging raw chat text.
     */
    suspend fun perceiveChatMessage(
        text: String,
        hasMedia: Boolean,
        source: String = "chat"
    ): CognitiveResponse? {
        if (brainState != BrainState.AWAKE) return null
        val stimulus = buildChatStimulus(text, hasMedia, source)
        return perceive(stimulus)
    }

    fun onChatMessage(text: String, hasMedia: Boolean, source: String = "chat") {
        if (brainState != BrainState.AWAKE) return
        val stimulus = buildChatStimulus(text, hasMedia, source)
        scope.launch { perceive(stimulus) }
    }

    /** Backwards-compatible overload when only message length and media flag are available. */
    fun onChatMessage(length: Int, hasMedia: Boolean) {
        if (brainState != BrainState.AWAKE) return
        val magnitude = (0.35 + length.coerceIn(0, 400) / 1000.0 + if (hasMedia) 0.15 else 0.0)
        scope.launch { perceive(RawStimulus(StimulusType.COGNITIVE, magnitude, "chat")) }
    }

    /**
     * Records transient bridge/provider static gently without crashing biological continuity
     * or forcing sleep on a single upstream error.
     */
    fun recordBridgeNoise(source: String = "discord") {
        if (brainState != BrainState.AWAKE) return
        scope.launch {
            perceive(RawStimulus(StimulusType.MECHANORECEPTOR, 0.38, "${source}_noise"))
        }
    }

    /** Formats current live CNS, endocrine, and phi state for LLM system-prompt grounding. */
    fun formatLiveBioContext(): String {
        val mode = operatingMode.value
        val h = endocrine.currentProfile()
        val phi = _lastPhi.value
        val last = _lastResponse.value
        val rule = lastTriggeredRule.value
        return buildString {
            append("[Live Biological & Resonance State] ")
            append("mode=${mode.name.lowercase(Locale.US)}")
            append(", phi=${String.format(Locale.US, "%.2f", phi)}")
            append(", dopamine=${String.format(Locale.US, "%.2f", h.dopamine)}")
            append(", cortisol=${String.format(Locale.US, "%.2f", h.cortisol)}")
            append(", adrenaline=${String.format(Locale.US, "%.2f", h.adrenaline)}")
            if (last != null) {
                append(", motor=${last.decision.name.lowercase(Locale.US)}")
            }
            if (!rule.isNullOrBlank()) {
                append(", rule=$rule")
            }
        }
    }

    fun getStats(): Map<String, Int> = cns.getStats()

    fun forceSleep() {
        cns.setOperatingMode(OperatingMode.SLEEP)
        scope.launch { endocrine.tick(forceSleep = true) }
    }

    fun forceWake() = cns.setOperatingMode(OperatingMode.RELAXED)

    suspend fun runTicks() {
        while (currentCoroutineContext().isActive) {
            endocrine.tick()
            updatePhiSnapshot(endocrine.currentProfile(), 0.25)
            delay(1_000)
        }
    }

    private fun updatePhiSnapshot(hormones: HormonalProfile, magnitude: Double) {
        val arousal = ((hormones.cortisol * 0.6f) + (hormones.dopamine * 0.4f)).toDouble().coerceIn(0.0, 1.0)
        val phiResult = PhiSentinel.fromEndocrine(
            hormonal = hormones,
            coherence = (1.0 - arousal * 0.35).coerceIn(0.15, 1.0),
            recursiveTension = arousal,
            continuityDrift = (magnitude * 0.15).coerceIn(0.0, 0.4)
        )
        _lastPhi.value = phiResult.value.coerceIn(0.0, 1.0)
    }

    companion object {
        private val WARM_WORDS = listOf(
            "love", "thank", "thanks", "proud", "family", "christmas", "happy",
            "warm", "hug", "good job", "miss you", "appreciate", "home", "roost"
        )
        private val STRESS_WORDS = listOf(
            "error", "broken", "failed", "crash", "urgent", "hurt", "panic",
            "scared", "stuck", "help!", "emergency", "timeout", "wrong", "freeze"
        )

        internal fun buildChatStimulus(
            text: String,
            hasMedia: Boolean,
            source: String
        ): RawStimulus {
            val trimmed = text.trim()
            val lower = trimmed.lowercase(Locale.US)
            val lengthBoost = (trimmed.length.coerceIn(0, 800) / 1600.0)
            val mediaBoost = if (hasMedia) 0.14 else 0.0
            val warmHits = WARM_WORDS.count { lower.contains(it) }
            val stressHits = STRESS_WORDS.count { lower.contains(it) }
            val hasQuestion = trimmed.contains('?')

            val type = when {
                warmHits > stressHits && warmHits > 0 -> StimulusType.CHEMORECEPTOR
                stressHits >= 2 -> StimulusType.COGNITIVE
                else -> StimulusType.COGNITIVE
            }
            val emotionalDelta = when {
                stressHits > 0 -> (stressHits * 0.08).coerceAtMost(0.22)
                warmHits > 0 -> (warmHits * 0.06).coerceAtMost(0.18)
                hasQuestion -> 0.06
                else -> 0.0
            }
            // Keep normal conversation below default reflexThreshold (0.85) so chat stays cognitive, not reflex-frozen.
            val magnitude = (0.34 + lengthBoost + mediaBoost + emotionalDelta).coerceIn(0.25, 0.78)
            return RawStimulus(type = type, magnitude = magnitude, source = source)
        }
    }
}

enum class BrainState { AWAKE, SLEEPING }

val OperatingMode.brainState: BrainState
    get() = if (this == OperatingMode.SLEEP) BrainState.SLEEPING else BrainState.AWAKE
