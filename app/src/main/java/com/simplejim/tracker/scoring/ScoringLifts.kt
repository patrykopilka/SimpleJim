package com.simplejim.tracker.scoring

import com.simplejim.tracker.strength.strengthExerciseKey

internal enum class Sex { MALE, FEMALE }

internal data class Athlete(val sex: Sex, val age: Int, val bodyweightKg: Double)

// Deliberately separate from the private catalog's Muscle names and table aliases.
internal sealed interface Movement

internal enum class Lift : Movement {
    SQUAT, BENCH, DEADLIFT, OVERHEAD_PRESS, PULL_UP, ROW, STRICT_CURL, CLOSE_GRIP_BENCH,
}

/** Ratios are variation max / direct max. Targets are always direct lifts. */
internal enum class Variation(
    val target: Lift,
    private val maleRatio: Double,
    private val femaleRatio: Double = maleRatio,
    val requiresCalibration: Boolean = false,
) : Movement {
    DUMBBELL_BENCH(Lift.BENCH, 0.84),
    TRAP_BAR_LOW(Lift.DEADLIFT, 1.08),
    TRAP_BAR_HIGH(Lift.DEADLIFT, 1.15),
    CHIN_UP(Lift.PULL_UP, 1.03),
    INCLINE_BENCH(Lift.BENCH, 0.81, requiresCalibration = true),
    SMITH_BENCH(Lift.BENCH, 0.97, requiresCalibration = true),
    DIP(Lift.BENCH, 1.18, 1.25, requiresCalibration = true),
    FRONT_SQUAT(Lift.SQUAT, 0.80, requiresCalibration = true),
    STANDING_DUMBBELL_PRESS(Lift.OVERHEAD_PRESS, 0.93, requiresCalibration = true),
    SEATED_DUMBBELL_PRESS(Lift.OVERHEAD_PRESS, 1.03, requiresCalibration = true);

    fun listedRatio(sex: Sex) = if (sex == Sex.MALE) maleRatio else femaleRatio
}

// These are per-set inputs to the calculation, never inferred from notes or persisted by it.
internal data class SetKey(val sessionId: Long, val exerciseIndex: Int, val setIndex: Int)

internal data class Confirmation(val standardMet: Boolean? = null, val testedToFailure: Boolean = false)

/**
 * Match whole names only. Explicit names identify the intended scoring standard.
 * A generic bench name says nothing about a pause, and the old "barbell row"
 * catalog alias includes non-strict rows. Both require positive confirmation.
 */
internal fun scoringMovement(name: String, standardMet: Boolean?): Movement? {
    if (standardMet == false) return null
    return when (strengthExerciseKey(name.replace('-', ' '))) {
        "back squat", "barbell back squat" -> Lift.SQUAT
        "squat" -> Lift.SQUAT.takeIf { standardMet == true }
        "paused bench", "paused bench press", "paused barbell bench press" -> Lift.BENCH
        "bench", "bench press", "barbell bench press" -> Lift.BENCH.takeIf { standardMet == true }
        "deadlift", "conventional deadlift", "sumo deadlift" -> Lift.DEADLIFT
        "strict standing overhead press", "standing strict overhead press", "strict overhead press" ->
            Lift.OVERHEAD_PRESS
        "overhead press", "standing overhead press" -> Lift.OVERHEAD_PRESS.takeIf { standardMet == true }
        "pull up", "pull ups", "pullup", "pullups", "weighted pull up", "weighted pull ups",
        "overhand pull up", "weighted overhand pull up" -> Lift.PULL_UP
        "strict barbell row", "strict barbell row from floor", "pendlay row" -> Lift.ROW
        "barbell row" -> Lift.ROW.takeIf { standardMet == true }
        "strict curl", "strict barbell curl", "strict wall curl", "strict barbell wall curl" -> Lift.STRICT_CURL
        "close grip bench", "close grip bench press", "close grip barbell bench press" -> Lift.CLOSE_GRIP_BENCH
        "dumbbell bench", "dumbbell bench press", "flat dumbbell bench press" -> Variation.DUMBBELL_BENCH
        "low handle trap bar deadlift", "trap bar deadlift (low handles)", "trap bar deadlift low handles" ->
            Variation.TRAP_BAR_LOW
        "high handle trap bar deadlift", "trap bar deadlift (high handles)", "trap bar deadlift high handles" ->
            Variation.TRAP_BAR_HIGH
        "chin up", "chin ups", "chinup", "chinups", "weighted chin up", "weighted chin ups" -> Variation.CHIN_UP
        "incline bench", "incline bench press", "incline barbell bench press" -> Variation.INCLINE_BENCH
        "smith bench", "smith bench press", "smith machine bench press" -> Variation.SMITH_BENCH
        "dip", "dips", "weighted dip", "weighted dips" -> Variation.DIP
        "front squat", "barbell front squat" -> Variation.FRONT_SQUAT
        "standing dumbbell press", "standing dumbbell shoulder press", "standing dumbbell overhead press" ->
            Variation.STANDING_DUMBBELL_PRESS
        "seated dumbbell press", "seated dumbbell shoulder press", "seated dumbbell overhead press" ->
            Variation.SEATED_DUMBBELL_PRESS
        else -> null
    }
}

internal fun Movement.totalLoadKg(enteredKg: Double, bodyweightKg: Double): Double? {
    if (enteredKg < 0 || !enteredKg.isFinite()) return null
    val total = when (this) {
        Lift.PULL_UP, Variation.CHIN_UP, Variation.DIP -> bodyweightKg + enteredKg
        Variation.DUMBBELL_BENCH, Variation.STANDING_DUMBBELL_PRESS, Variation.SEATED_DUMBBELL_PRESS ->
            2 * enteredKg
        else -> enteredKg
    }
    return total.takeIf { it.isFinite() && it > 0 }
}
