package com.simplejim.tracker.standards

import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.data.WorkoutSet
import com.simplejim.tracker.strength.epleyEstimate
import com.simplejim.tracker.strength.strengthExerciseKey
import java.math.BigDecimal

internal enum class Muscle(val label: String) {
    CHEST("Chest"), SHOULDERS("Shoulders"), TRICEPS("Triceps"), CORE("Core"), QUADS("Quads"),
    HAMSTRINGS("Hamstrings"), GLUTES("Glutes"), CALVES("Calves"), BACK("Back"), BICEPS("Biceps"),
    OTHER("Other lifts"),
}

internal val radarMuscles = Muscle.entries.filterNot { it == Muscle.OTHER }

internal data class LiftRating(
    val exercise: String,
    val sourceName: String,
    val performedAt: Long,
    val weightLb: Double,
    val reps: Int,
    val unit: String,
    val value: BigDecimal,
    // 0 is below Beginner. A missing result is distinct from 0.
    val level: Int,
) {
    val estimated: Boolean get() = unit == "lb" && reps > 1
    val band: String get() = strengthBands.getOrNull(level - 1) ?: "Below Beginner"
}

internal data class StrengthProfile(
    val referenceSex: String,
    val ratings: Map<String, LiftRating>,
    val byMuscle: Map<Muscle, List<LiftRating>>,
    val unrated: Map<String, String>,
    val skippedSessions: Int,
)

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

internal fun catalogKey(name: String) = strengthExerciseKey(name.replace('-', ' '))

internal fun ExerciseCatalog.match(name: String): ExerciseTemplate? {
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
    val band = highestBand(value, row.levels, signedLoad = unit.isSignedLoad())
    val level = if (band == null) 0 else strengthBands.indexOf(band) + 1
    return LiftRating(template.name, name, date, weight, set.reps, unit, value, level)
}

/** One best performance per exercise. More sets and more sessions cannot inflate a score. */
internal fun strengthProfile(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
): StrengthProfile {
    require(referenceSex in sexes)
    val results = mutableMapOf<String, LiftRating>()
    val skipped = mutableMapOf<String, String>()
    val references = mutableMapOf<String, Map<String, StandardRow>>()
    var ignored = 0
    for (session in history) {
        if (session.hasUnreadableDetails || session.id <= 0 || session.performedAt <= 0) {
            ignored++
            continue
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
                catalog.standards[key].orEmpty()
                    .filter { it.sex == referenceSex && it.dimension == "overall" && it.isUsable() }
                    .groupBy { it.unit }
                    .mapNotNull { (unit, options) -> options.singleOrNull()?.let { unit to it } }
                    .toMap()
            }
            for (set in exercise.sets) {
                val result = rate(template, rows, name, session.performedAt, set) ?: continue
                val old = results[key]
                if (old == null || result.betterThan(old)) results[key] = result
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
    val ranked = results.values.sortedWith(
        compareByDescending<LiftRating> { it.level }.thenByDescending { it.performedAt }.thenBy { it.exercise },
    )
    return StrengthProfile(
        referenceSex, results, ranked.groupBy { catalog.byKey.getValue(catalogKey(it.exercise)).muscle },
        skipped, ignored,
    )
}
