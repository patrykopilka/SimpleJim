package com.simplejim.tracker.standards

import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.strength.epleyEstimate
import com.simplejim.tracker.strength.strengthExerciseKey
import java.math.BigDecimal

enum class Muscle(val label: String) {
    CHEST("Chest"), SHOULDERS("Shoulders"), TRICEPS("Triceps"), CORE("Core"), QUADS("Quads"),
    HAMSTRINGS("Hamstrings"), GLUTES("Glutes"), CALVES("Calves"), BACK("Back"), BICEPS("Biceps"),
    OTHER("Other lifts"),
}

internal val radarMuscles = Muscle.entries.filterNot { it == Muscle.OTHER }

data class LiftRating(
    val exercise: String,
    val sourceName: String,
    val performedAt: Long,
    val weightLb: Double,
    val reps: Int,
    val unit: String,
    val value: BigDecimal,
    // 0 is below Beginner. A missing result is distinct from 0.
    val level: Int,
    val referenceAxis: Double? = null,
) {
    val estimated: Boolean get() = unit == "lb" && reps > 1
    val band: String get() = strengthBands.getOrNull(level - 1) ?: "Below Beginner"
}

fun LiftRating.valueFor(target: String): BigDecimal? = when {
    unit == target -> value
    unit == "lb" && target == "ratio" -> value
    unit == "lb" && target == "kg" -> LifterProfile.convertWeight(value, "lb", "kg")
    unit == "load-lb" && target == "load-kg" -> LifterProfile.convertWeight(value, "lb", "kg")
    else -> null
}

data class StrengthProfile(
    val referenceSex: String,
    val ratings: Map<String, LiftRating>,
    val byMuscle: Map<Muscle, List<LiftRating>>,
    val unrated: Map<String, String>,
    val skippedSessions: Int,
    val lifter: LifterProfile? = null,
    val dimension: String = "overall",
)

/**
 * An app estimate on a 0–5 scale, not a published age-by-bodyweight standard.
 * Keep each contributing performance so the result can be explained even when
 * different sets (or different exercises) lead the two comparisons.
 */
data class MuscleEstimate(
    val weight: LiftRating?,
    val age: LiftRating?,
    val overall: LiftRating?,
) {
    init {
        require(if (overall == null) weight != null || age != null else weight == null && age == null)
    }

    val score: Double = listOfNotNull(weight, age, overall).map { it.level }.average()
    val band: String get() {
        val whole = score.toInt()
        if (whole == 0) return "Below Beginner"
        return strengthBands[whole - 1] + if (score > whole) "+" else ""
    }
}

data class StrengthDashboard(val primary: StrengthProfile, val age: StrengthProfile?) {
    // Both chart and group list read the same immutable snapshot. Absent data is
    // excluded from the denominator. A genuine below-Beginner rating counts as 0.
    val estimates: Map<Muscle, MuscleEstimate> = buildMap {
        for (muscle in radarMuscles) {
            val first = primary.byMuscle[muscle]?.firstOrNull()
            val second = age?.byMuscle?.get(muscle)?.firstOrNull()
            if (first == null && second == null) continue
            put(muscle, MuscleEstimate(
                weight = first.takeIf { primary.dimension == "bodyweight" },
                age = if (primary.dimension == "age") first else second,
                overall = first.takeIf { primary.dimension == "overall" },
            ))
        }
    }
}

/** With both tables available, keep both winners per exercise and per muscle independent. */
fun strengthDashboard(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile?,
): StrengthDashboard {
    val accumulator = DashboardAccumulator(catalog, referenceSex, lifter)
    history.forEach { accumulator.add(it) }
    return accumulator.snapshot()
}

internal class DashboardAccumulator(
    private val catalog: ExerciseCatalog,
    private val referenceSex: String,
    private val lifter: LifterProfile?,
) {
    private fun profile(dimension: String) =
        ProfileAccumulator(catalog, lifter?.sex ?: referenceSex, lifter, dimension)

    private val primary = profile(when {
        lifter?.weightInRange == true -> "bodyweight"
        lifter?.ageInRange == true -> "age"
        else -> "overall"
    })
    private val age = if (lifter?.weightInRange == true && lifter.ageInRange) profile("age") else null

    fun add(session: WorkoutSession, firstDay: (Muscle) -> Boolean = { false }) {
        primary.add(session, firstDay)
        age?.add(session, firstDay)
    }

    fun snapshot() = StrengthDashboard(primary.snapshot(), age?.snapshot())
    fun firstRatings() = StrengthDashboard(primary.firstRatings(), age?.firstRatings())
}

// Exact catalog names win. Only known spelling variants and the app's two older
// quick presets are translated. Saved names and History grouping stay untouched.
private val aliases = mapOf(
    "overhead press" to "shoulder press",
    "barbell row" to "bent over row",
    "barbell bench press" to "bench press",
    "back squat" to "squat",
    "barbell back squat" to "squat",
    "conventional deadlift" to "deadlift",
    "pull up" to "pull ups", "pullup" to "pull ups", "pullups" to "pull ups",
    "push up" to "push ups", "pushup" to "push ups", "pushups" to "push ups",
    "chin up" to "chin ups", "chinup" to "chin ups", "chinups" to "chin ups",
    "dip" to "dips",
)

fun catalogKey(name: String) = strengthExerciseKey(name.replace('-', ' '))

fun canonicalCatalogKey(name: String) = catalogKey(name).let { aliases[it] ?: it }

fun ExerciseCatalog.match(name: String): ExerciseTemplate? {
    val key = catalogKey(name)
    return byKey[key] ?: aliases[key]?.let(byKey::get)
}

private fun LiftRating.betterThan(old: LiftRating): Boolean = when {
    level != old.level -> level > old.level
    unit != old.unit -> unit == "reps"
    value.compareTo(old.value) != 0 -> value > old.value
    estimated != old.estimated -> !estimated
    performedAt != old.performedAt -> performedAt > old.performedAt
    weightLb != old.weightLb -> weightLb > old.weightLb
    else -> sourceName < old.sourceName
}

private fun rate(
    template: ExerciseTemplate,
    rows: Map<String, StandardRow>,
    name: String,
    date: Long,
    set: WorkoutSet,
): LiftRating? {
    val weight = set.weight
    if (set.reps < 1 || weight < 0 || !weight.isFinite()) return null
    val unit: String
    val value: BigDecimal
    when {
        template.load == LoadConvention.CARRY -> return null
        template.load != LoadConvention.NONE -> {
            if (weight <= 0) return null
            unit = "lb"
            value = if (set.reps == 1) BigDecimal.valueOf(weight) else epleyEstimate(weight, set.reps) ?: return null
        }
        weight == 0.0 -> {
            unit = "reps"
            value = set.reps.toBigDecimal()
        }
        // For a weighted pull-up or dip, estimating a multi-rep max from only
        // the added weight would ignore body mass. Use logged singles only.
        set.reps == 1 -> {
            unit = "load-lb"
            value = BigDecimal.valueOf(weight)
        }
        else -> return null
    }
    val row = rows[unit] ?: return null
    if (row.levels.last() == null) return null
    val comparison = if (row.unit == "kg" || row.unit == "load-kg") {
        LifterProfile.convertWeight(value, "lb", "kg")
    } else value
    val band = highestBand(comparison, row.levels, signedLoad = unit.isSignedLoad())
    val level = if (band == null) 0 else strengthBands.indexOf(band) + 1
    return LiftRating(template.name, name, date, weight, set.reps, unit, value, level, row.axis)
}

private fun List<StandardRow>.referenceRows(
    sex: String,
    lifter: LifterProfile?,
    dimension: String,
): Map<String, StandardRow> {
    val massUnit = if (dimension == "bodyweight") lifter?.weightUnit ?: return emptyMap() else "lb"
    return filter {
        it.sex == sex && it.dimension == dimension && it.bodyweightUnit == massUnit &&
            it.unit == comparisonUnit(it.unit, massUnit) && it.isUsable()
    }.groupBy { it.unit }.mapNotNull { (unit, options) ->
        // Workout logs stay in their original units, even when using a metric reference.
        options.profileRow(dimension, lifter)?.let { comparisonUnit(unit, "lb") to it }
    }.toMap()
}

/** One best performance per exercise. More sets and more sessions cannot inflate a score. */
fun strengthProfile(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile? = null,
    dimension: String = "overall",
): StrengthProfile {
    val accumulator = ProfileAccumulator(catalog, referenceSex, lifter, dimension)
    history.forEach { accumulator.add(it) }
    return accumulator.snapshot()
}

private class ProfileAccumulator(
    private val catalog: ExerciseCatalog,
    private val referenceSex: String,
    private val lifter: LifterProfile?,
    private val dimension: String,
) {
    init {
        require(referenceSex in sexes)
        require(dimension in dimensions)
        require(lifter == null || lifter.sex == referenceSex)
    }

    private val results = mutableMapOf<String, LiftRating>()
    private val first = mutableMapOf<String, LiftRating>()
    private val skipped = mutableMapOf<String, String>()
    private val references = mutableMapOf<String, Map<String, StandardRow>>()
    private var ignored = 0

    fun add(session: WorkoutSession, firstDay: (Muscle) -> Boolean = { false }) {
        if (session.hasUnreadableDetails || session.id <= 0 || session.performedAt <= 0) {
            ignored++
            return
        }
        for (exercise in session.exercises) {
            val name = exercise.name.trim()
            if (name.isEmpty()) continue
            val template = catalog.match(name)
            if (template == null || !template.hasStandards) {
                skipped[name] = "No matching exercise in the local catalog"
                continue
            }
            val key = template.name
            val rows = references.getOrPut(key) {
                catalog.standards[key].orEmpty().referenceRows(referenceSex, lifter, dimension)
            }
            for (set in exercise.sets) {
                val result = rate(template, rows, name, session.performedAt, set) ?: continue
                val old = results[key]
                if (old == null || result.betterThan(old)) {
                    results[key] = result
                    if (firstDay(template.muscle)) first[key] = result
                }
            }
            if (key !in results) {
                skipped[key] = when {
                    "sec" in rows -> "Use Compare for timed exercises. Sets only record weight and reps."
                    rows.values.none { it.unit in listOf("lb", "load-lb", "reps") && it.levels.last() != null } ||
                        template.load == LoadConvention.CARRY -> "No comparable standard"
                    template.load != LoadConvention.NONE -> "Needs a positive load for 1–10 reps"
                    "load-lb" in rows -> "Log 0 lb for bodyweight reps or added weight for a single"
                    else -> "Log 0 lb for bodyweight reps"
                }
            } else {
                skipped.remove(key)
            }
        }
    }

    // Later personal records must never change a snapshot we've already handed to the chart.
    fun snapshot() = profile(results.toMap(), skipped.toMap(), ignored)
    fun firstRatings() = profile(first.toMap(), emptyMap(), 0)

    private fun profile(
        ratings: Map<String, LiftRating>,
        unrated: Map<String, String>,
        skippedSessions: Int,
    ): StrengthProfile {
        val ranked = ratings.values.sortedWith(
            compareByDescending<LiftRating> { it.level }.thenByDescending { it.performedAt }.thenBy { it.exercise },
        )
        return StrengthProfile(
            referenceSex, ratings, ranked.groupBy { catalog.byKey.getValue(catalogKey(it.exercise)).muscle },
            unrated, skippedSessions, lifter, dimension,
        )
    }
}
