package com.simplejim.tracker.scoring

import com.simplejim.tracker.standards.LifterProfile
import kotlin.math.exp
import kotlin.math.ln

/** Scoring uses the total load in kg. Strength History keeps its own Epley-only calculation. */
internal fun setMaxKg(loadKg: Double, reps: Int): Double? {
    if (!loadKg.isFinite() || loadKg <= 0.0 || reps !in 1..10) return null
    if (reps == 1) return loadKg
    val epley = 1.0 + reps / 30.0
    val brzycki = 36.0 / (37 - reps)
    return (loadKg * ((epley + brzycki) / 2)).takeIf { it.isFinite() }
}

private class AgeRow(
    val age: Int,
    val maleSquat: Double,
    val maleBench: Double,
    val maleDeadlift: Double,
    val femaleSquat: Double,
    val femaleBench: Double,
    val femaleDeadlift: Double,
)

// The two 1.00 anchors give a flat peak from age 23 through 34.
private val ageRows = listOf(
    //         Squat Bench Dead  Squat Bench Dead
    //              Men                Women
    AgeRow(18, 0.91, 0.86, 0.90, 0.89, 0.88, 0.89),
    AgeRow(19, 0.94, 0.90, 0.93, 0.93, 0.92, 0.92),
    AgeRow(20, 0.97, 0.93, 0.96, 0.96, 0.95, 0.95),
    AgeRow(21, 0.98, 0.96, 0.98, 0.98, 0.98, 0.97),
    AgeRow(22, 1.00, 0.97, 0.99, 1.00, 1.00, 0.99),
    AgeRow(23, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00),
    AgeRow(34, 1.00, 1.00, 1.00, 1.00, 1.00, 1.00),
    AgeRow(37, 0.95, 0.98, 0.97, 0.94, 0.97, 0.96),
    AgeRow(42, 0.93, 0.97, 0.94, 0.91, 0.95, 0.94),
    AgeRow(47, 0.90, 0.94, 0.91, 0.87, 0.92, 0.92),
    AgeRow(52, 0.86, 0.91, 0.87, 0.83, 0.89, 0.89),
    AgeRow(57, 0.82, 0.86, 0.84, 0.78, 0.84, 0.85),
    AgeRow(62, 0.76, 0.80, 0.80, 0.72, 0.79, 0.82),
    AgeRow(67, 0.70, 0.73, 0.76, 0.67, 0.74, 0.79),
    AgeRow(72, 0.63, 0.68, 0.70, 0.60, 0.69, 0.75),
    AgeRow(77, 0.55, 0.61, 0.65, 0.53, 0.65, 0.68),
)

private class Curve(
    val baseKg: Double,
    val b: Double,
    val c: Double,
    val factor: (AgeRow) -> Double,
) {
    fun ageFactor(age: Int): Double {
        val upperIndex = ageRows.indexOfFirst { it.age >= age }
        if (upperIndex < 0) return factor(ageRows.last())
        val upper = ageRows[upperIndex]
        if (upper.age == age) return factor(upper)
        val lower = ageRows[upperIndex - 1]
        val fraction = (age - lower.age).toDouble() / (upper.age - lower.age)
        return factor(lower) + fraction * (factor(upper) - factor(lower))
    }
}

private class Reference(
    val referenceKg: Double,
    val weightRangeKg: ClosedFloatingPointRange<Double>,
    val squat: Curve,
    val bench: Curve,
    val deadlift: Curve,
)

private val male = Reference(
    85.0, 55.0..160.0,
    squat = Curve(198.4, 0.653, -0.407, AgeRow::maleSquat),
    bench = Curve(129.9, 0.648, -0.380, AgeRow::maleBench),
    deadlift = Curve(229.3, 0.491, -0.471, AgeRow::maleDeadlift),
)
private val female = Reference(
    65.0, 43.0..135.0,
    squat = Curve(115.1, 0.575, -0.428, AgeRow::femaleSquat),
    bench = Curve(62.4, 0.504, -0.369, AgeRow::femaleBench),
    deadlift = Curve(137.6, 0.446, -0.422, AgeRow::femaleDeadlift),
)

// Ratios estimate the benchmark even when the athlete performed the lift directly.
private class BenchRatio(val male: Double, val female: Double)

private val benchRatios = mapOf(
    Lift.OVERHEAD_PRESS to BenchRatio(0.65, 0.65),
    Lift.PULL_UP to BenchRatio(1.03, 1.22),
    Lift.ROW to BenchRatio(0.82, 0.90),
    Lift.STRICT_CURL to BenchRatio(0.50, 0.50),
    Lift.CLOSE_GRIP_BENCH to BenchRatio(0.94, 0.96),
)

internal val Lift.hasEstimatedBenchmark: Boolean get() = this in benchRatios

/** Only the reference curve uses clamped mass. A pull-up benchmark is total load. */
internal fun expectedMaxKg(lift: Lift, athlete: Athlete): Double? {
    val mass = athlete.bodyweightKg
    if (athlete.age < 18 || !mass.isFinite() || mass <= 0.0) return null
    val reference = if (athlete.sex == Sex.MALE) male else female
    val curve = when (lift) {
        Lift.SQUAT -> reference.squat
        Lift.DEADLIFT -> reference.deadlift
        Lift.BENCH, Lift.OVERHEAD_PRESS, Lift.PULL_UP, Lift.ROW, Lift.STRICT_CURL,
        Lift.CLOSE_GRIP_BENCH -> reference.bench
    }
    val u = ln(mass.coerceIn(reference.weightRangeKg) / reference.referenceKg)
    val expected = curve.baseKg * exp(curve.b * u + curve.c * u * u) * curve.ageFactor(athlete.age)
    val ratio = benchRatios[lift] ?: return expected
    return expected * if (athlete.sex == Sex.MALE) ratio.male else ratio.female
}

fun LifterProfile.scoringNote(): String? {
    if (age < 18) return "Under 18, only personal progress is available."
    val limits = if (sex == "M") male.weightRangeKg else female.weightRangeKg
    val kg = weightIn("kg").toDouble()
    return listOfNotNull(
        if (age > ageRows.last().age) "Strength benchmarks use the age 77 factor." else null,
        if (kg !in limits) "Strength benchmarks use ${kg.coerceIn(limits).toInt()} kg. Total loads still use your entered weight." else null,
    ).joinToString(" ").ifEmpty { null }
}
