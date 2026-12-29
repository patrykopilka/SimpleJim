package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.foundationalTimeline
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthProfileTest {
    private val pounds = StandardRow("M", "lb", "overall", null, listOf(30.0, 60.0, 90.0, 120.0, 150.0))
    private val press = ExerciseTemplate("Press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.CHEST)
    private val presses = ExerciseCatalog(listOf(press), mapOf(press.name to listOf(pounds)))

    private fun lift(name: String, vararg sets: WorkoutSet) = WorkoutExercise(name, sets.toList())

    private fun session(time: Long, vararg exercises: WorkoutExercise) =
        WorkoutSession(id = time, performedAt = time, notes = "", exercises = exercises.toList())

    private fun pressSession(time: Long, vararg sets: WorkoutSet) = session(time, lift(press.name, *sets))

    @Test
    fun allTimeBestWinsEvenWithinOneBandAndRepeatedSetsCannotInflateTheResult() {
        val best = pressSession(10, WorkoutSet(98.0, 1))
        val recent = pressSession(30, WorkoutSet(95.0, 1), WorkoutSet(95.0, 1))
        val older = pressSession(5, WorkoutSet(92.0, 1))
        val expected = strengthProfile(listOf(best), presses, "M")
        val history = listOf(recent, best, older)
        assertEquals(expected, strengthProfile(history, presses, "M"))
        assertEquals(expected, strengthProfile(history.reversed(), presses, "M"))
        assertEquals(10L, expected.byMuscle.getValue(Muscle.CHEST).single().performedAt)
    }

    @Test
    fun singlesUseActualLoadAndEpleyUsesUnroundedTwoThroughTenRepBoundaries() {
        fun rating(weight: Double, reps: Int): LiftRating {
            val history = listOf(pressSession(1, WorkoutSet(weight, reps)))
            return strengthProfile(history, presses, "M").ratings.getValue("Press")
        }
        val single = rating(119.0, 1)
        assertFalse(single.estimated)
        assertEquals("Intermediate", single.band)
        assertEquals(0, single.value.compareTo(BigDecimal("119")))
        for (estimate in listOf(rating(112.5, 2), rating(90.0, 10))) {
            assertTrue(estimate.estimated)
            assertEquals("lb", estimate.unit)
            assertEquals(0, estimate.value.compareTo(BigDecimal("120")))
            assertEquals("Advanced", estimate.band)
        }
        assertEquals("Intermediate", rating(Math.nextDown(90.0), 10).band)
        val sets = pressSession(1, WorkoutSet(119.0, 1), WorkoutSet(90.0, 10), WorkoutSet(200.0, 11))
        assertEquals(rating(90.0, 10), strengthProfile(listOf(sets), presses, "M").ratings.getValue("Press"))
    }

    @Test
    fun equalResultsPreferARealSingleAndThenTheMoreRecentSingleInEitherOrder() {
        val history = listOf(
            pressSession(10, WorkoutSet(120.0, 1)),
            pressSession(20, WorkoutSet(120.0, 1)),
            pressSession(30, WorkoutSet(100.0, 6)),
        )
        val result = strengthProfile(history, presses, "M")
        assertEquals(result, strengthProfile(history.reversed(), presses, "M"))
        val best = result.ratings.getValue("Press")
        assertEquals(20L, best.performedAt)
        assertFalse(best.estimated)
    }

    @Test
    fun tiedEstimatesInOneWorkoutPreferTheHeavierSetRegardlessOfOrder() {
        val heavy = WorkoutSet(100.0, 6)
        val light = WorkoutSet(90.0, 10)
        val a = strengthProfile(listOf(pressSession(1, heavy, light)), presses, "M")
        val b = strengthProfile(listOf(pressSession(1, light, heavy)), presses, "M")
        assertEquals(a, b)
        assertEquals(6, b.ratings.getValue("Press").reps)
    }

    @Test
    fun aliasesCombineOnlyKnownLiftsAndExactCatalogMatchesTakePrecedence() {
        val names = listOf("Shoulder Press", "Bent Over Row", "Seated Shoulder Press")
        val catalog = ExerciseCatalog(names.map { press.copy(name = it) }, names.associateWith { listOf(pounds) })
        val entry = session(
            1,
            lift("  OVERHEAD   press  ", WorkoutSet(90.0, 1)),
            lift("Shoulder Press", WorkoutSet(60.0, 1)),
            lift("barbell-row", WorkoutSet(95.0, 1)),
            lift("Seated Shoulder Press", WorkoutSet(120.0, 1)),
            lift("Unlisted Shoulder Press", WorkoutSet(200.0, 1)),
        )
        val result = strengthProfile(listOf(entry), catalog, "M")
        assertEquals(names.toSet(), result.ratings.keys)
        assertEquals("OVERHEAD   press", result.ratings.getValue("Shoulder Press").sourceName)
        assertEquals(90.0, result.ratings.getValue("Shoulder Press").weightLb, 0.0)
        assertEquals(120.0, result.ratings.getValue("Seated Shoulder Press").weightLb, 0.0)
        assertEquals(setOf("Unlisted Shoulder Press"), result.unrated.keys)
        assertEquals("  OVERHEAD   press  ", entry.exercises.first().name)
        val exact = press.copy(name = "Overhead Press")
        assertEquals(exact, catalog.copy(templates = catalog.templates + exact).match("overhead press"))
        assertNull(catalog.match("Shoulder"))
    }

    @Test
    fun bodyweightRepsAndAddedSinglesUseDifferentScalesAndNeverEstimateAddedWeight() {
        val template = ExerciseTemplate("Pull Ups", hasStandards = true, muscle = Muscle.BACK)
        val reps = pounds.copy(unit = "reps", levels = listOf(null, 2.0, 4.0, 6.0, 8.0))
        val added = pounds.copy(unit = "load-lb", levels = listOf(-10.0, 0.0, 10.0, 20.0, 30.0))
        val catalog = ExerciseCatalog(listOf(template), mapOf(template.name to listOf(reps, added)))
        fun best(vararg sets: WorkoutSet): LiftRating {
            val history = listOf(session(1, lift("Pull-up", *sets)))
            return strengthProfile(history, catalog, "M").ratings.getValue("Pull Ups")
        }
        assertEquals("Beginner", best(WorkoutSet(0.0, 1)).band)
        val single = WorkoutSet(20.0, 1)
        val rated = best(WorkoutSet(0.0, 4), single, WorkoutSet(100.0, 2))
        assertEquals("load-lb", rated.unit)
        assertEquals("Advanced", rated.band)
        assertFalse(rated.estimated)
        val tied = WorkoutSet(0.0, 6)
        assertEquals("reps", best(tied, single).unit)
        assertEquals(best(tied, single), best(single, tied))
        val invalid = session(2, lift("Pull Ups", WorkoutSet(-5.0, 1), WorkoutSet(50.0, 3)))
        assertEquals(setOf("Pull Ups"), strengthProfile(listOf(invalid), catalog, "M").unrated.keys)
    }

    @Test
    fun unreadableSessionsAndInvalidIdsDatesOrSetsCannotDisplaceAValidSet() {
        val heavy = pressSession(1, WorkoutSet(200.0, 1))
        val history = listOf(
            heavy.copy(hasUnreadableDetails = true),
            heavy.copy(id = 0),
            heavy.copy(id = -1),
            heavy.copy(performedAt = 0),
            heavy.copy(performedAt = -1),
            pressSession(
                2, WorkoutSet(Double.NaN, 1), WorkoutSet(Double.POSITIVE_INFINITY, 2),
                WorkoutSet(-5.0, 1), WorkoutSet(0.0, 9), WorkoutSet(200.0, 0),
                WorkoutSet(200.0, -1), WorkoutSet(200.0, 11), WorkoutSet(65.0, 1),
            ),
            session(3, lift("   ", WorkoutSet(200.0, 1)), lift("Custom lift", WorkoutSet(200.0, 1))),
        )
        val result = strengthProfile(history, presses, "M")
        assertEquals(5, result.skippedSessions)
        assertEquals(65.0, result.ratings.getValue("Press").weightLb, 0.0)
        assertEquals(setOf("Custom lift"), result.unrated.keys)
    }

    @Test
    fun referenceMustBeUniqueUsableAndMatchSexUnitAndOverallDimension() {
        val history = listOf(pressSession(1, WorkoutSet(90.0, 1)))
        val alternative = pounds.copy(sex = "F")
        val options = listOf(
            alternative,
            pounds.copy(unit = "kg"),
            pounds.copy(unit = "ratio"),
            pounds.copy(dimension = "age", axis = 30.0),
            pounds.copy(dimension = "bodyweight", axis = 150.0),
            pounds.copy(levels = pounds.levels.reversed()),
        )
        fun catalog(rows: List<StandardRow>) = presses.copy(standards = mapOf("Press" to rows))
        val missing = strengthProfile(history, catalog(options), "M")
        assertTrue(missing.ratings.isEmpty())
        assertEquals(setOf("Press"), missing.unrated.keys)
        assertEquals(3, strengthProfile(history, catalog(options), "F").ratings.getValue("Press").level)
        assertTrue(strengthProfile(history, catalog(listOf(pounds, pounds)), "M").ratings.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { strengthProfile(history, presses, "X") }
    }

    @Test
    fun missingUnusableAndBelowBeginnerAreDistinctAndValidSetsClearAnEarlierSkip() {
        val empty = strengthProfile(emptyList(), presses, "M")
        assertTrue(empty.ratings.isEmpty() && empty.byMuscle.isEmpty() && empty.unrated.isEmpty())
        val invalid = pressSession(1, WorkoutSet(150.0, 11))
        val skipped = strengthProfile(listOf(invalid), presses, "M")
        assertTrue(skipped.byMuscle.isEmpty())
        assertEquals(setOf("Press"), skipped.unrated.keys)
        val light = pressSession(2, WorkoutSet(29.0, 1))
        val result = strengthProfile(listOf(invalid, light), presses, "M")
        assertEquals(result, strengthProfile(listOf(light, invalid), presses, "M"))
        assertTrue(result.unrated.isEmpty())
        val rated = result.byMuscle.getValue(Muscle.CHEST).single()
        assertEquals(0, rated.level)
        assertEquals("Below Beginner", rated.band)
    }

    @Test
    fun allCensoredRepsDurationsAndCarriesDoNotProduceInventedRatings() {
        val catalog = parseCatalog(
            sequenceOf("Censored\t1\t", "Hold\t1\t", "Carry\t1\tcarry", "No data\t0\t"),
            sequenceOf(
                "Censored\tM\treps\toverall\t\t<1\t<1\t<1\t<1\t<1",
                "Hold\tM\tsec\toverall\t\t1\t2\t3\t4\t5",
                "Carry\tM\tlb\toverall\t\t1\t2\t3\t4\t5",
            ),
        )
        val entry = session(
            1, lift("Censored", WorkoutSet(0.0, 4)), lift("Hold", WorkoutSet(0.0, 5)),
            lift("Carry", WorkoutSet(50.0, 1)), lift("No data", WorkoutSet(10.0, 1)),
        )
        val result = strengthProfile(listOf(entry), catalog, "M")
        assertTrue(result.ratings.isEmpty())
        assertEquals(catalog.templates.map { it.name }.toSet(), result.unrated.keys)
        assertTrue(result.unrated.getValue("Hold").contains("timed"))
        assertEquals("No comparable standard", result.unrated["Censored"])
    }

    @Test
    fun catalogMusclesStillGroupDistinctLiftsByLevelThenRecency() {
        val names = listOf("Alpha", "Bravo", "Charlie", "Delta", "Unassigned")
        val catalog = parseCatalog(
            names.asSequence().map { if (it == "Unassigned") "$it\t1\tbar" else "$it\t1\tbar\tBACK" },
            names.asSequence().map { "$it\tM\tlb\toverall\t\t10\t20\t30\t40\t50" },
        )
        val history = listOf(
            session(1, lift("Charlie", WorkoutSet(50.0, 1)), lift("Alpha", WorkoutSet(30.0, 1))),
            session(2, lift("Delta", WorkoutSet(30.0, 1)), lift("Bravo", WorkoutSet(30.0, 1))),
            session(3, lift("Unassigned", WorkoutSet(10.0, 1))),
        )
        val groups = strengthProfile(history, catalog, "M").byMuscle
        assertEquals(listOf("Charlie", "Bravo", "Delta", "Alpha"), groups.getValue(Muscle.BACK).map { it.exercise })
        assertEquals("Unassigned", groups.getValue(Muscle.OTHER).single().exercise)
        assertEquals(Muscle.entries - Muscle.OTHER, radarMuscles)
        assertFalse(Muscle.OTHER in radarMuscles)
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(sequenceOf("Invalid\t0\t\tUNKNOWN"), emptySequence())
        }
    }

    @Test
    fun sixHomeGroupsAreIndependentOfTheCatalogMuscleColumn() {
        val deadlift = press.copy(name = "Deadlift", muscle = Muscle.BACK)
        val catalog = ExerciseCatalog(listOf(deadlift), mapOf(deadlift.name to listOf(pounds)))
        val log = listOf(session(1, lift(deadlift.name, WorkoutSet(180.0, 1))))
        assertEquals(setOf(Muscle.BACK), strengthProfile(log, catalog, "M").byMuscle.keys)

        val lifter = LifterProfile("M", 28, BigDecimal("85"), "kg")
        val home = foundationalTimeline(log, lifter, emptyMap(), Instant.ofEpochMilli(1), ZoneOffset.UTC)
        val groups = home.current.ratings.groups
        assertEquals(6, groups.size)
        assertEquals(setOf(StrengthGroup.GLUTES_HAMSTRINGS), groups.filterValues { it != null }.keys)
        assertNull(groups.getValue(StrengthGroup.BACK))
    }
}
