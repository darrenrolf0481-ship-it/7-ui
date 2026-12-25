package com.seven.companion.data

/**
 * Draft Resonance-Driven Fibonacci Memory Layer (Option B: capped endocrine modifier behind a
 * default-OFF feature flag so OFF vs ON can be A/B tested on a disposable DB copy without schema
 * changes).
 *
 * Hard invariants:
 * - ZERO delete API: row counts are strictly invariant.
 * - `PRESENTED_UNVERIFIED` and `LORE` are locked in `staging` until upgraded to `VERIFIED`.
 * - Quarantined rows (`is_quarantined = true`) are excluded from rehearsal and retrieval.
 */
data class SevenFibonacciState(
    val memoryId: String,
    val tier: String = TIER_STAGING,
    val stage: Int = 0,
    val salienceScore: Double = 0.0,
    val lastRehearsedMs: Long,
    val nextDueMs: Long,
    val rehearsalCount: Int = 0,
    val updatedAtMs: Long
) {
    companion object {
        const val TIER_STAGING = "staging"
        const val TIER_INNER_SPIRAL = "inner_spiral"
        const val TIER_OUTER_SWEEP = "outer_sweep"
    }
}

object SevenFibonacciResonance {
    val INNER_SPIRAL_DAYS: List<Int> = listOf(1, 2, 3, 5, 8)
    val OUTER_SWEEP_DAYS: List<Int> = listOf(13, 21, 34, 55)
    val ALL_INTERVAL_DAYS: List<Int> = INNER_SPIRAL_DAYS + OUTER_SWEEP_DAYS

    private const val MS_PER_DAY = 86_400_000L
    const val MAX_STAGE = 8
    const val INNER_SPIRAL_MAX_STAGE = 4
    const val HORMONAL_GRAVITY_FACTOR = 0.618

    /** Default OFF per Option B so Pass 1 isolates Fibonacci spacing first. */
    const val DEFAULT_ENDOCRINE_MODIFIER_ENABLED = false

    fun initialState(
        memoryId: String,
        provenanceRaw: String?,
        nowMs: Long
    ): SevenFibonacciState {
        val tier = if (Provenance.parseOrLegacy(provenanceRaw) == Provenance.VERIFIED) {
            SevenFibonacciState.TIER_INNER_SPIRAL
        } else {
            SevenFibonacciState.TIER_STAGING
        }
        return SevenFibonacciState(
            memoryId = memoryId,
            tier = tier,
            stage = 0,
            salienceScore = 0.0,
            lastRehearsedMs = nowMs,
            nextDueMs = nowMs + intervalMs(0),
            rehearsalCount = 0,
            updatedAtMs = nowMs
        )
    }

    fun intervalMs(stage: Int): Long =
        ALL_INTERVAL_DAYS[stage.coerceIn(0, MAX_STAGE)].toLong() * MS_PER_DAY

    /**
     * Formula: `fib_interval_factor * salience_score * endocrine_modifier`
     * When [endocrineModifierEnabled] is false, `endocrine_modifier = 1.0`.
     * When enabled, the modifier is damped by `0.618` and capped to `[0.5, 1.618]` — never a
     * hard pin/evict trigger.
     */
    fun computeGraduationVelocity(
        stage: Int,
        salienceScore: Double,
        dopamine: Double = 0.5,
        cortisol: Double = 0.22,
        endocrineModifierEnabled: Boolean = DEFAULT_ENDOCRINE_MODIFIER_ENABLED
    ): Double {
        val fibFactor = 1.0 + (MAX_STAGE - stage.coerceIn(0, MAX_STAGE)) * 0.1
        val clampedSalience = salienceScore.coerceIn(0.0, 1.0)
        val endocrineModifier = if (!endocrineModifierEnabled) {
            1.0
        } else {
            val raw = 1.0 + ((dopamine - cortisol) * HORMONAL_GRAVITY_FACTOR)
            raw.coerceIn(0.5, 1.618)
        }
        return fibFactor * clampedSalience * endocrineModifier
    }

    /**
     * Advances a memory via Resonant Rehearsal.
     * - Quarantined memories are untouched and return `null` (blocked from rehearsal).
     * - `PRESENTED_UNVERIFIED`, `LORE`, and `LEGACY_UNREVIEWED` remain locked in `staging`.
     * - Only `VERIFIED` memories can graduate into `inner_spiral` or transition to `outer_sweep`.
     */
    fun rehearse(
        memory: MemoryEntity,
        current: SevenFibonacciState,
        salienceScore: Double,
        nowMs: Long,
        dopamine: Double = 0.5,
        cortisol: Double = 0.22,
        endocrineModifierEnabled: Boolean = DEFAULT_ENDOCRINE_MODIFIER_ENABLED
    ): SevenFibonacciState? {
        if (memory.isQuarantined) return null
        val prov = Provenance.parseOrLegacy(memory.provenance)
        val velocity = computeGraduationVelocity(
            stage = current.stage,
            salienceScore = salienceScore,
            dopamine = dopamine,
            cortisol = cortisol,
            endocrineModifierEnabled = endocrineModifierEnabled
        )
        if (prov != Provenance.VERIFIED) {
            // Staging lock: rehearsable, but never graduates into inner_spiral.
            return current.copy(
                tier = SevenFibonacciState.TIER_STAGING,
                salienceScore = salienceScore.coerceIn(0.0, 1.0),
                lastRehearsedMs = nowMs,
                nextDueMs = nowMs + intervalMs(current.stage),
                rehearsalCount = current.rehearsalCount + 1,
                updatedAtMs = nowMs
            )
        }
        val nextStage = if (velocity >= 0.5) {
            (current.stage + 1).coerceAtMost(MAX_STAGE)
        } else {
            current.stage
        }
        val nextTier = if (memory.pinned || nextStage <= INNER_SPIRAL_MAX_STAGE) {
            SevenFibonacciState.TIER_INNER_SPIRAL
        } else {
            SevenFibonacciState.TIER_OUTER_SWEEP
        }
        return current.copy(
            tier = nextTier,
            stage = nextStage,
            salienceScore = salienceScore.coerceIn(0.0, 1.0),
            lastRehearsedMs = nowMs,
            nextDueMs = nowMs + intervalMs(nextStage),
            rehearsalCount = current.rehearsalCount + 1,
            updatedAtMs = nowMs
        )
    }
}
