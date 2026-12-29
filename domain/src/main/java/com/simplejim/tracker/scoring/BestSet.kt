package com.simplejim.tracker.scoring

private const val SHORT_SET_MAX_REPS = 5
private const val SHORT_SET_TOLERANCE = 0.05

/** Apply the same 95% cutoff within one workout or one day of confirmed calibration tests. */
internal inline fun <T : Any> Sequence<T>.bestSetBy(
    preference: Comparator<T>,
    reps: (T) -> Int,
    maxKg: (T) -> Double,
): T? {
    var best: T? = null
    var bestShort: T? = null
    for (candidate in this) {
        if (best == null || preference.compare(candidate, best) > 0) best = candidate
        if (reps(candidate) <= SHORT_SET_MAX_REPS &&
            (bestShort == null || preference.compare(candidate, bestShort) > 0)
        ) bestShort = candidate
    }
    val highest = best ?: return null
    val cutoff = maxKg(highest) * (1.0 - SHORT_SET_TOLERANCE)
    // Allow for rounding in unit conversion, max estimation and stand-in ratios at the inclusive cutoff.
    val roundingMargin = 8 * Math.ulp(cutoff)
    return bestShort?.takeIf { maxKg(it) >= cutoff - roundingMargin } ?: highest
}
