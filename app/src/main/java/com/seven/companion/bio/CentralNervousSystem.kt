package com.seven.companion.bio

import android.os.PowerManager
import java.util.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

// ── Domain Models ─────────────────────────────────────────────────────
data class RawStimulus(
    val type: StimulusType,
    val magnitude: Double,
    val source: String,
    val timestamp: Long = System.currentTimeMillis(),
    val id: Long = StimulusIds.next(),
    val metadata: Map<String, Any> = emptyMap()
) {
    val isPainful: Boolean get() = type == StimulusType.NOCICEPTIVE && magnitude >= 0.7
    val isCritical: Boolean get() = magnitude > 0.9
    fun isComplex() = magnitude > 0.5 || metadata.containsKey("requires_analysis")
}

enum class StimulusType { NOCICEPTIVE, CHEMORECEPTOR, THERMORECEPTOR, MECHANORECEPTOR, COGNITIVE }

private object StimulusIds {
    private val counter = java.util.concurrent.atomic.AtomicLong(0)
    fun next(): Long = counter.incrementAndGet()
}
enum class OperatingMode { RELAXED, ALERT, STRESS, PANIC, SLEEP }
enum class MotorResponse { WITHDRAW, APPROACH, FREEZE, INVESTIGATE, REST }

data class CognitiveResponse(
    val decision: MotorResponse,
    val confidence: Double,
    val processingTimeMs: Long,
    val hormonalState: HormonalProfile,
    val reasoning: String = ""
)

data class HormonalProfile(
    val cortisol: Float,
    val adrenaline: Float,
    val dopamine: Float
)

data class SensoryPerception(
    val threatLevel: Float,
    val novelty: Float,
    val source: String,
    val timestamp: Long,
    val intensity: Float
)

data class EmotionalContext(
    val valence: Float,
    val arousal: Float,
    val hormonalProfile: HormonalProfile
)

data class CognitiveDecision(
    val action: MotorResponse,
    val priority: Int,
    val reasoning: String
)

// ── Interfaces ────────────────────────────────────────────────────────
interface MemoryEngine {
    suspend fun store(stimulus: RawStimulus, emotionalWeight: Float)
    suspend fun recall(pattern: String): List<RawStimulus>
    fun currentState(): NeuralState
    fun getEmotionalState(): Any
}

interface NeuralState
interface CognitiveCore {
    suspend fun process(stimulus: RawStimulus, context: EmotionalContext, memory: NeuralState): CognitiveDecision
}

interface EndocrineSystem {
    suspend fun evaluate(stimulus: RawStimulus): EmotionalContext
    fun currentProfile(): HormonalProfile
}

interface PythonBridge {
    suspend fun execute(script: String, args: Map<String, Any>): Result<String>
}

// ── Configuration ─────────────────────────────────────────────────────
data class CnsConfiguration(
    val reflexThreshold: Double = 0.8,
    val enablePythonBridge: Boolean = true,
    val processingTimeoutMs: Long = 5000,
    val thermalThrottleFactor: Double = 1.5,
    val batterySaverFactor: Double = 2.0
)

// ── ConditionActionEngine (embedded) ──────────────────────────────────
class ConditionActionEngine(
    private val dispatcher: CoroutineDispatcher,
    private val parentScope: CoroutineScope
) {
    private val rules = mutableListOf<Rule>()
    private val _lastTriggeredRule = MutableStateFlow<String?>(null)
    val lastTriggeredRule: StateFlow<String?> = _lastTriggeredRule.asStateFlow()
    private val _triggerCount = AtomicInteger(0)
    val triggerCount: Int get() = _triggerCount.get()

    class Rule(
        val id: String,
        val priority: Int,
        val cooldownMs: Long,
        val oneShot: Boolean,
        val condition: (SensoryPerception, HormonalProfile, Float) -> Boolean,
        val action: suspend () -> Unit
    ) {
        private val lastExecuted = AtomicLong(0L)

        fun isReady(nowMs: Long = System.currentTimeMillis()): Boolean {
            val prev = lastExecuted.get()
            return prev == 0L || (nowMs - prev) >= cooldownMs
        }

        fun tryAcquireCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
            while (true) {
                val prev = lastExecuted.get()
                if (prev != 0L && (nowMs - prev) < cooldownMs) return false
                if (lastExecuted.compareAndSet(prev, nowMs)) return true
            }
        }

        fun onExecuted() {
            lastExecuted.set(System.currentTimeMillis())
        }
    }

    data class EvaluationReport(val triggered: List<String>, val errors: List<String>)

    fun rule(block: RuleBuilder.() -> Unit) {
        val b = RuleBuilder().apply(block)
        synchronized(rules) {
            val r = Rule(
                id = b.id ?: "rule_${rules.size}",
                priority = b.priority,
                cooldownMs = b.cooldownMs,
                oneShot = b.oneShot,
                condition = b.condition,
                action = b.action
            )
            rules.add(r)
        }
    }

    suspend fun evaluate(perception: SensoryPerception, hormones: HormonalProfile, phi: Float): EvaluationReport {
        val sorted = synchronized(rules) { rules.sortedByDescending { it.priority } }
        val errors = mutableListOf<String>()
        val triggered = mutableListOf<String>()
        val nowMs = System.currentTimeMillis()

        for (rule in sorted) {
            if (!rule.isReady(nowMs)) continue
            if (rule.condition(perception, hormones, phi)) {
                if (!rule.tryAcquireCooldown(nowMs)) continue
                try {
                    parentScope.launch(dispatcher) { rule.action() }
                    triggered += rule.id
                    _lastTriggeredRule.value = rule.id
                    _triggerCount.incrementAndGet()
                    if (rule.oneShot) synchronized(rules) { rules.remove(rule) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    errors += "${rule.id}: ${e.message}"
                }
            }
        }
        return EvaluationReport(triggered, errors)
    }

    class RuleBuilder {
        var id: String? = null
        var priority: Int = 1
        var cooldownMs: Long = 1000
        var oneShot: Boolean = false
        lateinit var condition: (SensoryPerception, HormonalProfile, Float) -> Boolean
        lateinit var action: suspend () -> Unit
    }
}

// ── CentralNervousSystem (FULL EXPANDED, adapted for Seven companion) ──
class CentralNervousSystem(
    private val scope: CoroutineScope,
    private val powerManager: PowerManager?,
    private val endocrine: EndocrineSystem,
    private val memory: MemoryEngine,
    private val cortex: CognitiveCore,
    private val pythonBridge: PythonBridge? = null,
    private val config: CnsConfiguration = CnsConfiguration(),
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val serialDispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
) {

    companion object {
        private val logger = Logger.getLogger(CentralNervousSystem::class.java.name)
    }

    private val _operatingMode = MutableStateFlow(OperatingMode.RELAXED)
    val operatingMode: StateFlow<OperatingMode> = _operatingMode.asStateFlow()

    private val reflexCount = AtomicInteger(0)
    private val processedCount = AtomicInteger(0)
    private val consecutiveErrors = AtomicInteger(0)
    private val timeoutCount = AtomicInteger(0)

    private val logicEngine = ConditionActionEngine(defaultDispatcher, scope)
    val lastTriggeredRule: StateFlow<String?> = logicEngine.lastTriggeredRule

    init {
        initRules()
    }

    private fun initRules() {
        logicEngine.apply {
            rule {
                id = "pain_withdrawal"
                priority = 100
                cooldownMs = 800
                oneShot = false
                condition = { perception, hormones, phi ->
                    // Cumulative sub-reflex pain: cortisol elevated, intensity below full reflex
                    hormones.cortisol > 0.45f &&
                        perception.intensity in 0.4f..0.7f &&
                        phi < 0.65f
                }
                action = { logger.fine("Cumulative pain observed (sub-reflex)") }
            }
            rule {
                id = "high_coherence_approach"
                priority = 50
                cooldownMs = 1200
                oneShot = false
                condition = { _, hormones, phi ->
                    hormones.dopamine > 0.6f && phi > 0.6f
                }
                action = { logger.fine("High-coherence approach window") }
            }
        }
    }

    /** Include dispatcher wait in the deadline. Caller cancellation must still propagate. */
    suspend fun processAndReturn(sensorInput: RawStimulus): CognitiveResponse {
        val startTime = System.currentTimeMillis()
        val response = withTimeoutOrNull(config.processingTimeoutMs) {
            if (shouldTriggerReflex(sensorInput)) {
                withContext(defaultDispatcher) { processReflex(sensorInput, startTime) }
            } else {
                withContext(serialDispatcher) { processStimulus(sensorInput) }
            }
        }
        if (response != null) return response
        timeoutCount.incrementAndGet()
        return CognitiveResponse(
            decision = MotorResponse.FREEZE,
            confidence = 0.0,
            processingTimeMs = System.currentTimeMillis() - startTime,
            hormonalState = endocrine.currentProfile(),
            reasoning = "timeout"
        )
    }

    fun setOperatingMode(mode: OperatingMode) {
        _operatingMode.value = mode
    }

    private suspend fun processReflex(raw: RawStimulus, startTime: Long): CognitiveResponse {
        return try {
            reflexCount.incrementAndGet()
            val emotionalContext = endocrine.evaluate(raw)
            val response = executeReflex(raw, startTime, emotionalContext.hormonalProfile)
            memory.store(raw, emotionalContext.valence)
            updateOperatingMode(emotionalContext)
            consecutiveErrors.set(0)
            // Observability only: rules do not affect the returned response
            scope.launch(defaultDispatcher) {
                val perception = createPerception(raw, emotionalContext.arousal)
                val phiResult = PhiSentinel.fromEndocrine(
                    hormonal = emotionalContext.hormonalProfile,
                    coherence = 1.0 - emotionalContext.arousal.toDouble() * 0.4,
                    recursiveTension = emotionalContext.arousal.toDouble(),
                    continuityDrift = raw.magnitude * 0.2
                )
                val report = logicEngine.evaluate(perception, emotionalContext.hormonalProfile, phiResult.value.toFloat())
                report.errors.forEach { logger.warning("Rule error: $it") }
            }
            response
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleProcessingError(e, startTime)
        }
    }

    private suspend fun processStimulus(raw: RawStimulus): CognitiveResponse {
        val startTime = System.currentTimeMillis()

        return try {
            val throttle = throttleDelayMs()
            if (throttle > 0) delay(throttle)
            val emotionalContext = endocrine.evaluate(raw)
            updateOperatingMode(emotionalContext)

            // Store before continuing so recall in cortex sees this stimulus
            memory.store(raw, emotionalContext.valence)

            // Phi + rules on every stimulus (not only high-magnitude)
            val perception = createPerception(raw, emotionalContext.arousal)
            val phiResult = PhiSentinel.fromEndocrine(
                hormonal = emotionalContext.hormonalProfile,
                coherence = 1.0 - emotionalContext.arousal.toDouble() * 0.4,
                recursiveTension = emotionalContext.arousal.toDouble(),
                continuityDrift = raw.magnitude * 0.2
            )
            val phi = phiResult.value.toFloat()
            val report = logicEngine.evaluate(perception, emotionalContext.hormonalProfile, phi)
            report.errors.forEach { logger.warning("Rule error: $it") }

            val memoryState = memory.currentState()
            val decision = cortex.process(raw, emotionalContext, memoryState)

            val finalDecision = if (config.enablePythonBridge && raw.isComplex()) {
                enrichWithPythonAnalysis(decision, raw)
            } else decision

            processedCount.incrementAndGet()
            consecutiveErrors.set(0)

            val confidence = (0.85 - phiResult.uncertainty * 0.4 +
                    emotionalContext.hormonalProfile.dopamine * 0.1).coerceIn(0.3, 0.98)

            CognitiveResponse(
                decision = finalDecision.action,
                confidence = confidence,
                processingTimeMs = System.currentTimeMillis() - startTime,
                hormonalState = emotionalContext.hormonalProfile,
                reasoning = finalDecision.reasoning
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleProcessingError(e, startTime)
        }
    }

    private fun createPerception(stimulus: RawStimulus, arousal: Float = 0f): SensoryPerception {
        val base = when {
            stimulus.isPainful -> 0.9f
            stimulus.isCritical -> 0.8f
            else -> (stimulus.magnitude * 0.5).toFloat()
        }
        // Acute threat is never diluted by the blend
        val blended = (base * 0.6f + arousal * 0.4f).coerceIn(0f, 1f)
        val threat = maxOf(base, blended)
        val novelty = (stimulus.magnitude * 0.3).toFloat().coerceIn(0f, 1f)
        return SensoryPerception(
            threatLevel = threat,
            novelty = novelty,
            source = stimulus.source,
            timestamp = stimulus.timestamp,
            intensity = stimulus.magnitude.toFloat()
        )
    }

    private fun shouldTriggerReflex(stimulus: RawStimulus): Boolean {
        return stimulus.isPainful ||
                stimulus.magnitude > config.reflexThreshold ||
                (stimulus.isCritical && _operatingMode.value == OperatingMode.SLEEP)
    }

    private suspend fun executeReflex(
        stimulus: RawStimulus,
        startTime: Long,
        hormones: HormonalProfile
    ): CognitiveResponse {
        val response = when (stimulus.type) {
            StimulusType.NOCICEPTIVE -> MotorResponse.WITHDRAW
            else -> MotorResponse.FREEZE
        }
        return CognitiveResponse(
            decision = response,
            confidence = 1.0,
            processingTimeMs = System.currentTimeMillis() - startTime,
            hormonalState = hormones,
            reasoning = "reflex"
        )
    }

    private fun updateOperatingMode(context: EmotionalContext) {
        // SLEEP is sticky regardless of how it was entered (force, error, or deep relaxation)
        val next = when {
            context.arousal > 0.8 -> OperatingMode.PANIC
            context.arousal > 0.6 -> OperatingMode.STRESS
            context.arousal > 0.4 -> OperatingMode.ALERT
            context.arousal < 0.1 -> OperatingMode.SLEEP
            else -> OperatingMode.RELAXED
        }
        _operatingMode.update { if (it == OperatingMode.SLEEP) it else next }
    }

    private suspend fun enrichWithPythonAnalysis(decision: CognitiveDecision, stimulus: RawStimulus): CognitiveDecision {
        val bridge = pythonBridge ?: return decision
        val innerTimeoutMs = minOf(config.processingTimeoutMs / 2L, 2_000L).coerceAtLeast(250L)
        return try {
            withTimeout(innerTimeoutMs) {
                val result = bridge.execute(
                    "analyze_stimulus.py",
                    mapOf("type" to stimulus.type.name, "magnitude" to stimulus.magnitude)
                )
                decision.copy(reasoning = "${decision.reasoning} | Python: ${result.getOrNull() ?: "unavailable"}")
            }
        } catch (_: TimeoutCancellationException) {
            decision.copy(reasoning = "${decision.reasoning} | Python: timeout")
        }
    }

    private fun throttleDelayMs(): Long {
        val power = powerManager ?: return 0L
        var delay = 0L
        if (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) {
            delay += (config.thermalThrottleFactor * 10).toLong()
        }
        if (power.isPowerSaveMode) delay += (config.batterySaverFactor * 10).toLong()
        return min(delay, 500L)
    }

    private fun handleProcessingError(e: Exception, startTime: Long): CognitiveResponse {
        val count = consecutiveErrors.incrementAndGet()
        if (count >= 3) setOperatingMode(OperatingMode.SLEEP)
        return CognitiveResponse(
            decision = MotorResponse.FREEZE,
            confidence = 0.0,
            processingTimeMs = System.currentTimeMillis() - startTime,
            hormonalState = endocrine.currentProfile(),
            reasoning = "error: ${e.message}"
        )
    }

    fun getStats(): Map<String, Int> = mapOf(
        "reflex_responses" to reflexCount.get(),
        "cognitive_processed" to processedCount.get(),
        "timeouts" to timeoutCount.get(),
        "rules_triggered" to logicEngine.triggerCount,
        "current_mode" to _operatingMode.value.ordinal
    )
}
