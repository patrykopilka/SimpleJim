package com.simplejim.tracker.data

import org.json.JSONArray
import org.json.JSONObject

data class WorkoutSet(
    val weight: Double,
    val reps: Int,
)

data class WorkoutExercise(
    val name: String,
    val sets: List<WorkoutSet>,
)

data class WorkoutSession(
    val id: Long,
    val performedAt: Long,
    val notes: String,
    val exercises: List<WorkoutExercise>,
    // Read-only flag. An incomplete display must never become a new workout.
    val hasUnreadableDetails: Boolean = false,
)

fun WorkoutExercise.toJsonObject(): JSONObject {
    val jsonObject = JSONObject()
    jsonObject.put("name", name)
    val setsArray = JSONArray()
    sets.forEach { set ->
        val setObject = JSONObject()
        setObject.put("weight", set.weight)
        setObject.put("reps", set.reps)
        setsArray.put(setObject)
    }
    jsonObject.put("sets", setsArray)
    return jsonObject
}

fun List<WorkoutExercise>.toJsonString(): String {
    val exercises = JSONArray()
    forEach { exercise ->
        exercises.put(exercise.toJsonObject())
    }
    return exercises.toString()
}

internal data class DecodedExercises(val exercises: List<WorkoutExercise>, val incomplete: Boolean)

internal fun exercisesFromJson(rawJson: String): DecodedExercises {
    val rows = JSONArray(rawJson)
    var incomplete = false
    val exercises = mutableListOf<WorkoutExercise>()
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i)
        val name = row?.opt("name") as? String
        val sets = row?.optJSONArray("sets")
        if (name.isNullOrBlank() || sets == null || sets.length() == 0) {
            incomplete = true
            continue
        }
        val valid = (0 until sets.length()).mapNotNull { index ->
            val set = sets.optJSONObject(index) ?: return@mapNotNull null
            val weight = (set.opt("weight") as? Number)?.toDouble() ?: return@mapNotNull null
            val reps = (set.opt("reps") as? Number)?.toDouble() ?: return@mapNotNull null
            if (!weight.isFinite() || weight < 0.0 ||
                reps !in 1.0..Int.MAX_VALUE.toDouble() || reps % 1 != 0.0
            ) return@mapNotNull null
            WorkoutSet(weight, reps.toInt())
        }
        if (valid.size != sets.length()) incomplete = true
        if (valid.isNotEmpty()) exercises.add(WorkoutExercise(name, valid))
    }
    return DecodedExercises(exercises, incomplete)
}
