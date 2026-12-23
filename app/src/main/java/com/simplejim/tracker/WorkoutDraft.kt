package com.simplejim.tracker

import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSet
import com.simplejim.tracker.standards.newExerciseName
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

data class DraftExercise(
    val id: Long,
    val name: String = "",
    val sets: List<DraftSet> = listOf(DraftSet()),
    internal val applyNameMerges: Boolean = true,
) {
    // Preserve the text while typing. A longer custom name can start with a known alias.
    internal val nameForSave: String
        get() = if (applyNameMerges) newExerciseName(name.trim()) else name.trim()

    internal fun hasInput() = name.isNotBlank() || sets.any { it.weight.isNotBlank() || it.reps.isNotBlank() }

    internal fun withNameInput(input: String): DraftExercise =
        if (name == input) this else copy(name = input, applyNameMerges = true)
}

internal fun WorkoutExercise.repeatAsDraft(id: Long) = DraftExercise(
    id = id,
    name = newExerciseName(name),
    sets = sets.map { DraftSet(it.weight.toString(), it.reps.toString()) },
)

internal fun DraftExercise.editSet(setId: String, update: (DraftSet) -> DraftSet): DraftExercise =
    copy(sets = sets.map { if (it.id == setId) update(it) else it })

internal fun List<DraftExercise>.withPreset(name: String, nextId: () -> Long): List<DraftExercise> {
    val preset = newExerciseName(name)
    val last = lastOrNull()
    val set = last?.sets?.singleOrNull()
    return if (last != null && last.name.isEmpty() && set != null && set.weight.isEmpty() && set.reps.isEmpty()) {
        dropLast(1) + last.withNameInput(preset)
    } else {
        this + DraftExercise(id = nextId(), name = preset)
    }
}

internal data class WorkoutDraft(
    val notes: String,
    val exercises: List<DraftExercise>,
    // Null follows the clock at save time, even after an overnight draft restore.
    val performedDate: LocalDate? = null,
) {
    init {
        require(performedDate == null || performedDate.year in 1970..9999) { "Invalid workout date" }
    }

    fun hasMeaningfulInput(): Boolean = performedDate != null || notes.isNotBlank() || exercises.any { it.hasInput() }
}

internal sealed interface DraftValidation {
    data class Ready(val exercises: List<WorkoutExercise>) : DraftValidation
    data class Invalid(val message: String) : DraftValidation
}

internal fun WorkoutDraft.validateForSave(): DraftValidation {
    // Committing clears the entire draft. Only completely blank placeholders may be skipped.
    val completed = mutableListOf<WorkoutExercise>()
    for ((index, exercise) in exercises.withIndex()) {
        val name = exercise.nameForSave
        val number = index + 1
        val sets = mutableListOf<WorkoutSet>()
        for ((setIndex, row) in exercise.sets.withIndex()) {
            if (row.weight.isBlank() && row.reps.isBlank()) continue
            if (name.isEmpty()) return DraftValidation.Invalid("Name exercise $number before saving.")
            val set = row.toWorkoutSetOrNull() ?: return DraftValidation.Invalid(
                "Exercise $number, set ${setIndex + 1} needs a weight of 0 or more and at least 1 rep. " +
                    "Complete it or clear both fields.",
            )
            sets.add(set)
        }
        if (name.isEmpty()) continue
        if (sets.isEmpty()) return DraftValidation.Invalid("Add a set to exercise $number or clear its name.")
        completed.add(WorkoutExercise(name, sets))
    }
    return if (completed.isEmpty()) {
        DraftValidation.Invalid("Add at least one named exercise with valid weight and reps before saving.")
    } else {
        DraftValidation.Ready(completed)
    }
}

internal object WorkoutDraftJson {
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
        val json = JSONObject(payload)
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

    private fun readString(row: JSONObject, key: String): String =
        row.get(key) as? String ?: throw IllegalArgumentException("Invalid draft text")
}
