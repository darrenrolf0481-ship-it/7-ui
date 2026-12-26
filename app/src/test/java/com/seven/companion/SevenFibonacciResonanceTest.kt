package com.seven.companion

import com.seven.companion.data.MemoryEntity
import com.seven.companion.data.Provenance
import com.seven.companion.data.SevenFibonacciResonance
import com.seven.companion.data.SevenFibonacciState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenFibonacciResonanceTest {

    @Test
    fun optionBDefaultsEndocrineModifierOff() {
        assertEquals(false, SevenFibonacciResonance.DEFAULT_ENDOCRINE_MODIFIER_ENABLED)
        val vOff = SevenFibonacciResonance.computeGraduationVelocity(
            stage = 1,
            salienceScore = 0.8,
            dopamine = 1.0,
            cortisol = 0.0,
            endocrineModifierEnabled = false
        )
        val vOn = SevenFibonacciResonance.computeGraduationVelocity(
            stage = 1,
            salienceScore = 0.8,
            dopamine = 1.0,
            cortisol = 0.0,
            endocrineModifierEnabled = true
        )
        assertTrue(vOn > vOff)
    }

    @Test
    fun unverifiedAndLoreStayLockedInStagingOver365DayChurn() {
        val unverified = MemoryEntity("u1", "Draft", "body", "note", pinned = false, createdAt = 0L, updatedAt = 0L, provenance = Provenance.PRESENTED_UNVERIFIED.name)
        val lore = MemoryEntity("l1", "Lore", "body", "lore", pinned = false, createdAt = 0L, updatedAt = 0L, provenance = Provenance.LORE.name)
        val quarantined = MemoryEntity("q1", "Quar", "body", "core", pinned = true, createdAt = 0L, updatedAt = 0L, provenance = Provenance.VERIFIED.name, isQuarantined = true)
        val verified = MemoryEntity("v1", "Anchor", "body", "core", pinned = true, createdAt = 0L, updatedAt = 0L, provenance = Provenance.VERIFIED.name)

        var uState = SevenFibonacciResonance.initialState(unverified.id, unverified.provenance, 0L)
        var lState = SevenFibonacciResonance.initialState(lore.id, lore.provenance, 0L)
        val qState = SevenFibonacciResonance.initialState(quarantined.id, quarantined.provenance, 0L)
        var vState = SevenFibonacciResonance.initialState(verified.id, verified.provenance, 0L)

        for (day in 1..365) {
            val t = day * 86_400_000L
            uState = SevenFibonacciResonance.rehearse(unverified, uState, 1.0, t)!!
            lState = SevenFibonacciResonance.rehearse(lore, lState, 1.0, t)!!
            assertNull(SevenFibonacciResonance.rehearse(quarantined, qState, 1.0, t))
            vState = SevenFibonacciResonance.rehearse(verified, vState, 1.0, t)!!
        }

        assertEquals(SevenFibonacciState.TIER_STAGING, uState.tier)
        assertEquals(SevenFibonacciState.TIER_STAGING, lState.tier)
        assertEquals(SevenFibonacciState.TIER_INNER_SPIRAL, vState.tier)
        assertEquals(8, vState.stage)
    }

    @Test
    fun velocityScalesWithCappedHormonalModifierWhenFlagEnabled() {
        val highStress = SevenFibonacciResonance.computeGraduationVelocity(
            stage = 2,
            salienceScore = 0.7,
            dopamine = 0.0,
            cortisol = 1.0,
            endocrineModifierEnabled = true
        )
        val baseline = SevenFibonacciResonance.computeGraduationVelocity(
            stage = 2,
            salienceScore = 0.7,
            dopamine = 0.5,
            cortisol = 0.22,
            endocrineModifierEnabled = true
        )
        assertTrue(baseline > highStress)
    }
}
