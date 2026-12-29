package com.simplejim.tracker.scoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoringLiftsTest {
    @Test
    fun namesRequireExactStandardsAndTheLegacyCatalogAliasesNeverDecideTechnique() {
        val explicit = mapOf(
            "Back squat" to Lift.SQUAT, "PAUSED   BENCH press" to Lift.BENCH,
            "Conventional deadlift" to Lift.DEADLIFT, "Sumo deadlift" to Lift.DEADLIFT,
            "Squat" to Lift.SQUAT, "Deadlift" to Lift.DEADLIFT,
            "Shoulder Press" to Lift.OVERHEAD_PRESS, "Overhead Press" to Lift.OVERHEAD_PRESS,
            "Military Press" to Lift.OVERHEAD_PRESS, "Pendlay Row" to Lift.ROW,
            "Pull Ups" to Lift.PULL_UP, "Strict Curl" to Lift.STRICT_CURL,
            "Strict standing overhead press" to Lift.OVERHEAD_PRESS,
            "Weighted pull-up" to Lift.PULL_UP, "Strict barbell row" to Lift.ROW,
            "Strict barbell curl" to Lift.STRICT_CURL, "Close-grip bench press" to Lift.CLOSE_GRIP_BENCH,
        )
        for ((name, lift) in explicit) {
            assertEquals(lift, scoringMovement(name, null))
            assertNull(scoringMovement(name, false))
        }
        val ambiguous = mapOf(
            "Bench" to Lift.BENCH, "Barbell bench press" to Lift.BENCH,
            "Standing Overhead Press" to Lift.OVERHEAD_PRESS,
        )
        for ((name, lift) in ambiguous) {
            assertNull(scoringMovement(name, null))
            assertEquals(lift, scoringMovement(name, true))
            assertNull(scoringMovement(name, false))
        }
        for (name in listOf(
            "Leg Press", "Hack Squat", "Smith Squat", "Romanian Deadlift", "Push Press",
            "Lat Pulldown", "Chest Press Machine", "Bent Over Row", "Dumbbell Row",
            "Barbell Curl", "Zottman Curl", "Triceps Extension", "Cable Pushdown",
            "Bench Press Machine", "Dumbbell Incline Bench Press", "Assisted Pull-up",
            "Trap Bar Deadlift", "Hex Bar Deadlift", "Barbell Row", "Calf Raise", "Plank", "",
        )) {
            assertNull(name, scoringMovement(name, null))
            assertNull(name, scoringMovement(name, true))
        }
    }

    @Test
    fun onlyTheOriginalBenchPressNameHasTheLegacyException() {
        for (name in listOf("Bench Press", "  BENCH   press  ")) {
            assertNull(scoringMovement(name, null))
            assertNull(scoringMovement(name, true))
            assertEquals(Lift.BENCH, scoringMovement(name, null, legacyBench = true))
            assertNull(scoringMovement(name, false, legacyBench = true))
        }
        for (name in listOf("Bench", "Bench-Press", "Barbell Bench Press", "Bench Press Machine")) {
            assertNull(name, scoringMovement(name, null, legacyBench = true))
        }
    }

    @Test
    fun allVariationMappingsKeepTheirTargetAndCalibrationRule() {
        fun check(name: String, target: Lift, ratio: Double, required: Boolean, female: Double = ratio): Variation {
            val variation = scoringMovement(name, null) as Variation
            assertEquals(target, variation.target)
            assertEquals(ratio, variation.listedRatio(Sex.MALE), 0.0)
            assertEquals(female, variation.listedRatio(Sex.FEMALE), 0.0)
            assertEquals(required, variation.requiresCalibration)
            return variation
        }
        val checked = setOf(
            check("Dumbbell Bench Press", Lift.BENCH, 0.84, false),
            check("Trap Bar Deadlift (low handles)", Lift.DEADLIFT, 1.08, false),
            check("Trap Bar Deadlift (high handles)", Lift.DEADLIFT, 1.15, false),
            check("Hex Bar Deadlift (Low Handles)", Lift.DEADLIFT, 1.08, false),
            check("Hex Bar Deadlift (High Handles)", Lift.DEADLIFT, 1.15, false),
            check("Chin-up", Lift.PULL_UP, 1.03, false),
            check("Incline bench", Lift.BENCH, 0.81, true),
            check("Smith machine bench press", Lift.BENCH, 0.97, true),
            check("Dips", Lift.BENCH, 1.18, true, 1.25),
            check("Front squat", Lift.SQUAT, 0.80, true),
            check("Standing dumbbell press", Lift.OVERHEAD_PRESS, 0.93, true),
            check("Seated dumbbell press", Lift.OVERHEAD_PRESS, 1.03, true),
        )
        assertEquals(Variation.entries.toSet(), checked)
        assertEquals(Variation.STANDING_DUMBBELL_PRESS, check("Dumbbell Shoulder Press", Lift.OVERHEAD_PRESS, 0.93, true))
    }

    @Test
    fun twoDumbbellsAndUnclampedBodyweightAreCountedExactlyOnce() {
        for (movement in listOf(Variation.DUMBBELL_BENCH, Variation.STANDING_DUMBBELL_PRESS, Variation.SEATED_DUMBBELL_PRESS)) {
            assertEquals(70.0, requireNotNull(movement.totalLoadKg(35.0, 90.0)), 0.0)
            assertNull(movement.totalLoadKg(Double.MAX_VALUE, 90.0))
        }
        for (movement in listOf(Lift.PULL_UP, Variation.CHIN_UP, Variation.DIP)) {
            assertEquals(175.0, requireNotNull(movement.totalLoadKg(0.0, 175.0)), 0.0)
            assertEquals(200.0, requireNotNull(movement.totalLoadKg(25.0, 175.0)), 0.0)
            assertNull(movement.totalLoadKg(-1.0, 175.0))
        }
        assertEquals(60.0, requireNotNull(Lift.BENCH.totalLoadKg(60.0, 77.0)), 0.0)
        assertNull(Lift.ROW.totalLoadKg(0.0, 80.0))
    }
}
