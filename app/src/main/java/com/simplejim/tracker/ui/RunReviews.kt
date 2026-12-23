package com.simplejim.tracker.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.simplejim.tracker.scoring.RunReview

@Composable
internal fun rememberRunReviews(): RunReviews {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        RunReviews(context.getSharedPreferences("run_reviews", Context.MODE_PRIVATE))
    }
}

private const val ALL_OUT = "all_out"
private const val CONFIRMED = "confirmed"
private const val EXCLUDED = "excluded"
private val choices = setOf(ALL_OUT, CONFIRMED, EXCLUDED)

/** Saved cardio entries have stable IDs. Exclusion leaves the other choices intact. */
internal class RunReviews(private val preferences: SharedPreferences) {
    var reviews: Map<String, RunReview> by mutableStateOf(restore())
        private set

    private fun restore(): Map<String, RunReview> = buildMap {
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

    fun update(id: String, review: RunReview) {
        if (id.isBlank()) return
        val flags = buildSet {
            if (review.allOut) add(ALL_OUT)
            if (review.confirmed) add(CONFIRMED)
            if (review.excluded) add(EXCLUDED)
        }
        if (flags.isEmpty()) {
            preferences.edit().remove(id).apply()
            reviews = reviews - id
        } else {
            preferences.edit().putStringSet(id, flags).apply()
            reviews = reviews + (id to review)
        }
    }
}
