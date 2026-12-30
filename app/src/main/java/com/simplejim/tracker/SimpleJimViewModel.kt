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
import com.simplejim.tracker.data.DraftToken
import com.simplejim.tracker.data.WorkoutEdit
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.data.WorkoutRevisionConflict
import com.simplejim.tracker.data.deleteWorkout
import com.simplejim.tracker.data.openEdit
import com.simplejim.tracker.data.saveEdit
import com.simplejim.tracker.data.undoWorkout
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.strength.ExerciseStrengthHistory
import com.simplejim.tracker.strength.StrengthSnapshotGate
import com.simplejim.tracker.strength.strengthExerciseKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    val historyLoadFailed: Boolean = false,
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

class SimpleJimViewModel(
    application: Application,
    private val repository: WorkoutRepository = WorkoutRepository(application),
) : AndroidViewModel(application) {
    private val comparisons = ComparisonPreferences(application)
    private var overallSex by mutableStateOf(comparisons.readGroup())
    internal var lifter by mutableStateOf(comparisons.readProfile())
        private set
    internal val referenceSex: String get() = lifter?.sex ?: overallSex

    internal var vo2Reading by mutableStateOf(comparisons.readVo2())
        private set

    internal fun saveVo2Reading(reading: Vo2Reading?) {
        if (reading != null && ((lifter?.age ?: 0) < 18 || !reading.isRecent(LocalDate.now()))) return
        comparisons.saveVo2(reading)
        vo2Reading = reading
    }

    internal fun setLifterProfile(value: LifterProfile?) {
        comparisons.saveProfile(value)
        if (value == null) vo2Reading = null
        lifter = value
    }

    internal fun selectReferenceSex(group: String) {
        require(group == "M" || group == "F")
        overallSex = group
        comparisons.saveGroup(group)
    }

    private var idCounter = 1L
    internal var strengthHistory by mutableStateOf(StrengthHistoryState())
        private set
    internal var pendingCalendarWorkout by mutableStateOf<ChartWorkout?>(null)
        private set
    private var strengthLoadJob: Job? = null
    private val strengthSnapshotGate = StrengthSnapshotGate()

    private var draftToken: DraftToken? = null
    private val pendingSave = PendingWorkoutSave()
    private val draftCommands = Channel<DraftCommand>(Channel.UNLIMITED)
    // Retry can run while Track is saving. Publish the read and the new workout in
    // transaction order so neither drops the save nor adds its card twice.
    private val historyMutex = Mutex()

    private sealed interface DraftCommand {
        data object Restore : DraftCommand
        data class Persist(val draft: WorkoutDraft) : DraftCommand
        data object Reset : DraftCommand
        data class Save(val workout: WorkoutSession, val draft: WorkoutDraft) : DraftCommand
    }

    var uiState by mutableStateOf(
        SimpleJimUiState(
            draftExercises = listOf(newDraftExercise()),
        ),
    )
        private set

    init {
        viewModelScope.launch {
            loadInitialHistory()
            for (command in draftCommands) {
                try {
                    when (command) {
                        DraftCommand.Restore -> restoreDraft()
                        is DraftCommand.Persist -> {
                            draftToken = repository.writeDraft(
                                requireNotNull(draftToken),
                                command.draft,
                            )
                            uiState = uiState.copy(draftStorageError = null)
                        }
                        DraftCommand.Reset -> {
                            draftToken = repository.writeDraft(requireNotNull(draftToken), null)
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
                        is DraftCommand.Save -> historyMutex.withLock {
                            val saved = repository.commitWorkout(
                                command.workout, requireNotNull(draftToken), command.draft,
                            )
                            draftToken = saved.token
                            pendingSave.clear()
                            change = null
                            uiState = uiState.copy(
                                draftBusy = false,
                                draftStorageError = null,
                                selectedTab = SimpleJimTab.History,
                                draftNotes = "",
                                draftDate = null,
                                draftExercises = listOf(newDraftExercise()),
                                history = (listOf(saved.workout) + uiState.history).sortedWith(
                                    compareByDescending<WorkoutSession> { it.performedAt }.thenByDescending { it.id },
                                ),
                                validationMessage = null,
                                lastSavedId = saved.workout.id,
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

    private suspend fun loadHistory() = historyMutex.withLock {
        val history = repository.loadWorkouts()
        val legacyBench = history.filter { it.legacyBench }.mapTo(mutableSetOf()) { it.id }
        uiState = uiState.copy(
            history = history, historyReady = true, historyLoadFailed = false, legacyBenchSessionIds = legacyBench,
        )
    }

    private suspend fun loadInitialHistory() {
        try {
            loadHistory()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            uiState = uiState.copy(historyLoadFailed = true)
        }
    }

    internal fun retryInitialHistory() {
        if (!uiState.historyLoadFailed) return
        uiState = uiState.copy(historyLoadFailed = false)
        viewModelScope.launch { loadInitialHistory() }
    }

    internal suspend fun reloadRecoveredHistory() {
        loadHistory()
        reloadStrengthHistory()
    }

    private suspend fun restoreDraft() {
        val stored = repository.readDraft(retryBlocked = uiState.canDiscardUnreadableDraft)
        draftToken = stored.token
        val draft = stored.draft
        if (stored.blocked) {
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
        if (uiState.draftBusy || changeBusy) return
        if (uiState.draftReady) {
            persistDraft(currentDraft())
        } else {
            uiState = uiState.copy(draftBusy = true, draftStorageError = null)
            draftCommands.trySend(DraftCommand.Restore)
        }
    }

    fun selectTab(tab: SimpleJimTab) {
        if (changeBusy || editing != null || deleting != null) return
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
        if (changeBusy) return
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

    internal var editing by mutableStateOf<SavedWorkoutEditor?>(null)
        private set
    internal var deleting by mutableStateOf<WorkoutEdit?>(null)
        private set
    internal var change by mutableStateOf<WorkoutChange?>(null)
        private set
    internal var changeBusy by mutableStateOf(false)
        private set
    internal var changeError by mutableStateOf<Int?>(null)
        private set
    internal var focusWorkoutId by mutableStateOf<Long?>(null)
        private set

    internal fun workoutFocused() {
        focusWorkoutId = null
    }

    internal fun requestChange(id: Long, action: WorkoutAction) {
        if (uiState.draftBusy || changeBusy || editing != null || deleting != null || changeError != null) return
        changeBusy = true
        viewModelScope.launch {
            try {
                val source = repository.openEdit(id)
                when (action) {
                    WorkoutAction.Edit -> editing = SavedWorkoutEditor(source, uiState.history)
                    WorkoutAction.Delete -> deleting = source
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                changeError = R.string.workout_open_error
            } finally {
                changeBusy = false
            }
        }
    }

    internal fun cancelChange() {
        if (changeBusy) return
        editing = null
        deleting = null
    }

    internal fun dismissUndo() {
        if (!changeBusy) change = null
    }

    internal fun dismissChangeError() {
        // A committed change may have made the cached history unsafe for Repeat or Delete.
        if (!changeBusy && changeError != R.string.workout_refresh_error) changeError = null
    }

    internal fun saveChanges(refreshReviews: () -> Unit) {
        if (changeBusy) return
        val editor = editing ?: return
        if (editor.stale) return
        val draft = editor.prepare() ?: return
        applyChange(editor.original.sessionId, refreshReviews) {
            WorkoutChange(repository.saveEdit(editor.original, draft), deleted = false)
        }
    }

    internal fun confirmDelete(refreshReviews: () -> Unit) {
        val target = deleting ?: return
        applyChange(null, refreshReviews) {
            WorkoutChange(repository.deleteWorkout(target), deleted = true)
        }
    }

    internal fun undoChanges(refreshReviews: () -> Unit) {
        val undo = change?.undo ?: return
        applyChange(undo.sessionId, refreshReviews) {
            repository.undoWorkout(undo)
            null
        }
    }

    // Keep the draft token, partial input and any pending autosaves independent of History.
    // Publish a receipt only after commit. A subsequent read failure must never replay a write.
    private fun applyChange(
        focus: Long?,
        refreshReviews: () -> Unit,
        write: suspend () -> WorkoutChange?,
    ) {
        if (changeBusy || uiState.draftBusy) return
        changeBusy = true
        editing?.setBusy(true)
        strengthSnapshotGate.beginWorkoutSave()
        viewModelScope.launch {
            try {
                val result = write()
                refreshReviews()
                refreshHistory()
                change = result
                editing = null
                deleting = null
                uiState = uiState.copy(lastSavedId = null)
                focusWorkoutId = focus
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: WorkoutRevisionConflict) {
                editing?.stale = true
                if (editing == null && deleting == null) change = null
                deleting = null
                changeError = R.string.workout_conflict
                refreshReviews()
                refreshHistory()
            } catch (_: Exception) {
                changeError = R.string.workout_change_error
            } finally {
                editing?.setBusy(false)
                changeBusy = false
                strengthSnapshotGate.finishWorkoutSave()
                reloadStrengthHistory()
            }
        }
    }

    private suspend fun refreshHistory() {
        try {
            loadHistory()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            changeError = R.string.workout_refresh_error
        }
    }

    internal fun retryHistory() {
        if (changeBusy) return
        changeBusy = true
        changeError = null
        viewModelScope.launch {
            try {
                refreshHistory()
            } finally {
                changeBusy = false
            }
        }
    }

    internal val draftInputs = WorkoutInputs(::nextId, ::editDraft)

    fun updateWorkoutDate(date: LocalDate?) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        if (workoutPerformedAt(date, now, zone) == null) {
            uiState = uiState.copy(validationMessage = INVALID_WORKOUT_DATE)
            return
        }
        editDraft { copy(draftDate = date?.takeUnless { it == now.atZone(zone).toLocalDate() }) }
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
        if (uiState.draftBusy || changeBusy || editing != null) return false
        return when (action) {
            DraftReplacementAction.Reset -> uiState.draftReady || uiState.canDiscardUnreadableDraft
            DraftReplacementAction.Repeat -> uiState.draftReady && uiState.canRepeatLastWorkout
        }
    }

    private fun performDraftReplacement(action: DraftReplacementAction) {
        when (action) {
            DraftReplacementAction.Reset -> {
                pendingSave.clear()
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
        if (!uiState.draftReady || uiState.draftBusy || changeBusy || editing != null || uiState.pendingDraftReplacement != null) return
        val draft = currentDraft()
        val session = pendingSave.prepare(draft) { message ->
            uiState = uiState.copy(validationMessage = message)
        } ?: return
        uiState = uiState.copy(draftBusy = true, draftStorageError = null, validationMessage = null)
        strengthSnapshotGate.beginWorkoutSave()
        reloadStrengthHistory()
        draftCommands.trySend(DraftCommand.Save(session, draft))
    }

    private fun editDraft(update: SimpleJimUiState.() -> SimpleJimUiState) {
        if (!uiState.draftReady || uiState.draftBusy || changeBusy || editing != null || uiState.pendingDraftReplacement != null) return
        val previous = currentDraft()
        uiState = uiState.update().copy(validationMessage = null)
        val next = currentDraft()
        if (next != previous) {
            pendingSave.clear()
            persistDraft(next)
        }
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
        fun factory(application: Application): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SimpleJimViewModel(application) as T
            }
        }
    }
}
