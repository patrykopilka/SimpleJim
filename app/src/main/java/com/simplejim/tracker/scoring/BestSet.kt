package com.simplejim.tracker.scoring

internal const val SHORT_SET_MAX_REPS = 5
private const val SHORT_SET_TOLERANCE = 0.05

/** Rank by freshness (if applicable), max and tie-breakers. Prefer a short set
 * only within the winning tier and within 5% of its highest estimated max. */
internal inline fun <T : Any> Sequence<T>.bestSetBy(
    preference: Comparator<T>,
    reps: (T) -> Int,
    maxKg: (T) -> Double,
    sameTier: (T, T) -> Boolean = { _, _ -> true },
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
    return bestShort?.takeIf {
        sameTier(it, highest) && maxKg(it) >= cutoff - roundingMargin
    } ?: highest
}
