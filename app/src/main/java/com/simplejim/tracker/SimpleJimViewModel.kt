package com.simplejim.tracker

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.data.DraftRevisionConflict
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.strength.ExerciseStrengthHistory
import com.simplejim.tracker.strength.StrengthSnapshotGate
import com.simplejim.tracker.strength.strengthExerciseKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DEFAULT_PRESET_EXERCISES = listOf(
    "Squat",
    "Deadlift",
    "Paused Bench Press",
    "Overhead Press",
    "Pull Ups",
    "Pendlay Row",
)

enum class SimpleJimTab {
    Home,
    Athlete,
    Track,
    History,
    Cardio,
}

enum class DraftReplacementAction {
    Reset,
    Repeat,
}

data class SimpleJimUiState(
    val selectedTab: SimpleJimTab = SimpleJimTab.Home,
    val draftNotes: String = "",
    val draftDate: LocalDate? = null,
    val draftExercises: List<DraftExercise> = emptyList(),
    val history: List<WorkoutSession> = emptyList(),
    val historyReady: Boolean = false,
    val legacyBenchSessionIds: Set<Long> = emptySet(),
    val validationMessage: String? = null,
    val lastSavedId: Long? = null,
    val draftReady: Boolean = false,
    val draftBusy: Boolean = true,
    val pendingDraftWrites: Int = 0,
    val draftStorageError: String? = null,
    val canDiscardUnreadableDraft: Boolean = false,
    val pendingDraftReplacement: DraftReplacementAction? = null,
    val quickPresets: List<String> = DEFAULT_PRESET_EXERCISES,
) {
    val canRepeatLastWorkout: Boolean
        get() = history.firstOrNull()?.let { !it.hasUnreadableDetails && it.exercises.isNotEmpty() } == true

    internal fun currentDraft() = WorkoutDraft(draftNotes, draftExercises, draftDate)
}

internal data class StrengthHistoryState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val failedToLoad: Boolean = false,
    val exercises: Map<String, ExerciseStrengthHistory> = emptyMap(),
    val selectedKey: String? = null,
    val openedFromWorkout: Boolean = false,
) {
    val backToExercises: Boolean get() = selectedKey != null && !openedFromWorkout

    fun withLoadedExercises(profiles: Map<String, ExerciseStrengthHistory>): StrengthHistoryState {
        val selection = selectedKey?.takeIf(profiles::containsKey)
        return copy(
            isLoading = false,
            failedToLoad = false,
            exercises = profiles,
            selectedKey = selection,
            openedFromWorkout = openedFromWorkout && selection != null,
        )
    }

    companion object {
        fun open(exerciseName: String? = null): StrengthHistoryState {
            val key = exerciseName?.let(::strengthExerciseKey)?.takeIf { it.isNotEmpty() }
            return StrengthHistoryState(isOpen = true, selectedKey = key, openedFromWorkout = key != null)
        }
    }
}

class SimpleJimViewModel(application: Application) : AndroidViewModel(application) {
    private val comparisons = application.getSharedPreferences("comparison", 0)
    private var overallSex by mutableStateOf(
        if (comparisons.getString("group", null) == "F") "F" else "M",
    )
    internal var lifter by mutableStateOf(
        LifterProfile.parse(
            comparisons.getString("sex", null).orEmpty(),
            comparisons.getString("age", null).orEmpty(),
            comparisons.getString("bodyweight", null).orEmpty(),
            comparisons.getString("weightUnit", null).orEmpty(),
        ),
    )
        private set
    internal val referenceSex: String get() = lifter?.sex ?: overallSex

    internal var vo2Reading by mutableStateOf(comparisons.readVo2())
        private set

    internal fun saveVo2Reading(reading: Vo2Reading?) {
        if (reading != null && ((lifter?.age ?: 0) < 18 || !reading.isRecent(LocalDate.now()))) return
        comparisons.edit().putVo2(reading).apply()
        vo2Reading = reading
    }

    internal fun setLifterProfile(value: LifterProfile?) {
        // A null string removes that key. Clearing a profile restores the pre-profile selection.
        comparisons.edit()
            .putString("sex", value?.sex)
            .putString("age", value?.age?.toString())
            .putString("bodyweight", value?.weight?.toPlainString())
            .putString("weightUnit", value?.weightUnit)
            .also { if (value == null) it.putVo2(null) }
            .apply()
        if (value == null) vo2Reading = null
        lifter = value
    }

    internal fun selectReferenceSex(group: String) {
        require(group == "M" || group == "F")
        overallSex = group
        comparisons.edit().putString("group", group).apply()
    }

    private var idCounter = 1L
    private val repository = WorkoutRepository(application)
    internal var strengthHistory by mutableStateOf(StrengthHistoryState())
        private set
    internal var pendingCalendarWorkout by mutableStateOf<ChartWorkout?>(null)
        private set
    private var strengthLoadJob: Job? = null
    private val strengthSnapshotGate = StrengthSnapshotGate()

    private var draftRevision: Long? = null
    private val draftCommands = Channel<DraftCommand>(Channel.UNLIMITED)

    private sealed interface DraftCommand {
        data object Restore : DraftCommand
        data class Persist(val draft: WorkoutDraft) : DraftCommand
        data object Reset : DraftCommand
        data class Save(val workout: WorkoutSession) : DraftCommand
    }

    var uiState by mutableStateOf(
        SimpleJimUiState(
            draftExercises = listOf(newDraftExercise()),
        ),
    )
        private set

    init {
        viewModelScope.launch {
            for (command in draftCommands) {
                try {
                    when (command) {
                        DraftCommand.Restore -> restoreDraft()
                        is DraftCommand.Persist -> {
                            draftRevision = repository.writeDraft(
                                requireNotNull(draftRevision),
                                WorkoutDraftJson.encode(command.draft),
                            )
                            uiState = uiState.copy(draftStorageError = null)
                        }
                        DraftCommand.Reset -> {
                            draftRevision = repository.writeDraft(requireNotNull(draftRevision), null)
                            uiState = uiState.copy(
                                draftReady = true,
                                draftBusy = false,
                                draftStorageError = null,
                                canDiscardUnreadableDraft = false,
                                draftNotes = "",
                                draftDate = null,
                                draftExercises = listOf(newDraftExercise()),
                                validationMessage = null,
                            )
                        }
                        is DraftCommand.Save -> {
                            draftRevision = repository.commitWorkout(command.workout, requireNotNull(draftRevision))
                            uiState = uiState.copy(
                                draftBusy = false,
                                draftStorageError = null,
                                selectedTab = SimpleJimTab.History,
                                draftNotes = "",
                                draftDate = null,
                                draftExercises = listOf(newDraftExercise()),
                                history = (listOf(command.workout) + uiState.history).sortedWith(
                                    compareByDescending<WorkoutSession> { it.performedAt }.thenByDescending { it.id },
                                ),
                                validationMessage = null,
                                lastSavedId = command.workout.id,
                            )
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // A pending save/reset owns the busy flag even when an earlier draft edit fails.
                    val failedPersist = command is DraftCommand.Persist
                    uiState = uiState.copy(
                        draftBusy = if (failedPersist) uiState.draftBusy else false,
                        draftStorageError = if (error is DraftRevisionConflict) {
                            "Another editor changed this draft. These edits were not stored."
                        } else when (command) {
                            DraftCommand.Restore -> "Could not load the draft. Nothing was overwritten."
                            DraftCommand.Reset -> "Could not clear the draft. No workout history was changed."
                            is DraftCommand.Save -> "Could not save this workout. Your draft is still here."
                            is DraftCommand.Persist -> "Could not store this draft yet. Keep the app open and retry."
                        },
                    )
                } finally {
                    if (command is DraftCommand.Persist) {
                        uiState = uiState.copy(pendingDraftWrites = uiState.pendingDraftWrites - 1)
                    }
                    if (command is DraftCommand.Save) {
                        strengthSnapshotGate.finishWorkoutSave()
                        reloadStrengthHistory()
                    }
                }
            }
        }
        draftCommands.trySend(DraftCommand.Restore)
    }

    private suspend fun restoreDraft() {
        val history = repository.loadWorkouts()
        // Take the snapshot before any editor can save a new session, even on a fresh install.
        val legacyBench = withContext(Dispatchers.IO) {
            legacyBenchSessions(getApplication<Application>().getSharedPreferences("bench_rollout", 0), history)
        }
        uiState = uiState.copy(history = history, historyReady = true, legacyBenchSessionIds = legacyBench)
        val stored = repository.readDraft()
        draftRevision = stored.revision
        val draft = try {
            stored.payloadJson?.let(WorkoutDraftJson::decode)
        } catch (_: Exception) {
            uiState = uiState.copy(
                draftBusy = false,
                draftStorageError = "This draft could not be read. It has not been overwritten.",
                canDiscardUnreadableDraft = true,
            )
            return
        }
        if (draft != null) idCounter = draft.exercises.maxOf { it.id } + 1
        uiState = uiState.copy(
            draftReady = true,
            draftBusy = false,
            draftStorageError = null,
            canDiscardUnreadableDraft = false,
            draftNotes = draft?.notes.orEmpty(),
            draftDate = draft?.performedDate,
            draftExercises = draft?.exercises ?: listOf(newDraftExercise()),
        )
    }

    fun retryDraftStorage() {
        if (uiState.draftBusy) return
        if (uiState.draftReady) {
            persistDraft(currentDraft())
        } else {
            uiState = uiState.copy(draftBusy = true, draftStorageError = null)
            draftCommands.trySend(DraftCommand.Restore)
        }
    }

    fun selectTab(tab: SimpleJimTab) {
        if (tab != SimpleJimTab.History) {
            closeStrengthHistory()
            pendingCalendarWorkout = null
        }
        uiState = uiState.copy(selectedTab = tab)
    }

    internal fun openCalendarWorkout(workout: ChartWorkout) {
        closeStrengthHistory()
        pendingCalendarWorkout = workout
        selectTab(SimpleJimTab.History)
    }

    internal fun calendarWorkoutOpened() {
        pendingCalendarWorkout = null
    }

    fun openStrengthHistory(exerciseName: String? = null) {
        strengthHistory = StrengthHistoryState.open(exerciseName)
        reloadStrengthHistory()
    }

    fun reloadStrengthHistory() {
        if (!strengthHistory.isOpen) return
        strengthLoadJob?.cancel()
        strengthLoadJob = null
        strengthHistory = strengthHistory.copy(isLoading = true, failedToLoad = false)
        val ticket = strengthSnapshotGate.beginLoad() ?: return
        strengthLoadJob = viewModelScope.launch {
            try {
                val profiles = repository.loadStrengthHistory()
                if (strengthSnapshotGate.isCurrent(ticket)) {
                    strengthHistory = strengthHistory.withLoadedExercises(profiles)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (strengthSnapshotGate.isCurrent(ticket)) {
                    strengthHistory = strengthHistory.copy(isLoading = false, failedToLoad = true)
                }
            }
        }
    }

    fun selectStrengthExercise(key: String) {
        if (key in strengthHistory.exercises) strengthHistory = strengthHistory.copy(selectedKey = key)
    }

    fun goBackFromStrengthHistory() {
        if (strengthHistory.backToExercises) {
            strengthHistory = strengthHistory.copy(selectedKey = null)
        } else closeStrengthHistory()
    }

    private fun closeStrengthHistory() {
        strengthSnapshotGate.invalidate()
        strengthLoadJob?.cancel()
        strengthLoadJob = null
        strengthHistory = StrengthHistoryState()
    }

    fun updateNotes(notes: String) {
        editDraft { copy(draftNotes = notes) }
    }

    fun updateWorkoutDate(date: LocalDate?) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        if (workoutPerformedAt(date, now, zone) == null) {
            uiState = uiState.copy(validationMessage = INVALID_WORKOUT_DATE)
            return
        }
        editDraft { copy(draftDate = date?.takeUnless { it == now.atZone(zone).toLocalDate() }) }
    }

    fun addExercise() {
        editDraft { copy(draftExercises = draftExercises + newDraftExercise()) }
    }

    fun addPresetExercise(name: String) {
        editDraft { copy(draftExercises = draftExercises.withPreset(name, ::nextId)) }
    }

    fun removeExercise(exerciseId: Long) {
        editDraft {
            val remaining = draftExercises.filterNot { it.id == exerciseId }
            copy(draftExercises = remaining.ifEmpty { listOf(newDraftExercise()) })
        }
    }

    fun updateExerciseName(exerciseId: Long, name: String) {
        updateExercise(exerciseId) { exercise ->
            exercise.withNameInput(name)
        }
    }

    fun addSet(exerciseId: Long) {
        updateExercise(exerciseId) { exercise ->
            exercise.copy(sets = exercise.sets + DraftSet())
        }
    }

    fun copyLastSet(exerciseId: Long) {
        updateExercise(exerciseId) { exercise ->
            exercise.copy(sets = exercise.sets.withCopiedLastSet())
        }
    }

    fun removeLastSet(exerciseId: Long) {
        updateExercise(exerciseId) { exercise ->
            val trimmedSets = if (exercise.sets.size > 1) exercise.sets.dropLast(1) else exercise.sets
            exercise.copy(sets = trimmedSets)
        }
    }

    fun updateSetWeight(exerciseId: Long, setId: String, weight: String) {
        updateExercise(exerciseId) { exercise ->
            exercise.editSet(setId) { it.withWeightInput(weight) }
        }
    }

    fun updateSetReps(exerciseId: Long, setId: String, reps: String) {
        updateExercise(exerciseId) { exercise ->
            exercise.editSet(setId) { it.withRepsInput(reps) }
        }
    }

    fun requestDraftReset() = requestDraftReplacement(DraftReplacementAction.Reset)

    fun requestRepeatLastWorkout() = requestDraftReplacement(DraftReplacementAction.Repeat)

    fun cancelDraftReplacement() {
        uiState = uiState.copy(pendingDraftReplacement = null)
    }

    fun confirmDraftReplacement() {
        val action = uiState.pendingDraftReplacement ?: return
        uiState = uiState.copy(pendingDraftReplacement = null)
        if (canReplaceDraft(action)) performDraftReplacement(action)
    }

    private fun requestDraftReplacement(action: DraftReplacementAction) {
        if (uiState.pendingDraftReplacement != null || !canReplaceDraft(action)) return
        // An unreadable payload could contain meaningful input; never discard it silently.
        if (uiState.canDiscardUnreadableDraft || currentDraft().hasMeaningfulInput()) {
            uiState = uiState.copy(pendingDraftReplacement = action)
        } else {
            performDraftReplacement(action)
        }
    }

    private fun canReplaceDraft(action: DraftReplacementAction): Boolean {
        if (uiState.draftBusy) return false
        return when (action) {
            DraftReplacementAction.Reset -> uiState.draftReady || uiState.canDiscardUnreadableDraft
            DraftReplacementAction.Repeat -> uiState.draftReady && uiState.canRepeatLastWorkout
        }
    }

    private fun performDraftReplacement(action: DraftReplacementAction) {
        when (action) {
            DraftReplacementAction.Reset -> {
                uiState = uiState.copy(draftBusy = true, draftStorageError = null)
                draftCommands.trySend(DraftCommand.Reset)
            }
            DraftReplacementAction.Repeat -> repeatLastWorkout()
        }
    }

    private fun repeatLastWorkout() {
        val lastSession = uiState.history.firstOrNull() ?: return
        val repeatedExercises = lastSession.exercises.map { it.repeatAsDraft(nextId()) }
        editDraft {
            copy(
                selectedTab = SimpleJimTab.Track,
                draftNotes = "",
                draftExercises = repeatedExercises.ifEmpty { listOf(newDraftExercise()) },
            )
        }
    }

    fun saveWorkout() {
        if (!uiState.draftReady || uiState.draftBusy || uiState.pendingDraftReplacement != null) return
        val validation = currentDraft().validateForSave()
        val cleanedExercises = when (validation) {
            is DraftValidation.Ready -> validation.exercises
            is DraftValidation.Invalid -> {
                uiState = uiState.copy(validationMessage = validation.message)
                return
            }
        }

        val now = Instant.now()
        val performedAt = workoutPerformedAt(uiState.draftDate, now, ZoneId.systemDefault())
        if (performedAt == null) {
            uiState = uiState.copy(validationMessage = INVALID_WORKOUT_DATE)
            return
        }
        val session = WorkoutSession(
            // Separate saves on the same past date must remain distinct sessions.
            id = now.toEpochMilli(),
            performedAt = performedAt,
            notes = uiState.draftNotes.trim(),
            exercises = cleanedExercises,
        )
        uiState = uiState.copy(draftBusy = true, draftStorageError = null, validationMessage = null)
        strengthSnapshotGate.beginWorkoutSave()
        reloadStrengthHistory()
        draftCommands.trySend(DraftCommand.Save(session))
    }

    private fun updateExercise(exerciseId: Long, transform: (DraftExercise) -> DraftExercise) {
        editDraft {
            copy(draftExercises = draftExercises.map { exercise ->
                if (exercise.id == exerciseId) transform(exercise) else exercise
            })
        }
    }

    private fun editDraft(update: SimpleJimUiState.() -> SimpleJimUiState) {
        if (!uiState.draftReady || uiState.draftBusy || uiState.pendingDraftReplacement != null) return
        val previous = currentDraft()
        uiState = uiState.update().copy(validationMessage = null)
        val next = currentDraft()
        if (next != previous) persistDraft(next)
    }

    private fun persistDraft(draft: WorkoutDraft) {
        uiState = uiState.copy(pendingDraftWrites = uiState.pendingDraftWrites + 1)
        draftCommands.trySend(DraftCommand.Persist(draft))
    }

    private fun currentDraft() = uiState.currentDraft()

    private fun newDraftExercise() = DraftExercise(id = nextId())

    private fun nextId(): Long {
        val currentId = idCounter
        idCounter += 1
        return currentId
    }

    companion object {
        private const val INVALID_WORKOUT_DATE = "Choose today or an earlier valid workout date."

        fun factory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SimpleJimViewModel(application) as T
            }
        }
    }
}
