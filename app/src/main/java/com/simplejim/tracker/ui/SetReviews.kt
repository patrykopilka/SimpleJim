package com.simplejim.tracker.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey

@Composable
internal fun rememberSetReviews(history: List<WorkoutSession>): SetReviews {
    val context = LocalContext.current.applicationContext
    return remember(context, history) {
        SetReviews(history, context.getSharedPreferences("set_reviews", Context.MODE_PRIVATE))
    }
}

/** Store only explicit choices. Include the source details in the key so a changed
 * set at the same position cannot inherit a previous technique or effort claim. */
internal class SetReviews(history: List<WorkoutSession>, private val preferences: SharedPreferences) {
    private val sessions = history.associateBy { it.id }

    private fun storageKey(key: SetKey): String? {
        val session = sessions[key.sessionId]?.takeUnless { it.hasUnreadableDetails } ?: return null
        val exercise = session.exercises.getOrNull(key.exerciseIndex) ?: return null
        val set = exercise.sets.getOrNull(key.setIndex) ?: return null
        return "${key.sessionId}/${key.exerciseIndex}/${key.setIndex}/" +
            "${session.performedAt}/${set.weight.toBits()}/${set.reps}/${exercise.name}"
    }

    var confirmations: Map<SetKey, Confirmation> by mutableStateOf(restore())
        private set

    private fun restore(): Map<SetKey, Confirmation> = buildMap {
        for ((id, value) in preferences.all) {
            val parts = id.split('/', limit = 4)
            if (parts.size != 4) continue
            val key = SetKey(
                parts[0].toLongOrNull() ?: continue,
                parts[1].toIntOrNull() ?: continue,
                parts[2].toIntOrNull() ?: continue,
            )
            if (id != storageKey(key)) continue
            val confirmation = when (value) {
                "tested" -> Confirmation(true, true)
                "met" -> Confirmation(true)
                "excluded" -> Confirmation(false)
                else -> continue
            }
            put(key, confirmation)
        }
    }

    fun update(key: SetKey, value: Confirmation) {
        val id = storageKey(key) ?: return
        val editor = preferences.edit()
        val choice = when (value.standardMet) {
            true -> if (value.testedToFailure) "tested" else "met"
            false -> "excluded"
            null -> null
        }
        if (choice == null) {
            editor.remove(id).apply()
            confirmations = confirmations - key
        } else {
            editor.putString(id, choice).apply()
            confirmations = confirmations + (key to if (value.standardMet == true) value else Confirmation(false))
        }
    }
}
