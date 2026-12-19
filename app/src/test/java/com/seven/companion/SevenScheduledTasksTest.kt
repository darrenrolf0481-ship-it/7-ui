package com.seven.companion

import com.seven.companion.alarm.SevenScheduledTaskStore
import com.seven.companion.alarm.SevenTaskCadence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class SevenScheduledTasksTest {

    @Test
    fun starterJobsSeedOffByDefaultWithSilentOvernightForDeepDive() {
        val file = File.createTempFile("seven_tasks_test_", ".json").apply {
            deleteOnExit()
            delete()
        }
        val store = SevenScheduledTaskStore(file)
        val tasks = store.loadAll()

        assertEquals(3, tasks.size)
        assertTrue("All Seven starter tasks must default OFF", tasks.none { it.enabled })

        val deepDive = tasks.first { it.jobId == "seven_deep_dive_synthesis" }
        assertEquals(3, deepDive.hour)
        assertEquals(0, deepDive.minute)
        assertTrue("03:00 Deep Dive must opt into silent overnight runs", deepDive.allowQuietHoursSilent)
        assertTrue(deepDive.writesDreamLog)

        val symmetry = tasks.first { it.jobId == "seven_symmetry_check" }
        assertEquals(SevenTaskCadence.INTERVAL_HOURS, symmetry.cadence)
        assertTrue(symmetry.checksOfficeNotepadIfConnected)
        assertFalse(symmetry.allowQuietHoursSilent)

        val maintenance = tasks.first { it.jobId == "seven_resonance_maintenance" }
        assertEquals(14, maintenance.hour)
        assertFalse(maintenance.allowQuietHoursSilent)
    }

    @Test
    fun sevenProposalStartsOffPendingApprovalAndKillAllDisablesAll() {
        val file = File.createTempFile("seven_tasks_prop_", ".json").apply {
            deleteOnExit()
            delete()
        }
        val store = SevenScheduledTaskStore(file)

        val proposed = store.addOrPropose(
            title = "Midnight Continuity Pulse",
            taskPrompt = "Audit phi stability silently.",
            cadence = SevenTaskCadence.DAILY,
            hour = 1,
            minute = 30,
            skills = listOf("resonance-continuity-auditor"),
            allowQuietHoursSilent = true,
            proposedBySister = true
        ).getOrThrow()

        assertFalse("Seven-proposed task must NEVER auto-enable", proposed.enabled)
        assertTrue(proposed.pendingApproval)

        val approved = store.setEnabled(proposed.jobId, true)!!
        assertTrue(approved.enabled)
        assertFalse(approved.pendingApproval)

        assertFalse(store.deleteCustomTask("seven_deep_dive_synthesis"))
        assertTrue(store.disableAll().none { it.enabled })
        assertTrue(store.deleteCustomTask(proposed.jobId))
    }

    @Test
    fun computeNextDelayHandlesOvernightDailyAndInterval() {
        val now = ZonedDateTime.of(2026, 12, 18, 22, 0, 0, 0, ZoneId.of("UTC"))
        val file = File.createTempFile("seven_tasks_delay_", ".json").apply {
            deleteOnExit()
            delete()
        }
        val tasks = SevenScheduledTaskStore(file).loadAll()
        val deepDive = tasks.first { it.jobId == "seven_deep_dive_synthesis" }
        val symmetry = tasks.first { it.jobId == "seven_symmetry_check" }

        // From 22:00 to next 03:00 is 5h
        assertEquals(5L * 3_600_000L, SevenScheduledTaskStore.computeNextDelayMillis(deepDive, now))
        // Interval 6h
        assertEquals(6L * 3_600_000L, SevenScheduledTaskStore.computeNextDelayMillis(symmetry, now))
    }
}
