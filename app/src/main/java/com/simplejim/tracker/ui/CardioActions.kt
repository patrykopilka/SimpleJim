package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.R
import com.simplejim.tracker.cardio.CardioChangeError
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.cardio.SavedCardioEditor
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CardioChangeDialogs(model: CardioViewModel, ready: Boolean, refreshReviews: () -> Unit) {
    model.editing?.let { editor ->
        EditCardioDialog(editor, model, ready) { model.saveChanges(refreshReviews) }
    }
    val error = model.changeError
    val target = model.deleting
    when {
        model.changeBusy -> AlertDialog(
            onDismissRequest = {},
            text = { Text(stringResource(R.string.workout_working)) },
            confirmButton = {},
        )
        error != null -> {
            val message = when (error) {
                CardioChangeError.Conflict -> R.string.cardio_conflict
                CardioChangeError.Failed -> R.string.workout_change_error
                CardioChangeError.Refresh -> R.string.cardio_refresh_error
            }
            AlertDialog(
                onDismissRequest = model::dismissChangeError,
                text = { Text(stringResource(message)) },
                confirmButton = {
                    if (error == CardioChangeError.Refresh) {
                        TextButton(onClick = model::refresh) { Text(stringResource(R.string.workout_retry)) }
                    } else {
                        TextButton(onClick = model::dismissChangeError) { Text(stringResource(R.string.workout_dismiss)) }
                    }
                },
            )
        }
        target != null -> {
            val kind = CardioKind.entries.firstOrNull { it.name == target.kind }
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).inZone(target.zoneId)
            val summary = listOfNotNull(
                kind?.label(), date.format(Date(target.recordedAt)),
                target.durationSeconds.takeIf { it > 0 }?.let(::clock), cardioDetails(target, kind),
            ).joinToString(" · ")
            AlertDialog(
                onDismissRequest = model::cancelChange,
                title = { Text(stringResource(R.string.cardio_delete_title)) },
                text = {
                    Text(
                        stringResource(R.string.cardio_delete_prompt, summary),
                        Modifier.verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { model.confirmDelete(refreshReviews) }, enabled = ready) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditCardioDialog(
    editor: SavedCardioEditor,
    model: CardioViewModel,
    ready: Boolean,
    save: () -> Unit,
) {
    var discard by rememberSaveable { mutableStateOf(false) }
    fun leave() {
        if (model.changeBusy) return
        if (editor.changed) discard = true else model.cancelChange()
    }
    Dialog(
        onDismissRequest = ::leave,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            Modifier.systemBarsPadding().imePadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            val state = editor.state
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.cardio_edit_title, state.kind.label().lowercase()),
                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                )
                if (editor.incomplete) {
                    Text(stringResource(R.string.workout_edit_incomplete), color = MaterialTheme.colorScheme.error)
                }
                WorkoutDateField(editor.date, model::changeDate, ready, today = editor.today)
                CardioFields(state, model::editSaved)
                if (state.kind == CardioKind.OUTDOOR_RUN || state.kind == CardioKind.TREADMILL) {
                    Text(
                        stringResource(R.string.cardio_edit_run_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.issues.isNotEmpty()) {
                    Text(
                        stringResource(R.string.cardio_edit_issues), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = ::leave, enabled = !model.changeBusy) { Text(stringResource(R.string.workout_cancel)) }
                    Button(onClick = save, enabled = ready && editor.changed) { Text(stringResource(R.string.workout_save_changes)) }
                }
            }
        }
    }
    if (discard) DiscardChangesDialog(model::cancelChange) { discard = false }
}
