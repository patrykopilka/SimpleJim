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

internal fun isLegacyBenchName(name: String): Boolean = strengthExerciseKey(name) == "bench press"

/**
 * Match the logged name directly. The catalog groups loose rows together for Compare,
 * but neither Barbell Row nor Bent Over Row qualifies for strict-row scoring.
 * The paused-bench exception only applies to Bench Press in pre-rollout sessions.
 */
internal fun scoringMovement(name: String, standardMet: Boolean?, legacyBench: Boolean = false): Movement? {
    if (standardMet == false) return null
    return when (strengthExerciseKey(name.replace('-', ' '))) {
        "squat", "back squat", "barbell back squat" -> Lift.SQUAT
        "paused bench", "paused bench press", "paused barbell bench press" -> Lift.BENCH
        "bench press" -> Lift.BENCH.takeIf { legacyBench && isLegacyBenchName(name) }
        "bench", "barbell bench press" -> Lift.BENCH.takeIf { standardMet == true }
        "deadlift", "conventional deadlift", "sumo deadlift" -> Lift.DEADLIFT
        "shoulder press", "overhead press", "military press",
        "strict standing overhead press", "standing strict overhead press", "strict overhead press" ->
            Lift.OVERHEAD_PRESS
        "standing overhead press" -> Lift.OVERHEAD_PRESS.takeIf { standardMet == true }
        "pull up", "pull ups", "pullup", "pullups", "weighted pull up", "weighted pull ups",
        "overhand pull up", "weighted overhand pull up" -> Lift.PULL_UP
        "strict barbell row", "strict barbell row from floor", "pendlay row" -> Lift.ROW
        "strict curl", "strict barbell curl", "strict wall curl", "strict barbell wall curl" -> Lift.STRICT_CURL
        "close grip bench", "close grip bench press", "close grip barbell bench press" -> Lift.CLOSE_GRIP_BENCH
        "dumbbell bench", "dumbbell bench press", "flat dumbbell bench press" -> Variation.DUMBBELL_BENCH
        "hex bar deadlift (low handles)", "trap bar deadlift (low handles)",
        "low handle trap bar deadlift", "trap bar deadlift low handles" -> Variation.TRAP_BAR_LOW
        "hex bar deadlift (high handles)", "trap bar deadlift (high handles)",
        "high handle trap bar deadlift", "trap bar deadlift high handles" -> Variation.TRAP_BAR_HIGH
        "chin up", "chin ups", "chinup", "chinups", "weighted chin up", "weighted chin ups" -> Variation.CHIN_UP
        "incline bench", "incline bench press", "incline barbell bench press" -> Variation.INCLINE_BENCH
        "smith bench", "smith bench press", "smith machine bench press" -> Variation.SMITH_BENCH
        "dip", "dips", "weighted dip", "weighted dips" -> Variation.DIP
        "front squat", "barbell front squat" -> Variation.FRONT_SQUAT
        "dumbbell shoulder press", "standing dumbbell press",
        "standing dumbbell shoulder press", "standing dumbbell overhead press" -> Variation.STANDING_DUMBBELL_PRESS
        "seated dumbbell press", "seated dumbbell shoulder press", "seated dumbbell overhead press" ->
            Variation.SEATED_DUMBBELL_PRESS
        else -> null
    }
}

/** Keep the source labels, matched work and estimated total on the same input convention. */
internal enum class LoggedLoad { TOTAL, EACH, ADDED }

internal val Movement.loggedLoad: LoggedLoad get() = when (this) {
    Lift.PULL_UP, Variation.CHIN_UP, Variation.DIP -> LoggedLoad.ADDED
    Variation.DUMBBELL_BENCH, Variation.STANDING_DUMBBELL_PRESS, Variation.SEATED_DUMBBELL_PRESS ->
        LoggedLoad.EACH
    else -> LoggedLoad.TOTAL
}

internal fun Movement.totalLoadKg(enteredKg: Double, bodyweightKg: Double): Double? {
    if (enteredKg < 0 || !enteredKg.isFinite()) return null
    val total = when (loggedLoad) {
        LoggedLoad.ADDED -> bodyweightKg + enteredKg
        LoggedLoad.EACH -> 2 * enteredKg
        LoggedLoad.TOTAL -> enteredKg
    }
    return total.takeIf { it.isFinite() && it > 0 }
}
