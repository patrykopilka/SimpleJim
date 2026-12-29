package com.simplejim.tracker.ui

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.simplejim.tracker.data.RunReviewStore
import com.simplejim.tracker.scoring.RunReview

@Composable
internal fun rememberRunReviews(): RunReviews {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        RunReviews(RunReviewStore(context))
    }
}

internal class RunReviews(private val store: RunReviewStore) {
    constructor(preferences: SharedPreferences) : this(RunReviewStore(preferences))

    var reviews by mutableStateOf(store.restore())
        private set

    fun update(id: String, review: RunReview) {
        reviews = store.update(reviews, id, review)
    }
}
