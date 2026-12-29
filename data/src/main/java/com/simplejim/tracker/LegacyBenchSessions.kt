package com.simplejim.tracker

import android.content.Context
import android.content.SharedPreferences
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.isLegacyBenchName

fun legacyBenchSessions(context: Context, history: List<WorkoutSession>): Set<Long> =
    legacyBenchSessions(context.getSharedPreferences("bench_rollout", Context.MODE_PRIVATE), history)

/** Capture once, even when the list is empty. New sessions may have an older performedAt. */
@Synchronized
fun legacyBenchSessions(preferences: SharedPreferences, history: List<WorkoutSession>): Set<Long> {
    val key = "bench_session_ids"
    preferences.getStringSet(key, null)?.let { saved ->
        return saved.mapNotNullTo(mutableSetOf(), String::toLongOrNull)
    }
    val ids = history.filter { session ->
        session.exercises.any { isLegacyBenchName(it.name) }
    }.mapTo(mutableSetOf()) { it.id }
    val editor = preferences.edit()
    editor.putStringSet(key, ids.mapTo(mutableSetOf()) { it.toString() })
    if (!editor.commit()) {
        // commit can fail after updating the in-memory map. A retry must persist the snapshot first.
        preferences.edit().remove(key).apply()
        error("Could not persist the original Bench Press session IDs")
    }
    return ids
}
