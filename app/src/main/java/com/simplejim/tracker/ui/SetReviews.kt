package com.simplejim.tracker.ui

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.simplejim.tracker.data.SetReviewStore
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey

@Composable
internal fun rememberSetReviews(history: List<WorkoutSession>): SetReviews {
    val context = LocalContext.current.applicationContext
    return remember(context, history) {
        SetReviews(SetReviewStore(history, context))
    }
}

internal class SetReviews(private val store: SetReviewStore) {
    constructor(history: List<WorkoutSession>, preferences: SharedPreferences) :
        this(SetReviewStore(history, preferences))

    var confirmations by mutableStateOf(store.restore())
        private set

    fun update(key: SetKey, value: Confirmation) {
        confirmations = store.update(confirmations, key, value)
    }
}
