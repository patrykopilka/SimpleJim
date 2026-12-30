package com.simplejim.tracker

import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

object WorkoutDraftJson {
    private const val VERSION = 1

    fun encode(draft: WorkoutDraft): String = JSONObject().apply {
        put("version", VERSION)
        put("notes", draft.notes)
        draft.performedDate?.let { put("performedDate", it.toString()) }
        put("exercises", JSONArray().apply {
            draft.exercises.forEach { exercise ->
                put(JSONObject().apply {
                    put("id", exercise.id)
                    put("name", exercise.name)
                    if (exercise.applyNameMerges) put("applyNameMerges", true)
                    put("sets", JSONArray().apply {
                        exercise.sets.forEach { set ->
                            put(JSONObject().apply {
                                put("id", set.id)
                                put("weight", set.weight)
                                put("reps", set.reps)
                            })
                        }
                    })
                })
            }
        })
    }.toString()

    fun decode(payload: String): WorkoutDraft {
        // JSONObject alone stops at the first closing brace. A literal NUL may also
        // look like EOF. Escaped NULs are valid and must survive draft restoration.
        require('\u0000' !in payload) { "Unexpected NUL in workout draft" }
        val tokens = JSONTokener(payload.trimEnd(' ', '\t', '\r', '\n'))
        val json = JSONObject(tokens)
        require(!tokens.more()) { "Unexpected content after workout draft" }
        require(json.getInt("version") == VERSION) { "Unsupported workout draft version" }
        val rows = json.getJSONArray("exercises")
        val ids = mutableSetOf<Long>()
        val exercises = List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val id = row.getLong("id")
            require(id in 1L until Long.MAX_VALUE - 1 && ids.add(id)) { "Invalid exercise ID" }
            val sets = row.getJSONArray("sets")
            val setIds = mutableSetOf<String>()
            require(sets.length() > 0) { "Missing workout set" }
            DraftExercise(
                id = id,
                name = readString(row, "name"),
                // A pre-cleanup draft keeps its name until the user edits that field.
                applyNameMerges = row.optBoolean("applyNameMerges", false),
                sets = List(sets.length()) { setIndex ->
                    val set = sets.getJSONObject(setIndex)
                    // Older drafts have no set IDs. Give each original row a stable ID
                    // without writing on restore. The next edit persists these IDs.
                    val setId = if (set.has("id")) readString(set, "id") else "legacy:$id:$setIndex"
                    require(setId.isNotBlank() && setIds.add(setId)) { "Invalid set ID" }
                    DraftSet(readString(set, "weight"), readString(set, "reps"), setId)
                },
            )
        }
        require(exercises.isNotEmpty()) { "Missing workout exercise" }
        // A calendar choice survives time-zone changes. Check for future dates at save time.
        val performedDate = if (json.has("performedDate")) {
            val text = readString(json, "performedDate")
            require(text.length == 10) { "Invalid workout date" }
            LocalDate.parse(text)
        } else null
        return WorkoutDraft(readString(json, "notes"), exercises, performedDate)
    }

    private fun readString(row: JSONObject, key: String): String {
        val text = row.get(key)
        require(text is String && !text.hasUnpairedSurrogate()) { "Invalid draft text" }
        return text
    }
}
