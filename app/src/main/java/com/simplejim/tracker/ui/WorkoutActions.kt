package com.simplejim.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.R
import com.simplejim.tracker.SavedWorkoutEditor
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.WorkoutAction

@Composable
internal fun WorkoutOptions(label: String, cardio: Boolean = false, onAction: (WorkoutAction) -> Unit) {
    val options = if (cardio) R.string.cardio_actions else R.string.workout_actions
    val edit = if (cardio) R.string.cardio_edit else R.string.workout_edit
    val delete = if (cardio) R.string.cardio_delete else R.string.workout_delete
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, stringResource(options, label))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(edit)) },
                onClick = { expanded = false; onAction(WorkoutAction.Edit) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(delete), color = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; onAction(WorkoutAction.Delete) },
            )
        }
    }
}

@Composable
internal fun EditWorkoutHeader(editor: SavedWorkoutEditor, cancel: () -> Unit) {
    var discard by rememberSaveable(editor.original.sessionId) { mutableStateOf(false) }
    fun leave() {
        if (editor.changed) discard = true else cancel()
    }
    BackHandler { leave() }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.workout_edit), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = ::leave, enabled = !editor.state.draftBusy) { Text(stringResource(R.string.workout_cancel)) }
    }
    if (discard) DiscardChangesDialog(cancel) { discard = false }
}

@Composable
internal fun DiscardChangesDialog(discard: () -> Unit, keepEditing: () -> Unit) {
    AlertDialog(
        onDismissRequest = keepEditing,
        title = { Text(stringResource(R.string.workout_discard_title)) },
        text = { Text(stringResource(R.string.workout_discard_body)) },
        confirmButton = { TextButton(onClick = discard) { Text(stringResource(R.string.workout_discard)) } },
        dismissButton = { TextButton(onClick = keepEditing) { Text(stringResource(R.string.workout_keep_editing)) } },
    )
}

@Composable
internal fun WorkoutChangeDialogs(model: SimpleJimViewModel, refreshReviews: () -> Unit) {
    val error = model.changeError
    val target = model.deleting
    when {
        model.changeBusy -> AlertDialog(
            onDismissRequest = {},
            text = { Text(stringResource(R.string.workout_working)) },
            confirmButton = {},
        )
        error != null -> AlertDialog(
            onDismissRequest = model::dismissChangeError,
            text = { Text(stringResource(error)) },
            confirmButton = {
                if (error == R.string.workout_refresh_error) {
                    TextButton(onClick = model::retryHistory) { Text(stringResource(R.string.workout_retry)) }
                } else {
                    TextButton(onClick = model::dismissChangeError) { Text(stringResource(R.string.workout_dismiss)) }
                }
            },
        )
        target != null -> {
            val date = formatWorkoutTime(target.savedAt, target.performedAt, target.zoneId)
            val summary = listOfNotNull(date, target.draft.exercises.firstOrNull()?.name?.take(48))
                .joinToString(" · ")
            AlertDialog(
                onDismissRequest = model::cancelChange,
                title = { Text(stringResource(R.string.workout_delete_title)) },
                text = {
                    Text(
                        stringResource(R.string.workout_delete_prompt, summary),
                        Modifier.verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { model.confirmDelete(refreshReviews) }) {
                        Text(stringResource(R.string.workout_delete_confirm), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = model::cancelChange) { Text(stringResource(R.string.workout_cancel)) }
                },
            )
        }
    }
}

@Composable
internal fun UndoBar(message: String, undo: () -> Unit, dismiss: () -> Unit, enabled: Boolean = true) {
    Snackbar(
        modifier = Modifier.padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        action = {
            TextButton(onClick = undo, enabled = enabled) {
                Text(stringResource(R.string.workout_undo), color = MaterialTheme.colorScheme.inversePrimary)
            }
        },
        dismissAction = {
            IconButton(onClick = dismiss) { Icon(Icons.Default.Close, stringResource(R.string.workout_dismiss)) }
        },
    ) {
        Text(message)
    }
}
