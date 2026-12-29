package com.simplejim.tracker.strength

import com.simplejim.tracker.data.readExerciseArray
import org.json.JSONException

/**
 * Adapter for the v1/v2 completed strength-session JSON. All legacy weights were entered in lb.
 * Read numeric fields directly from the original JSON. This avoids treating an absent weight as a legitimate unweighted set.
 */
fun legacyStrengthSets(
    sessionId: Long,
    performedAt: Long,
    exercisesJson: String?,
): List<SavedStrengthSet> {
    if (exercisesJson == null || sessionId <= 0 || performedAt <= 0) return emptyList()
    val exercises = try {
        readExerciseArray(exercisesJson)
    } catch (_: JSONException) {
        return emptyList()
    }
    return buildList {
        for (exerciseIndex in 0 until exercises.length()) {
            val row = exercises.optJSONObject(exerciseIndex) ?: continue
            val name = row.opt("name") as? String ?: continue
            val sets = row.optJSONArray("sets") ?: continue
            for (setIndex in 0 until sets.length()) {
                val set = sets.optJSONObject(setIndex) ?: continue
                val weight = (set.opt("weight") as? Number)?.toDouble() ?: continue
                val reps = (set.opt("reps") as? Number)?.toDouble() ?: continue
                if (reps !in 1.0..Int.MAX_VALUE.toDouble() || reps % 1 != 0.0) continue
                val observation = SavedStrengthSet(
                    sessionId, performedAt, name, EnteredLoad(weight, LoadUnit.Pounds), reps.toInt(),
                )
                if (observation.isValid()) add(observation)
            }
        }
    }
}
