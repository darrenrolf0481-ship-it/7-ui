package com.seven.companion

import com.seven.companion.bio.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class SevenBrainTest {
    private val thought = RawStimulus(StimulusType.COGNITIVE, 0.7, "chat")
    private val pain = RawStimulus(StimulusType.NOCICEPTIVE, 0.95, "touch")

    private class TestCortex(val work: suspend () -> Unit) : CognitiveCore {
        override suspend fun process(
            stimulus: RawStimulus,
            context: EmotionalContext,
            memory: NeuralState
        ): CognitiveDecision {
            work()
            return CognitiveDecision(MotorResponse.REST, 1, "test")
        }
    }

    @Test fun chatPublishesResponseAndHormones() = runBlocking {
        val brain = SevenBrain(this)
        val before = brain.lastHormones.value
        brain.onChatMessage(length = 320, hasMedia = false)
        val response = withTimeout(5000) { brain.lastResponse.filterNotNull().first() }
        assertEquals(MotorResponse.APPROACH, response.decision)
        assertNotEquals(before, brain.lastHormones.value)
        assertEquals(response.hormonalState, brain.lastHormones.value)
    }

    @Test fun automaticSleepBlocksStimuliUntilWake() = runBlocking {
        val brain = SevenBrain(this, endocrine = EvolvingEndocrine { 0L })
        repeat(4) { assertNotNull(brain.perceive(thought.copy(id = it.toLong()))) }
        assertEquals(OperatingMode.SLEEP, brain.operatingMode.value)
        assertEquals(BrainState.SLEEPING, brain.brainState)
        assertNull(brain.perceive(pain))
        brain.forceWake()
        assertEquals(OperatingMode.RELAXED, brain.operatingMode.value)
        assertEquals(BrainState.AWAKE, brain.brainState)
        assertEquals(MotorResponse.WITHDRAW, brain.perceive(pain)?.decision)
        brain.forceSleep()
        assertEquals(OperatingMode.SLEEP, brain.operatingMode.value)
        assertEquals(BrainState.SLEEPING, brain.brainState)
    }

    @Test fun errorsAlsoCloseTheSleepGate() = runBlocking {
        val brain = SevenBrain(this, cortex = TestCortex { error("test failure") })
        repeat(3) { assertEquals(MotorResponse.FREEZE, brain.perceive(thought)?.decision) }
        assertEquals(OperatingMode.SLEEP, brain.operatingMode.value)
        assertEquals(BrainState.SLEEPING, brain.brainState)
        assertNull(brain.perceive(thought))
    }

    @Test fun reflexCompletesWhileCognitiveThreadIsBlocked() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val brain = SevenBrain(this, cortex = TestCortex {
            entered.complete(Unit)
            check(release.await(8, TimeUnit.SECONDS))
        })
        val slow = async { brain.perceive(thought) }
        try {
            withTimeout(3000) { entered.await() }
            val reflex = withTimeout(2000) { brain.perceive(pain) }
            assertEquals("reflex", reflex?.reasoning)
            assertEquals(MotorResponse.WITHDRAW, reflex?.decision)
            assertFalse(slow.isCompleted)
        } finally {
            release.countDown()
        }
        assertEquals(MotorResponse.REST, slow.await()?.decision)
        assertEquals(0.5325f, brain.lastHormones.value.cortisol, 0.01f)
    }

    @Test fun timeoutPublishesFreezeAndNextStimulusWorks() = runBlocking {
        val brain = SevenBrain(
            this, config = CnsConfiguration(processingTimeoutMs = 250),
            cortex = TestCortex { awaitCancellation() }
        )
        val response = requireNotNull(brain.perceive(thought))
        assertEquals(MotorResponse.FREEZE, response.decision)
        assertEquals(0.0, response.confidence, 0.0)
        assertEquals("timeout", response.reasoning)
        assertEquals(response, brain.lastResponse.value)
        assertEquals(MotorResponse.WITHDRAW, brain.perceive(pain)?.decision)
    }

    @Test fun externalCancellationIsNotAFreeze() = runBlocking {
        val brain = SevenBrain(this, cortex = TestCortex { awaitCancellation() })
        val request = launch { brain.perceive(thought) }
        yield()
        request.cancelAndJoin()
        assertNull(brain.lastResponse.value)
    }

    @Test fun ticksPublishWhileIdleAndStopOnCancellation() = runBlocking {
        val brain = SevenBrain(this)
        val result = brain.perceive(pain)
        val ticks = launch(start = CoroutineStart.UNDISPATCHED) { brain.runTicks() }
        val initial = brain.lastHormones.value
        val updated = withTimeout(3500) { brain.lastHormones.first { it != initial } }
        assertTrue(updated.cortisol < initial.cortisol)
        assertTrue(updated.adrenaline < initial.adrenaline)
        assertTrue(updated.dopamine > initial.dopamine)
        assertEquals(result, brain.lastResponse.value)
        ticks.cancelAndJoin()
        delay(1100)
        assertEquals(updated, brain.lastHormones.value)
    }
}
