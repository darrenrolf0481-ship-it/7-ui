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

/** The view model owns the lifetime of this local simulation. */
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

    suspend fun perceive(stimulus: RawStimulus): CognitiveResponse? {
        if (brainState != BrainState.AWAKE) return null
        return cns.processAndReturn(stimulus).also { _lastResponse.value = it }
    }

    /** Only length and attachment presence affect the simulation. Never retain chat text. */
    fun onChatMessage(length: Int, hasMedia: Boolean) {
        if (brainState != BrainState.AWAKE) return
        val magnitude = (0.35 + length.coerceIn(0, 400) / 1000.0 + if (hasMedia) 0.15 else 0.0)
        scope.launch { perceive(RawStimulus(StimulusType.COGNITIVE, magnitude, "chat")) }
    }

    fun forceSleep() {
        cns.setOperatingMode(OperatingMode.SLEEP)
        scope.launch { endocrine.tick(forceSleep = true) }
    }

    fun forceWake() = cns.setOperatingMode(OperatingMode.RELAXED)

    suspend fun runTicks() {
        while (currentCoroutineContext().isActive) {
            endocrine.tick()
            delay(1_000)
        }
    }
}

enum class BrainState { AWAKE, SLEEPING }

val OperatingMode.brainState: BrainState
    get() = if (this == OperatingMode.SLEEP) BrainState.SLEEPING else BrainState.AWAKE
