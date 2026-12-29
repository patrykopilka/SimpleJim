package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.data.toJsonString
import com.simplejim.tracker.strength.calculateStrengthHistory
import com.simplejim.tracker.strength.legacyStrengthSets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseBrowseTest {
    private val catalog = parseCatalog(
        sequenceOf(
            "Shoulder Press\t1\tbar\tSHOULDERS",
            "Military Press\t1\tbar\tSHOULDERS",
            "Hidden Lift\t1\tweight\tOTHER",
            "Hex Bar Deadlift\t0\t\tBACK",
            "Hex Bar Deadlift (Low Handles)\t0\t\tBACK",
            "Hex Bar Deadlift (High Handles)\t0\t\tBACK",
        ),
        sequenceOf("Shoulder Press", "Military Press", "Hidden Lift").map {
            "$it\tM\tlb\toverall\t\t20\t40\t60\t80\t100"
        },
    )
    private val browse = catalog.withBrowseList(listOf("Shoulder Press", "Hex Bar Deadlift",
        "Hex Bar Deadlift (Low Handles)", "Hex Bar Deadlift (High Handles)"))

    @Test
    fun hiddenTemplatesKeepTheirTablesRatingsAndPersonalRecords() {
        val original = listOf("Military Press", "Hidden Lift").map {
            WorkoutExercise(it, listOf(WorkoutSet(80.0, 1), WorkoutSet(75.0, 5)))
        }
        val history = listOf(WorkoutSession(1, 1, "", original))
        val before = strengthProfile(history, catalog, "M")
        val rows = browseTemplates(browse, emptyList())
        assertEquals(4, rows.count { it.visibleByDefault })
        assertEquals(original.map { it.name }, rows.filterNot { it.visibleByDefault }.map { it.name })
        assertEquals(catalog.templates.size, rows.size)
        assertEquals(catalog.standards, browse.standards)
        assertEquals(before, strengthProfile(history, browse, "M"))
        assertEquals(setOf("Military Press", "Hidden Lift"), before.ratings.keys)
        val records = calculateStrengthHistory(legacyStrengthSets(1, 1, history.single().exercises.toJsonString()))
        assertEquals(setOf("military press", "hidden lift"), records.keys)
        assertEquals(80.0, records.getValue("hidden lift").heaviestSingle!!.load.value, 0.0)
    }

    @Test
    fun loggedNamesStayVisibleAndOverheadPressUsesTheOriginalTableOnce() {
        val entries = browseTemplates(browse, listOf("Overhead Press", "  MILITARY press ", "Hidden Lift",
            "My Carry", "my carry"))
        assertEquals(7, entries.size)
        assertTrue(entries.all { it.visibleByDefault })
        assertEquals("Overhead Press", newExerciseName(entries.first().name))
        assertEquals("Shoulder Press", browse.match("Overhead Press")?.name)
        assertEquals("Military Press", browse.match("Military Press")?.name)
        assertTrue(entries.last().name.equals("my carry", ignoreCase = true))
        assertFalse(entries.last().hasStandards)
        val hex = entries.filter { it.name.startsWith("Hex Bar Deadlift") }
        assertEquals(3, hex.size)
        assertTrue(hex.all { !it.hasStandards && it.load == LoadConvention.NONE && it.muscle == Muscle.BACK })
    }

    @Test
    fun olderOrInvalidBrowseListsFallBackToTheFullCatalog() {
        for (names in listOf(emptyList(), listOf("Missing"), listOf("Hidden Lift", "Hidden Lift"))) {
            val fallback = catalog.withBrowseList(names)
            assertEquals(catalog, fallback)
            assertEquals(catalog.templates, browseTemplates(fallback, emptyList()))
        }
    }
}
