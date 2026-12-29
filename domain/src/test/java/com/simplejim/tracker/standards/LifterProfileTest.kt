package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LifterProfileTest {
    private val lifter = LifterProfile("M", 33, BigDecimal("165"), "lb")
    private val press = ExerciseTemplate(
        "Shoulder Press", hasStandards = true, load = LoadConvention.BAR, muscle = Muscle.SHOULDERS,
    )
    private val lower = StandardRow("M", "lb", "bodyweight", 160.0, listOf(20.0, 40.0, 60.0, 80.0, 100.0))
    private val upper = lower.copy(axis = 170.0, levels = listOf(50.0, 100.0, 150.0, 200.0, 250.0))
    private val younger = lower.copy(dimension = "age", axis = 30.0)
    private val older = upper.copy(dimension = "age", axis = 35.0)
    private val overall = lower.copy(
        dimension = "overall", axis = null, levels = listOf(30.0, 60.0, 90.0, 120.0, 150.0),
    )

    private fun history(name: String, vararg sets: WorkoutSet) = listOf(
        WorkoutSession(1L, 1000L, "", listOf(WorkoutExercise(name, sets.toList()))),
    )

    private fun score(
        rows: List<StandardRow>,
        person: LifterProfile = lifter,
        dimension: String = "bodyweight",
        set: WorkoutSet = WorkoutSet(100.0, 1),
    ): StrengthProfile {
        val catalog = ExerciseCatalog(listOf(press), mapOf(press.name to rows))
        return strengthProfile(history("Overhead Press", set), catalog, person.sex, person, dimension)
    }

    @Test
    fun parsingAcceptsWholeYearsAndBothDecimalSeparatorsAndRejectsMalformedValues() {
        val profile = requireNotNull(LifterProfile.parse("F", "32", "67,125", "kg"))
        assertEquals(LifterProfile("F", 32, BigDecimal("67.125"), "kg"), profile)
        assertEquals(profile, LifterProfile.parse("F", "32", "67.125", "kg"))
        assertEquals(1, LifterProfile.parse("M", "1", "160", "lb")?.age)
        assertEquals(120, LifterProfile.parse("M", "120", "160", "lb")?.age)
        for (age in listOf("", "0", "-1", "121", "32.5", "3e1", "999999999999")) {
            assertNull(age, LifterProfile.parse("M", age, "160", "lb"))
        }
        for (weight in listOf("", "0", "0.000", "-5", "NaN", "1e2", "80kg", "1.,2", "10000", "160.1234")) {
            assertNull(weight, LifterProfile.parse("M", "35", weight, "lb"))
        }
        assertNull(LifterProfile.parse("X", "35", "160", "lb"))
        assertNull(LifterProfile.parse("M", "35", "160", "oz"))
    }

    @Test
    fun referenceRangesDependOnSexAndUnitAndIncludeTheirEndpoints() {
        for (age in listOf(14, 15, 90, 91)) {
            assertEquals(age in 15..90, lifter.copy(age = age).ageInRange)
        }
        fun checkRange(sex: String, unit: String, low: Int, high: Int) {
            fun supported(weight: BigDecimal) = lifter.copy(sex = sex, weightUnit = unit, weight = weight).weightInRange
            assertTrue(supported(low.toBigDecimal()))
            assertTrue(supported(high.toBigDecimal()))
            assertFalse(supported(low.toBigDecimal() - BigDecimal("0.001")))
            assertFalse(supported(high.toBigDecimal() + BigDecimal("0.001")))
        }
        checkRange("M", "lb", 110, 310)
        checkRange("F", "lb", 90, 260)
        checkRange("M", "kg", 50, 140)
        checkRange("F", "kg", 40, 120)
    }

    @Test
    fun changingWeightUnitsUsesTheExactConversionWithoutRewritingTheOriginalInput() {
        val pounds = lifter.copy(weight = BigDecimal("200"))
        assertEquals(0, BigDecimal("90.718474").compareTo(pounds.weightIn("kg")))
        assertEquals(0, BigDecimal("200").compareTo(pounds.weightIn("lb")))
        val kilos = lifter.copy(weight = BigDecimal("80"), weightUnit = "kg")
        assertEquals(176.36981, kilos.weightIn("lb").toDouble(), 0.00001)
        assertEquals(BigDecimal("80"), kilos.weight)
    }

    @Test
    fun sexAgeAndBodyweightChangesRerateTheSameAliasIndependentlyOfOverall() {
        val rows = listOf(older, younger, overall, upper, lower, upper.copy(sex = "F", axis = 165.0))
        fun result(person: LifterProfile, dimension: String) =
            score(rows, person, dimension).byMuscle.getValue(Muscle.SHOULDERS).single()
        val age = result(lifter, "age")
        assertEquals("Overhead Press", age.sourceName)
        assertEquals(press.name, age.exercise)
        assertEquals("Novice", age.band)
        assertEquals("Elite", result(lifter.copy(age = 32), "age").band)
        assertEquals("Elite", result(lifter, "bodyweight").band)
        assertEquals("Novice", result(lifter.copy(sex = "F"), "bodyweight").band)
        assertEquals("Intermediate", result(lifter, "overall").band)
        assertEquals(age.band, result(lifter.copy(weight = BigDecimal("350")), "age").band)
        assertEquals("Elite", result(lifter.copy(age = 100), "bodyweight").band)
    }

    @Test
    fun dashboardSeparatesTheTwoRatingsAndOnlyFallsBackWhenOutsideThePublishedRanges() {
        val rows = listOf(overall, lower, upper, younger, older)
        val source = ExerciseCatalog(listOf(press), mapOf(press.name to rows))
        val session = history(press.name, WorkoutSet(100.0, 1))
        fun view(person: LifterProfile?) = strengthDashboard(session, source, "M", person)
        val peers = view(lifter)
        assertEquals("bodyweight", peers.primary.dimension)
        assertEquals("Elite", peers.primary.ratings.getValue(press.name).band)
        assertEquals("Novice", requireNotNull(peers.age).ratings.getValue(press.name).band)
        assertEquals("age", view(lifter.copy(weight = BigDecimal("340"))).primary.dimension)
        val weightOnly = view(lifter.copy(age = 97))
        assertNull(weightOnly.age)
        assertEquals("bodyweight", weightOnly.primary.dimension)
        for (fallback in listOf(view(null), view(lifter.copy(weight = BigDecimal("340"), age = 97)))) {
            assertNull(fallback.age)
            assertEquals("overall", fallback.primary.dimension)
            assertEquals("Intermediate", fallback.primary.ratings.getValue(press.name).band)
        }
    }

    @Test
    fun midpointChoosesLowerRegardlessOfRowOrderAndFractionalDifferencesCount() {
        for (rows in listOf(listOf(lower, upper), listOf(upper, lower))) {
            fun band(weight: String) =
                score(rows, lifter.copy(weight = BigDecimal(weight))).ratings.getValue(press.name).band
            assertEquals("Elite", band("160"))
            assertEquals("Elite", band("165.000"))
            assertEquals("Novice", band("165.001"))
            assertEquals("Novice", band("170"))
        }
    }

    @Test
    fun outOfTableValuesAndMissingRowsNeverBorrowFromOtherCohorts() {
        val others = listOf(overall, younger, older, lower.copy(sex = "F"), upper.copy(sex = "F"))
        val rows = others + listOf(lower, upper)
        assertTrue(score(others).ratings.isEmpty())
        for (weight in listOf("159.999", "170.001")) {
            assertTrue(score(rows, lifter.copy(weight = BigDecimal(weight))).ratings.isEmpty())
        }
        for (age in listOf(29, 36)) {
            assertTrue(score(rows, lifter.copy(age = age), "age").ratings.isEmpty())
        }
        val metric = lifter.copy(weight = BigDecimal("75"), weightUnit = "kg")
        assertTrue(score(rows, metric).ratings.isEmpty())
    }

    @Test
    fun ambiguousNearestRowsAreUnratedAndMalformedRowsCannotReplaceValidOnes() {
        val valid = listOf(lower, upper)
        val conflicting = upper.copy(axis = lower.axis)
        assertTrue(score(valid + conflicting).ratings.isEmpty())
        val malformed = lower.copy(levels = lower.levels.reversed())
        assertEquals("Elite", score(valid + malformed).ratings.getValue(press.name).band)
    }

    @Test
    fun metricBodyweightConvertsTheFullEstimateWhileAgeKeepsTheLoggedLoadUnit() {
        val metric = lifter.copy(weight = BigDecimal("80"), weightUnit = "kg")
        // A 100 lb set of six estimates 120 lb, exactly 54.4310844 kg.
        val kg = StandardRow("M", "kg", "bodyweight", 80.0, listOf(20.0, 40.0, 54.4310844, 54.432, 90.0))
        val rows = listOf(kg, lower, upper, younger, older, kg.copy(dimension = "age", axis = 33.0))
        fun best(weight: Double, dimension: String) =
            score(rows, metric, dimension, WorkoutSet(weight, 6)).ratings.getValue(press.name)
        val result = best(100.0, "bodyweight")
        assertEquals("Intermediate", result.band)
        assertEquals("Novice", best(Math.nextDown(100.0), "bodyweight").band)
        assertEquals("Novice", best(100.0, "age").band)
        assertEquals("lb", result.unit)
        assertEquals(100.0, result.weightLb, 0.0)
        assertEquals(0, BigDecimal("120").compareTo(result.value))
    }

    @Test
    fun repetitionTablesFollowTheBodyweightUnitAndSignedSinglesKeepTheirLoggedPounds() {
        val metric = lifter.copy(weight = BigDecimal("80"), weightUnit = "kg")
        val catalog = parseCatalog(
            sequenceOf("Pull Ups\t1\t\tBACK"),
            sequenceOf(
                "Pull Ups\tM\treps-kg\tbodyweight\t80\t<1\t2\t4\t8\t10",
                "Pull Ups\tM\treps\tbodyweight\t160\t1\t2\t3\t4\t5",
                "Pull Ups\tM\treps\tbodyweight\t170\t1\t2\t3\t4\t5",
                "Pull Ups\tM\tload-kg\tbodyweight\t80\t-5\t0\t5\t9.0718474\t10",
            ),
        )
        fun best(person: LifterProfile, vararg sets: WorkoutSet) =
            strengthProfile(history("Pull-up", *sets), catalog, person.sex, person, "bodyweight")
                .ratings.getValue("Pull Ups")
        val reps = WorkoutSet(0.0, 6)
        assertEquals("Elite", best(lifter, reps).band)
        assertEquals("Intermediate", best(metric, reps).band)
        val loaded = best(metric, reps, WorkoutSet(20.0, 1))
        assertEquals("Advanced", loaded.band)
        assertEquals("load-lb", loaded.unit)
        assertEquals(0, BigDecimal("20").compareTo(loaded.value))
        assertEquals("reps", best(metric, WorkoutSet(0.0, 8), WorkoutSet(20.0, 1)).unit)
    }

    @Test
    fun fullyBoundedAgeReferencesDoNotSilentlyBorrowOverallOrAdjacentAgeBands() {
        val catalog = parseCatalog(
            sequenceOf("Sample\t1\t\tCORE"),
            sequenceOf(
                "Sample\tM\treps\toverall\t\t1\t2\t3\t4\t5",
                "Sample\tM\treps\tage\t30\t1\t2\t3\t4\t5",
                "Sample\tM\treps\tage\t35\t<1\t<1\t<1\t<1\t<1",
                "Sample\tM\treps\tage\t40\t1\t2\t3\t4\t5",
            ),
        )
        val result = strengthProfile(history("Sample", WorkoutSet(0.0, 12)), catalog, "M", lifter, "age")
        assertTrue(result.ratings.isEmpty())
        assertTrue(result.byMuscle.isEmpty())
        assertTrue("Sample" in result.unrated)
    }
}
