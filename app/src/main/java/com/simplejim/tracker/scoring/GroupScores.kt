package com.simplejim.tracker.scoring

import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Separate from the Muscle names stored in the exercise catalog. */
internal enum class StrengthGroup(vararg members: Lift) {
    CHEST(Lift.BENCH),
    BACK(Lift.PULL_UP, Lift.ROW),
    SHOULDERS(Lift.OVERHEAD_PRESS),
    ARMS(Lift.STRICT_CURL, Lift.CLOSE_GRIP_BENCH),
    QUADS(Lift.SQUAT),
    GLUTES_HAMSTRINGS(Lift.DEADLIFT);

    val lifts: List<Lift> = members.toList()
}

// Product thresholds on the competitor index. These are independent of the comparison dialog's bands.
internal enum class StrengthLevel(val minimum: Double) {
    BEGINNER(0.0), NOVICE(50.0), INTERMEDIATE(70.0), ADVANCED(85.0), COMPETITOR(100.0), ELITE(120.0),
}

internal fun strengthLevel(score: Double): StrengthLevel {
    require(score.isFinite() && score >= 0.0)
    return StrengthLevel.entries.last { score >= it.minimum }
}

internal data class GroupScore(val score: Double, val provisional: Boolean, val estimated: Boolean) {
    val level: StrengthLevel get() = strengthLevel(score)
}

internal data class GroupScores(val groups: Map<StrengthGroup, GroupScore?>, val overall: GroupScore?)

// Each region carries one third even when it has only one result. Arms never contributes here.
private val overallRegions = listOf(
    listOf(Lift.SQUAT, Lift.DEADLIFT),
    listOf(Lift.BENCH, Lift.OVERHEAD_PRESS),
    StrengthGroup.BACK.lifts,
)

private const val MAX_SUBSTITUTIONS = 2

/** Only variation-derived performances count as substitutions. Ratio-based benchmarks are estimates too. */
internal fun groupScores(scores: Map<Lift, Double>, substitutions: Set<Lift> = emptySet()): GroupScores {
    val valid = scores.filterValues { it.isFinite() && it > 0.0 }

    fun aggregate(lifts: List<Lift>): GroupScore? {
        val present = lifts.filter { it in valid }
        if (present.isEmpty()) return null
        val substituted = present.any { it in substitutions }
        return GroupScore(
            score = geometricMean(present.map { valid.getValue(it) }),
            provisional = substituted || present.size < lifts.size,
            estimated = substituted || present.any { it.hasEstimatedBenchmark },
        )
    }

    val groups = StrengthGroup.entries.associateWith { aggregate(it.lifts) }
    val regions = overallRegions.mapNotNull(::aggregate)
    val substitutionsUsed = overallRegions.sumOf { lifts -> lifts.count { it in valid && it in substitutions } }
    val overall = if (regions.size == overallRegions.size && substitutionsUsed <= MAX_SUBSTITUTIONS) {
        GroupScore(
            score = geometricMean(regions.map { it.score }),
            provisional = regions.any { it.provisional },
            estimated = regions.any { it.estimated },
        )
    } else null
    return GroupScores(groups, overall)
}

internal fun geometricMean(values: List<Double>): Double {
    // Preserve exact single scores and avoid log/exp drift at level boundaries.
    if (values.all { it == values.first() }) return values.first()
    val product = values.reduce(Double::times)
    if (product.isFinite() && product >= java.lang.Double.MIN_NORMAL) {
        return if (values.size == 2) sqrt(product) else cbrt(product)
    }
    return exp(values.map { ln(it) }.average())
}
