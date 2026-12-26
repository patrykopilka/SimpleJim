package com.simplejim.tracker.ui

import com.simplejim.tracker.ChartWorkout
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** One slot per completed session, oldest first. A missing measurement breaks the line. */
internal data class ProgressPoint(val workout: ChartWorkout, val value: Double?, val detail: String) {
    val timestamp get() = workout.timestamp
}

internal class ProgressMetric(
    val label: String,
    val unit: String,
    val points: List<ProgressPoint>,
    val lowerIsBetter: Boolean = false,
    val description: String = "",
    minimumStep: Double = 0.0,
    val format: (Double) -> String,
) {
    val firstIndex = points.indexOfFirst { it.value != null }
    val latestIndex = points.indexOfLast { it.value != null }
    val recordIndex = points.indices.maxBy { index ->
        val value = points[index].value ?: return@maxBy Double.NEGATIVE_INFINITY
        if (lowerIsBetter) -value else value
    }
    val scale = ProgressScale(points.mapNotNull { it.value }, minimumStep)

    fun display(value: Double): String = when {
        unit.isEmpty() || unit.startsWith('/') -> format(value) + unit
        unit == "reps" && value == 1.0 -> "1 rep"
        else -> "${format(value)} $unit"
    }

    fun segments(indices: IntRange): List<IntRange> = buildList {
        var start = indices.first
        for (index in indices) {
            if (points[index].value == null) {
                if (start < index) add(start until index)
                start = index + 1
            }
        }
        if (start <= indices.last) add(start..indices.last)
    }
}

/** One scale for the whole metric so moving through pages doesn't change the apparent trend. */
internal class ProgressScale(values: List<Double>, minimumStep: Double) {
    private val low = values.min()
    private val high = values.max()
    private val step = run {
        // Leave space around small changes and constant series, even for a single workout.
        val target = maxOf((high - low) / 4, high / 40, minimumStep).takeIf { it > 0 } ?: 1.0
        val power = 10.0.pow(floor(log10(target))).coerceAtLeast(Double.MIN_VALUE)
        // Subnormal inputs can round even 10 × power below the target.
        listOf(power, 2 * power, 5 * power, 10 * power).firstOrNull { it >= target } ?: target
    }
    private val padding = if (low == high) 1 else 0
    private val bottom = (floor(low / step).toInt() - padding).coerceAtLeast(0)
    private val top = (ceil(high / step).toInt() + padding).coerceAtLeast(bottom + 1)
    val ticks = (bottom..top).map { (it * step).coerceAtMost(Double.MAX_VALUE) }.distinct()

    fun yFraction(value: Double): Float =
        (1 - (value - ticks.first()) / (ticks.last() - ticks.first())).toFloat().coerceIn(0f, 1f)
}

// Page zero is the latest 12. Adjacent windows overlap by one point for continuity.
private const val PAGE_STRIDE = 11
internal fun lastProgressPage(size: Int) = (size - 2).coerceAtLeast(0) / PAGE_STRIDE

internal class ProgressWindow(size: Int, page: Int?) {
    val indices = if (page == null) 0 until size else {
        val end = size - PAGE_STRIDE * page
        (end - PAGE_STRIDE - 1).coerceAtLeast(0) until end
    }
    private val span = indices.last - indices.first
    fun xFraction(index: Int) = if (span == 0) .5f else (index - indices.first).toFloat() / span
    fun indexAt(fraction: Float) = indices.first + (fraction.coerceIn(0f, 1f) * span).roundToInt()
}
