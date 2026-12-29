package com.simplejim.tracker.data

import android.content.Context
import android.content.SharedPreferences
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.SetKey

/** Store only explicit choices. Include the source details in the key so a changed
 * set at the same position cannot inherit a previous technique or effort claim. */
class SetReviewStore(history: List<WorkoutSession>, private val preferences: SharedPreferences) {
    constructor(history: List<WorkoutSession>, context: Context) :
        this(history, context.getSharedPreferences("set_reviews", Context.MODE_PRIVATE))

    private val sessions = history.associateBy { it.id }

    private fun storageKey(key: SetKey): String? {
        val session = sessions[key.sessionId]?.takeUnless { it.hasUnreadableDetails } ?: return null
        val exercise = session.exercises.getOrNull(key.exerciseIndex) ?: return null
        val set = exercise.sets.getOrNull(key.setIndex) ?: return null
        return "${key.sessionId}/${key.exerciseIndex}/${key.setIndex}/" +
            "${session.performedAt}/${set.weight.toBits()}/${set.reps}/${exercise.name}"
    }

    fun restore(): Map<SetKey, Confirmation> = buildMap {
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

    fun update(
        confirmations: Map<SetKey, Confirmation>,
        key: SetKey,
        value: Confirmation,
    ): Map<SetKey, Confirmation> {
        val id = storageKey(key) ?: return confirmations
        val editor = preferences.edit()
        val choice = when (value.standardMet) {
            true -> if (value.testedToFailure) "tested" else "met"
            false -> "excluded"
            null -> null
        }
        if (choice == null) {
            editor.remove(id).apply()
            return confirmations - key
        } else {
            editor.putString(id, choice).apply()
            return confirmations + (key to if (value.standardMet == true) value else Confirmation(false))
        }
    }
}
