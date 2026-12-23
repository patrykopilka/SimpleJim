package com.simplejim.tracker.strength

internal data class StrengthChartDot(
    val ordinal: Int,
    val kilograms: Double,
    val sourceSet: SavedStrengthSet,
)

internal data class StrengthChart(
    val ordinals: IntRange,
    val maximumKg: Double,
    val observed: List<StrengthChartDot>,
    val estimated: List<StrengthChartDot>,
)

private const val CHART_SIZE = 12

internal fun strengthChart(history: ExerciseStrengthHistory): StrengthChart =
    chartWindow(history.sessions, history.sessions.size)

/** Page zero is the most recent window. Adjacent pages share one session for continuity. */
internal class StrengthChartPages(history: ExerciseStrengthHistory) {
    private val sessions = history.sessions
    private val stride = CHART_SIZE - 1
    // Leave at least two sessions on the oldest page whenever the chart has multiple pages.
    val lastPage = (sessions.size - 2).coerceAtLeast(0) / stride
    private val maximumKg = sessions.chartMaximum()

    fun chart(page: Int): StrengthChart {
        require(page in 0..lastPage)
        return chartWindow(sessions, sessions.size - page * stride, maximumKg)
    }
}

private fun List<StrengthSessionPoint>.chartMaximum(): Double = maxOfOrNull {
    maxOf(it.heaviestActual.load.toKilograms(), it.bestEstimate?.kilograms ?: 0.0)
} ?: 0.0

// Session ordinals stay global and missing estimates keep their own slots.
private fun chartWindow(sessions: List<StrengthSessionPoint>, end: Int, maximumKg: Double? = null): StrengthChart {
    val start = (end - CHART_SIZE).coerceAtLeast(0)
    val visible = sessions.subList(start, end)
    val observed = visible.mapIndexed { index, point ->
        val source = point.heaviestActual
        StrengthChartDot(start + index + 1, source.load.toKilograms(), source)
    }
    val estimated = visible.mapIndexedNotNull { index, point ->
        point.bestEstimate?.let { StrengthChartDot(start + index + 1, it.kilograms, it.sourceSet) }
    }
    return StrengthChart(start + 1..end, maximumKg ?: visible.chartMaximum(), observed, estimated)
}

internal fun StrengthChart.xFraction(ordinal: Int): Float =
    if (ordinals.first == ordinals.last) .5f
    else (ordinal - ordinals.first).toFloat() / (ordinals.last - ordinals.first)

internal fun StrengthChart.yFraction(kilograms: Double): Float =
    if (maximumKg > 0.0) (1 - kilograms / maximumKg).toFloat() else 1f
