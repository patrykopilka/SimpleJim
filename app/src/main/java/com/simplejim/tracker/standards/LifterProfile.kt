package com.simplejim.tracker.standards

import java.math.BigDecimal
import java.math.MathContext

/** Current comparison settings. A saved workout has its own date, but no historical body mass. */
internal data class LifterProfile(
    val sex: String,
    val age: Int,
    val weight: BigDecimal,
    val weightUnit: String,
) {
    // All active exercises share these published grids. Each actual lookup also checks
    // its own rows to avoid extrapolation if a future exercise has narrower coverage.
    val ageInRange get() = age in 15..90
    val weightInRange: Boolean get() {
        val range = when {
            weightUnit == "kg" && sex == "M" -> 50..140
            weightUnit == "kg" -> 40..120
            sex == "M" -> 110..310
            else -> 90..260
        }
        return weight >= range.first.toBigDecimal() && weight <= range.last.toBigDecimal()
    }

    fun weightIn(unit: String) = convertWeight(weight, weightUnit, unit)

    companion object {
        private val years = Regex("[0-9]{1,3}")
        private val mass = Regex("(?:[0-9]{1,4}(?:[.,][0-9]{1,3})?|[.,][0-9]{1,3})")
        private val kilogramsPerPound = BigDecimal("0.45359237")

        fun parseAge(text: String) = text.trim().takeIf(years::matches)?.toIntOrNull()?.takeIf { it in 1..120 }

        fun parseWeight(text: String) = text.trim().takeIf(mass::matches)
            ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

        fun parse(sex: String, age: String, weight: String, weightUnit: String): LifterProfile? {
            if (sex !in sexes || (weightUnit != "lb" && weightUnit != "kg")) return null
            return LifterProfile(sex, parseAge(age) ?: return null, parseWeight(weight) ?: return null, weightUnit)
        }

        fun convertWeight(weight: BigDecimal, from: String, to: String): BigDecimal {
            require((from == "kg" || from == "lb") && (to == "kg" || to == "lb"))
            return when {
                from == to -> weight
                from == "lb" -> weight * kilogramsPerPound
                else -> weight.divide(kilogramsPerPound, MathContext.DECIMAL128)
            }
        }
    }
}

internal fun comparisonUnit(unit: String, massUnit: String) = when (unit) {
    "lb", "kg" -> massUnit
    "load-lb", "load-kg" -> "load-$massUnit"
    else -> unit
}

/** Call with a single sex, measurement, dimension and axis unit. Never blend independent tables. */
internal fun List<StandardRow>.nearestRow(target: BigDecimal): StandardRow? {
    val axes = mapNotNull { it.axis }.distinct().sorted()
    if (axes.isEmpty() || target < BigDecimal.valueOf(axes.first()) || target > BigDecimal.valueOf(axes.last())) {
        return null
    }
    // Ascending order makes an exact midpoint choose the lower row.
    val nearest = axes.minByOrNull { (target - BigDecimal.valueOf(it)).abs() }
    return singleOrNull { it.axis == nearest }
}

internal fun List<StandardRow>.profileRow(dimension: String, lifter: LifterProfile?): StandardRow? = when {
    dimension == "overall" -> singleOrNull()
    lifter == null || isEmpty() -> null
    dimension == "age" -> nearestRow(lifter.age.toBigDecimal())
    dimension == "bodyweight" -> nearestRow(lifter.weightIn(first().bodyweightUnit))
    else -> null
}
