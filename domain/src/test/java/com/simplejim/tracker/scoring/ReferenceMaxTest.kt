package com.simplejim.tracker.scoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReferenceMaxTest {
    private fun kg(lift: Lift, athlete: Athlete) = requireNotNull(expectedMaxKg(lift, athlete))

    @Test
    fun singlesStayExactAndTwoThroughTenRepsAverageEpleyAndBrzycki() {
        assertEquals(123.456, requireNotNull(setMaxKg(123.456, 1)), 0.0)
        val expected = listOf(
            83.8095238095, 86.3529411765, 88.9696969697, 91.6666666667, 94.4516129032,
            97.3333333333, 100.3218390805, 103.4285714286, 106.6666666667,
        )
        expected.forEachIndexed { index, max ->
            assertEquals(max, requireNotNull(setMaxKg(80.0, index + 2)), 1e-9)
        }
    }

    @Test
    fun invalidInputsAndOverflowNeverProduceScores() {
        val athlete = Athlete(Sex.MALE, 25, 85.0)
        for (load in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertNull(setMaxKg(load, 1))
            assertNull(expectedMaxKg(Lift.SQUAT, athlete.copy(bodyweightKg = load)))
        }
        for (reps in listOf(-1, 0, 11, 37, Int.MAX_VALUE)) assertNull(setMaxKg(80.0, reps))
        assertNull(setMaxKg(Double.MAX_VALUE, 2))
        for (lift in Lift.entries) assertNull(expectedMaxKg(lift, athlete.copy(age = 17)))
    }

    @Test
    fun benchmarkAtReferenceMassIsFlatAcrossThePeakAndInterpolatesAfterIt() {
        val male = Athlete(Sex.MALE, 23, 85.0)
        val female = Athlete(Sex.FEMALE, 23, 65.0)
        for (age in 23..34) {
            assertEquals(198.4, kg(Lift.SQUAT, male.copy(age = age)), 1e-9)
            assertEquals(129.9, kg(Lift.BENCH, male.copy(age = age)), 1e-9)
            assertEquals(229.3, kg(Lift.DEADLIFT, male.copy(age = age)), 1e-9)
            assertEquals(115.1, kg(Lift.SQUAT, female.copy(age = age)), 1e-9)
            assertEquals(62.4, kg(Lift.BENCH, female.copy(age = age)), 1e-9)
            assertEquals(137.6, kg(Lift.DEADLIFT, female.copy(age = age)), 1e-9)
        }
        assertEquals(129.9 * 0.86, kg(Lift.BENCH, male.copy(age = 18)), 1e-9)
        assertEquals(137.6 * 0.99, kg(Lift.DEADLIFT, female.copy(age = 22)), 1e-9)
        assertEquals(229.3 * 0.99, kg(Lift.DEADLIFT, male.copy(age = 35)), 1e-9)
        assertEquals(115.1 * 0.96, kg(Lift.SQUAT, female.copy(age = 36)), 1e-9)
        assertEquals(129.9 * 0.61, kg(Lift.BENCH, male.copy(age = 77)), 1e-9)
        assertEquals(137.6 * 0.68, kg(Lift.DEADLIFT, female.copy(age = 90)), 1e-9)
    }

    @Test
    fun referenceMassClampsAtSexSpecificBounds() {
        fun checkBound(sex: Sex, boundary: Double, outside: Double) {
            val athlete = Athlete(sex, 33, boundary)
            for (lift in Lift.entries) {
                assertEquals(kg(lift, athlete), kg(lift, athlete.copy(bodyweightKg = outside)), 0.0)
            }
        }
        checkBound(Sex.MALE, 55.0, 40.0)
        checkBound(Sex.MALE, 160.0, 180.0)
        checkBound(Sex.FEMALE, 43.0, 40.0)
        checkBound(Sex.FEMALE, 135.0, 150.0)
    }

    @Test
    fun maleExampleIncludesTotalPullUpLoadAndBothArmsBenchmarks() {
        val kgPerLb = 0.45359237
        val male = Athlete(Sex.MALE, 58, 217.5 * kgPerLb)
        fun pounds(lift: Lift) = kg(lift, male) / kgPerLb
        assertEquals(386.02605246, pounds(Lift.SQUAT), 1e-7)
        assertEquals(265.21944219, pounds(Lift.BENCH), 1e-7)
        assertEquals(447.80772677, pounds(Lift.DEADLIFT), 1e-7)
        assertEquals(172.0, pounds(Lift.OVERHEAD_PRESS), 1.0)
        assertEquals(273.0, pounds(Lift.PULL_UP), 1.0)
        assertEquals(56.0, pounds(Lift.PULL_UP) - 217.5, 1.0)
        assertEquals(217.5, pounds(Lift.ROW), 1.0)
        assertEquals(249.0, pounds(Lift.CLOSE_GRIP_BENCH), 1.0)
        assertEquals(133.0, pounds(Lift.STRICT_CURL), 1.0)
    }

    @Test
    fun femaleCurvesAndRatiosApplyAgeAndWeightExactlyOnce() {
        val female = Athlete(Sex.FEMALE, 44, 74.0)
        assertEquals(110.0702906604, kg(Lift.SQUAT, female), 1e-9)
        assertEquals(134.9181469714, kg(Lift.DEADLIFT, female), 1e-9)
        val bench = 62.0979104160
        assertEquals(bench, kg(Lift.BENCH, female), 1e-9)
        val factors = mapOf(
            Lift.OVERHEAD_PRESS to 0.65, Lift.PULL_UP to 1.22, Lift.ROW to 0.90,
            Lift.CLOSE_GRIP_BENCH to 0.96, Lift.STRICT_CURL to 0.50,
        )
        assertEquals(factors.keys, Lift.entries.filter { it.hasEstimatedBenchmark }.toSet())
        for ((lift, factor) in factors) assertEquals(bench * factor, kg(lift, female), 1e-9)
    }
}
