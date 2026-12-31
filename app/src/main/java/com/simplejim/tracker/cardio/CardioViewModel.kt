package com.simplejim.tracker.cardio

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.data.CardioDao
import com.simplejim.tracker.data.CardioEdit
import com.simplejim.tracker.data.CardioUndo
import com.simplejim.tracker.data.WorkoutRevisionConflict
import com.simplejim.tracker.data.cardioDao
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class CardioState(
    val kind: CardioKind = CardioKind.TREADMILL,
    val fieldValues: Map<CardioKind, CardioDraft> = emptyMap(),
    val issues: List<CardioValidationIssue> = emptyList(),
    val entries: List<CardioEntry> = emptyList(),
    val saving: Boolean = false,
    val message: String? = null,
    val historyUnavailable: Boolean = false,
    val historyReady: Boolean = false,
) {
    val draft: CardioDraft get() = fieldValues[kind] ?: CardioDraft()
}

internal class CardioViewModel(
    application: Application,
    daoProvider: () -> CardioDao,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, { cardioDao(application) })

    private val dao by lazy(daoProvider)
    var state by mutableStateOf(CardioState())
        private set

    // Each form owns its retry ID until the normalized input changes or the save succeeds.
    private val pendingEntries = mutableMapOf<CardioKind, CardioEntry>()
    private var historyRequest = 0L

    var editing by mutableStateOf<SavedCardioEditor?>(null)
        private set
    private var pendingDelete by mutableStateOf<CardioEdit?>(null)
    val deleting get() = pendingDelete?.entry
    var changeBusy by mutableStateOf(false)
        private set
    var changeError by mutableStateOf<CardioChangeError?>(null)
        private set
    var undo by mutableStateOf<CardioUndo?>(null)
        private set
    var focusEntry by mutableStateOf<CardioEntry?>(null)
        private set
    private var pendingFocusId: String? = null

    fun select(kind: CardioKind) {
        if (state.saving || state.kind == kind) return
        state = state.copy(kind = kind, issues = emptyList(), message = null)
    }

    fun edit(change: (CardioDraft) -> CardioDraft) {
        if (state.saving) return
        state = state.copy(
            fieldValues = state.fieldValues + (state.kind to change(state.draft)),
            issues = emptyList(),
            message = null,
        )
    }

    fun refresh() {
        viewModelScope.launch { loadEntries() }
    }

    suspend fun reloadAfterReview(entry: CardioEntry, committed: Boolean) {
        // A committed review invalidates the old Undo even if the history read fails.
        val token = undo
        if (committed && token?.id == entry.id && token.revision <= entry.revision) dismissUndo()
        loadEntries()
    }

    fun beginChange(entry: CardioEntry, delete: Boolean) {
        if (editing != null || pendingDelete != null) return
        change {
            val current = dao.openEdit(entry.id)
            if (current.entry != entry) throw WorkoutRevisionConflict()
            if (delete) pendingDelete = current else editing = SavedCardioEditor(current)
        }
    }

    fun editSaved(change: (CardioDraft) -> CardioDraft) {
        if (changeBusy) return
        val editor = editing ?: return
        editing = editor.copy(draft = change(editor.draft), issues = emptyList())
    }

    fun changeDate(date: LocalDate?) {
        if (changeBusy) return
        val editor = editing ?: return
        editing = editor.copy(date = date ?: editor.today)
    }

    fun cancelChange() {
        if (changeBusy) return
        editing = null
        pendingDelete = null
    }

    fun dismissUndo() { undo = null }
    fun dismissChangeError() { changeError = null }
    fun entryFocused() { focusEntry = null }

    fun saveChanges(refreshReviews: () -> Unit) {
        val editor = editing ?: return
        if (!editor.changed || changeBusy) return
        val old = editor.original.entry
        when (val parsed = editor.draft.toCardioEntry(editor.kind)) {
            is CardioInputResult.Invalid -> editing = editor.copy(issues = parsed.issues)
            is CardioInputResult.Valid -> {
                val next = parsed.entry.copy(
                    id = old.id, recordedAt = old.recordedAt, localDate = editor.date, zoneId = old.zoneId,
                    hasTime = old.hasTime,
                )
                commit(old.id, refreshReviews) { dao.saveEdit(editor.original, next) }
            }
        }
    }

    fun confirmDelete(refreshReviews: () -> Unit) {
        val target = pendingDelete ?: return
        commit(null, refreshReviews) { dao.delete(target) }
    }

    fun undoChange(refreshReviews: () -> Unit) {
        val token = undo ?: return
        commit(token.id, refreshReviews) {
            dao.undo(token)
            null
        }
    }

    private fun commit(focus: String?, refreshReviews: () -> Unit, write: suspend () -> CardioUndo?) {
        change(refreshReviews) {
            undo = write()
            // From here on only reads can be retried. Keep the receipt if refresh fails.
            editing = null
            pendingDelete = null
            pendingFocusId = focus
            state = state.copy(historyReady = false)
            refreshReviews()
            if (!loadEntries()) changeError = CardioChangeError.Refresh
        }
    }

    private fun change(refreshReviews: () -> Unit = {}, action: suspend () -> Unit) {
        if (changeBusy || state.saving || !state.historyReady) return
        changeBusy = true
        changeError = null
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: WorkoutRevisionConflict) {
                editing = null
                pendingDelete = null
                undo = null
                refreshReviews()
                changeError = if (loadEntries()) CardioChangeError.Conflict else CardioChangeError.Refresh
            } catch (_: Exception) {
                changeError = CardioChangeError.Failed
            } finally {
                changeBusy = false
            }
        }
    }

    fun save() {
        if (state.saving || changeBusy || editing != null || pendingDelete != null) return
        val kind = state.kind
        val draft = state.draft
        val entry = when (val parsed = draft.toCardioEntry(kind)) {
            is CardioInputResult.Invalid -> return showIssues(parsed.issues)
            is CardioInputResult.Valid -> parsed.entry
        }
        val pending = pendingEntries[kind]?.takeIf {
            it.copy(id = "", recordedAt = 0, localDate = null, zoneId = null) == entry
        } ?: ZonedDateTime.now().let { tap ->
            entry.copy(
                id = UUID.randomUUID().toString(),
                recordedAt = tap.toInstant().toEpochMilli(),
                localDate = tap.toLocalDate(),
                zoneId = tap.zone.id,
            )
        }
        pendingEntries[kind] = pending
        state = state.copy(saving = true, issues = emptyList(), message = null)
        viewModelScope.launch {
            try {
                if (dao.insert(pending) == -1L) {
                    // Reviews advance the revision without changing any field of the original save.
                    check(dao.entry(pending.id)?.copy(revision = pending.revision) == pending)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                state = state.copy(saving = false, message = "Could not save cardio. Your entries are still here.")
                return@launch
            }
            pendingEntries.remove(kind)
            state = state.copy(fieldValues = state.fieldValues - kind, saving = false, message = "Cardio saved.")
            loadEntries()
        }
    }

    private fun showIssues(issues: List<CardioValidationIssue>) {
        state = state.copy(issues = issues, message = null)
    }

    // Recovery must not unlock edits using a partial or superseded history.
    suspend fun reloadRecoveredHistory() {
        check(loadEntries()) { "Could not reload recovered cardio" }
    }

    private suspend fun loadEntries(): Boolean {
        val request = ++historyRequest
        try {
            val entries = dao.entries()
            if (request == historyRequest) {
                // After a failed review or a conflict, only discard an Undo that has gone stale.
                undo?.let { token ->
                    val expected = token.revision.takeUnless { token.deletion }
                    if (entries.firstOrNull { it.id == token.id }?.revision != expected) dismissUndo()
                }
                state = state.copy(entries = entries, historyUnavailable = false, historyReady = true)
                if (changeError == CardioChangeError.Refresh) changeError = null
                pendingFocusId?.let { key ->
                    focusEntry = entries.firstOrNull { it.id == key }
                    pendingFocusId = null
                }
                return true
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (request == historyRequest) {
                state = state.copy(entries = emptyList(), historyUnavailable = true, historyReady = false)
            }
        }
        return false
    }
}
