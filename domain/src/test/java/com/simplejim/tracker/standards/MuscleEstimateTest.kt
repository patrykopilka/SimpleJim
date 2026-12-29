package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.scoring.foundationalTimeline
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleEstimateTest {
    private val lifter = LifterProfile("M", 30, BigDecimal("160"), "lb")
    private val press = ExerciseTemplate("Press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.CHEST)
    private val single = WorkoutSet(100.0, 1)

    private fun session(id: Long, name: String, vararg sets: WorkoutSet) =
        WorkoutSession(id, id * 1000, "", listOf(WorkoutExercise(name, sets.toList())))

    // Place the 100 lb single exactly at the specified level, or below all five thresholds for zero.
    private fun thresholds(level: Int) = (1..5).map { 100.0 + (it - level) * 10 }
    private fun rows(weight: Int, age: Int) = listOf(
        StandardRow("M", "lb", "bodyweight", 160.0, thresholds(weight)),
        StandardRow("M", "lb", "age", 30.0, thresholds(age)),
        StandardRow("M", "lb", "overall", null, thresholds(3)),
    )

    @Test
    fun homeUsesTheUnroundedProfileMassAndAnIndexIndependentOfTableBands() {
        val log = listOf(session(1, "Dumbbell Bench Press", WorkoutSet(80.0, 5)))
        val lb = LifterProfile("M", 58, BigDecimal("217.5"), "lb")
        val kg = lb.copy(weight = lb.weightIn("kg"), weightUnit = "kg")
        fun result(profile: LifterProfile) =
            foundationalTimeline(log, profile, emptyMap(), Instant.ofEpochMilli(1000), ZoneOffset.UTC).current

        val scored = result(lb)
        assertEquals(scored, result(kg))
        val chest = requireNotNull(scored.ratings.groups[StrengthGroup.CHEST])
        assertEquals(82.29, chest.score, 0.01)
        assertEquals(StrengthLevel.INTERMEDIATE, chest.level)
        assertTrue(chest.estimated && chest.provisional)
        assertTrue(result(lb.copy(sex = "F")).lifts.getValue(Lift.BENCH).score > chest.score)
    }

    @Test
    fun allPairsIncludingZeroUseEqualWeightsAndRetainHalfSteps() {
        val history = listOf(session(1L, press.name, single))
        for (weight in 0..5) for (age in 0..5) {
            val catalog = ExerciseCatalog(listOf(press), mapOf(press.name to rows(weight, age)))
            val dashboard = strengthDashboard(history, catalog, "M", lifter)
            val estimate = dashboard.estimates.getValue(Muscle.CHEST)
            assertEquals("weight $weight, age $age", (weight + age) / 2.0, estimate.score, 0.0)
            assertEquals(weight, requireNotNull(estimate.weight).level)
            assertEquals(age, requireNotNull(estimate.age).level)
            assertNull(estimate.overall)
        }
    }

    @Test
    fun differentLiftsCanLeadEachTableAndExtraSetsNeverIncreaseTheirInfluence() {
        val incline = press.copy(name = "Incline")
        val catalog = ExerciseCatalog(
            listOf(press, incline),
            mapOf(press.name to rows(5, 1), incline.name to rows(0, 4)),
        )
        val first = session(1L, press.name, single)
        val second = session(2L, incline.name, single)
        val repeated = session(3L, incline.name, single, single, single)
        for (history in listOf(listOf(first, second), listOf(repeated, second, first))) {
            val dashboard = strengthDashboard(history, catalog, "M", lifter)
            val estimate = dashboard.estimates.getValue(Muscle.CHEST)
            assertEquals(4.5, estimate.score, 0.0)
            assertEquals(dashboard.primary.ratings.getValue(press.name), estimate.weight)
            assertEquals(requireNotNull(dashboard.age).ratings.getValue(incline.name), estimate.age)
        }
    }

    @Test
    fun aSingleAvailableTableRetainsItsScoreAndSource() {
        val catalog = ExerciseCatalog(listOf(press), mapOf(press.name to rows(1, 5)))
        val history = listOf(session(1L, press.name, single))
        fun estimate(person: LifterProfile?) =
            strengthDashboard(history, catalog, "M", person).estimates.getValue(Muscle.CHEST)

        val weightOnly = estimate(lifter.copy(age = 95))
        assertEquals(1.0, weightOnly.score, 0.0)
        assertEquals(1, requireNotNull(weightOnly.weight).level)
        assertNull(weightOnly.age)
        assertNull(weightOnly.overall)

        val ageOnly = estimate(lifter.copy(weight = BigDecimal("350")))
        assertEquals(5.0, ageOnly.score, 0.0)
        assertEquals(5, requireNotNull(ageOnly.age).level)
        assertNull(ageOnly.weight)
        assertNull(ageOnly.overall)

        for (overall in listOf(estimate(null), estimate(lifter.copy(age = 95, weight = BigDecimal("350"))))) {
            assertEquals(3.0, overall.score, 0.0)
            assertEquals(3, requireNotNull(overall.overall).level)
            assertNull(overall.weight)
            assertNull(overall.age)
        }
    }

    @Test
    fun absentAndFullyBoundedRowsAreMissingOnlyForTheAffectedMuscle() {
        val catalog = parseCatalog(
            sequenceOf("Curl\t1\tbar\tBICEPS", "Crunch\t1\t\tCORE"),
            sequenceOf(
                "Curl\tM\tlb\tage\t30\t20\t40\t60\t80\t100",
                "Crunch\tM\treps\tbodyweight\t160\t2\t4\t6\t8\t10",
                "Crunch\tM\treps\tage\t30\t<1\t<1\t<1\t<1\t<1",
            ),
        )
        val history = listOf(session(1L, "Curl", single), session(2L, "Crunch", WorkoutSet(0.0, 8)))
        val estimates = strengthDashboard(history, catalog, "M", lifter).estimates
        assertEquals(setOf(Muscle.BICEPS, Muscle.CORE), estimates.keys)
        assertEquals(5.0, estimates.getValue(Muscle.BICEPS).score, 0.0)
        assertNull(estimates.getValue(Muscle.BICEPS).weight)
        assertEquals(4.0, estimates.getValue(Muscle.CORE).score, 0.0)
        assertNull(estimates.getValue(Muscle.CORE).age)
    }

    @Test
    fun aRealZeroIsRatedButUnloggedLiftsAndOtherNeverProvideSpokes() {
        val other = press.copy(name = "Mixed", muscle = Muscle.OTHER)
        val back = press.copy(name = "Row", muscle = Muscle.BACK)
        val catalog = ExerciseCatalog(
            listOf(press, other, back),
            mapOf(press.name to rows(0, 0), other.name to rows(5, 5), back.name to rows(5, 5)),
        )
        val history = listOf(session(1L, other.name, single), session(2L, back.name, WorkoutSet(100.0, 11)))
        val sparse = strengthDashboard(history, catalog, "M", lifter)
        assertTrue(other.name in sparse.primary.ratings)
        assertTrue(sparse.estimates.isEmpty())
        val rated = strengthDashboard(history + session(3L, press.name, single), catalog, "M", lifter)
        assertEquals(setOf(Muscle.CHEST), rated.estimates.keys)
        assertEquals(0.0, rated.estimates.getValue(Muscle.CHEST).score, 0.0)
    }

    @Test
    fun oneExerciseCanContributeDifferentSetsWithoutAveragingRepsWithPounds() {
        val catalog = parseCatalog(
            sequenceOf("Pull Ups\t1\t\tBACK"),
            sequenceOf(
                "Pull Ups\tM\treps\tbodyweight\t160\t1\t2\t4\t6\t8",
                "Pull Ups\tM\treps\tage\t30\t1\t4\t8\t10\t12",
                "Pull Ups\tM\tload-lb\tbodyweight\t160\t-10\t0\t20\t40\t60",
                "Pull Ups\tM\tload-lb\tage\t30\t-10\t0\t5\t10\t20",
            ),
        )
        val history = listOf(session(1L, "Pull Ups", WorkoutSet(0.0, 6), WorkoutSet(20.0, 1)))
        val estimate = strengthDashboard(history, catalog, "M", lifter).estimates.getValue(Muscle.BACK)
        assertEquals(4.5, estimate.score, 0.0)
        val weight = requireNotNull(estimate.weight)
        val age = requireNotNull(estimate.age)
        assertEquals("reps", weight.unit)
        assertEquals(6, weight.reps)
        assertEquals("load-lb", age.unit)
        assertEquals(20.0, age.weightLb, 0.0)
    }
}
