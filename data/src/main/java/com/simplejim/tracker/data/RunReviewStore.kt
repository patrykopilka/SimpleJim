package com.simplejim.tracker.data

import android.content.Context
import android.content.SharedPreferences
import com.simplejim.tracker.scoring.RunReview

private const val ALL_OUT = "all_out"
private const val CONFIRMED = "confirmed"
private const val EXCLUDED = "excluded"
private val choices = setOf(ALL_OUT, CONFIRMED, EXCLUDED)

/** Saved cardio entries have stable IDs. Exclusion leaves the other choices intact. */
class RunReviewStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("run_reviews", Context.MODE_PRIVATE))

    fun restore(): Map<String, RunReview> = buildMap {
        for ((id, flags) in preferences.all) {
            if (id.isNullOrBlank() || flags !is Set<*> || flags.isEmpty()) continue
            if (flags.any { it !is String || it !in choices }) continue
            val review = RunReview(
                allOut = ALL_OUT in flags,
                confirmed = CONFIRMED in flags,
                excluded = EXCLUDED in flags,
            )
            put(id, review)
        }
    }

    fun update(reviews: Map<String, RunReview>, id: String, review: RunReview): Map<String, RunReview> {
        if (id.isBlank()) return reviews
        val flags = buildSet {
            if (review.allOut) add(ALL_OUT)
            if (review.confirmed) add(CONFIRMED)
            if (review.excluded) add(EXCLUDED)
        }
        if (flags.isEmpty()) {
            preferences.edit().remove(id).apply()
            return reviews - id
        } else {
            preferences.edit().putStringSet(id, flags).apply()
            return reviews + (id to review)
        }
    }
}
