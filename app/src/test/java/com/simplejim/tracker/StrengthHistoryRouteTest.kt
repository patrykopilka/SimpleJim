package com.simplejim.tracker

import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.strength.SavedStrengthSet
import com.simplejim.tracker.strength.calculateStrengthHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthHistoryRouteTest {
    private val exercise = SavedStrengthSet(1, 100, "My Row", EnteredLoad(50.0, LoadUnit.Pounds), 6)
    private val saved = calculateStrengthHistory(listOf(exercise))

    @Test fun shortcutKeepsTheSelectedExerciseThroughLoadRetryAndRefresh() {
        val opened = StrengthHistoryState.open("  MY   row ")
        assertEquals("my row", opened.selectedKey)
        assertFalse(opened.backToExercises)

        val retried = opened.copy(failedToLoad = true).withLoadedExercises(saved)
        assertEquals("my row", retried.selectedKey)
        assertFalse(retried.failedToLoad)
        val refreshed = retried.withLoadedExercises(
            calculateStrengthHistory(listOf(exercise, exercise.copy(sessionId = 2, performedAt = 200))),
        )
        assertEquals(2, refreshed.exercises.getValue(requireNotNull(refreshed.selectedKey)).sessions.size)
        assertFalse(refreshed.backToExercises)
    }

    @Test fun missingShortcutAndNormalEntryBothLeadToThePicker() {
        for (name in listOf(null, "Missing")) {
            val picker = StrengthHistoryState.open(name).withLoadedExercises(saved)
            assertTrue(picker.isOpen)
            assertNull(picker.selectedKey)
            assertFalse(picker.backToExercises)
            assertTrue(picker.copy(selectedKey = "my row").backToExercises)
        }
    }
}
