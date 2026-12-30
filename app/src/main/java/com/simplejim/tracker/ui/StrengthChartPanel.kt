package com.simplejim.tracker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.strength.ExerciseStrengthHistory
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.strength.SavedStrengthSet
import com.simplejim.tracker.strength.StrengthSessionPoint
import com.simplejim.tracker.strength.dimensionLabel
import java.text.DecimalFormat
import java.text.NumberFormat

@Composable
internal fun StrengthChartBrowser(history: ExerciseStrengthHistory, onOpenWorkout: ((ChartWorkout) -> Unit)? = null) {
    ProgressChart(remember(history) { strengthMetrics(history) }, onOpenWorkout)
}

internal fun strengthMetrics(history: ExerciseStrengthHistory): List<ProgressMetric> = buildList {
    val sessions = history.sessions
    fun StrengthSessionPoint.workout() = ChartWorkout.Strength(sessionId, performedAt, heaviestActual.localDate)
    val number = NumberFormat.getNumberInstance()
    val estimate = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    val scientific = DecimalFormat("0.###E0")
    fun amount(value: Double, formatter: NumberFormat = number) =
        if (value > 0 && (value < .1 || value >= 1e7)) scientific.format(value) else formatter.format(value)
    fun SavedStrengthSet.setLabel() = "${amount(load.value)} ${load.unit.dimensionLabel} × $reps"
    // Use one axis unit. Even an estimate that overflows when converted to lb is finite in kg.
    val preferred = sessions.last().heaviestActual.load.unit
    val overflow = sessions.any {
        !preferred.fromKilograms(it.heaviestActual.load.toKilograms()).isFinite() ||
            !preferred.fromKilograms(it.bestEstimate?.kilograms ?: 0.0).isFinite()
    }
    val unit = if (overflow) LoadUnit.Kilograms else preferred

    if (history.heaviestActual.load.value > 0) {
        add(ProgressMetric(
            "Weight", unit.dimensionLabel,
            sessions.map {
                val set = it.heaviestActual
                val value = if (set.load.unit == unit) set.load.value else unit.fromKilograms(set.load.toKilograms())
                ProgressPoint(it.workout(), value, set.setLabel())
            },
            description = "Heaviest set per session",
        ) { amount(it) })
    }
    add(ProgressMetric(
        "Reps", "reps",
        sessions.map { ProgressPoint(it.workout(), it.mostReps.reps.toDouble(), it.mostReps.setLabel()) },
        description = "Most reps in one set at any weight", minimumStep = 1.0,
    ) { number.format(it) })
    if (sessions.any { it.bestEstimate != null }) {
        add(ProgressMetric(
            "Est. 1RM", unit.dimensionLabel,
            sessions.map {
                val best = it.bestEstimate
                ProgressPoint(
                    it.workout(), best?.kilograms?.let(unit::fromKilograms),
                    best?.let { value -> "From ${value.sourceSet.setLabel()}" } ?: "No qualifying set",
                )
            },
            description = "Epley estimate from weighted sets of 2–10 reps. Gaps mark sessions without a qualifying set.",
        ) { amount(it, estimate) })
    }
}
