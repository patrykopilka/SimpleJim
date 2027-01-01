package com.simplejim.tracker.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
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
import com.simplejim.tracker.data.SpreadsheetResult

@Composable
internal fun SpreadsheetExportScreen(model: SpreadsheetExportViewModel, ready: Boolean, idle: Boolean) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        model.selected(it, ready && idle)
    }
    val state = model.state
    Dialog(
        onDismissRequest = model::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.export_title),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = model::close, enabled = !model.busy) {
                        Text(stringResource(R.string.backup_close))
                    }
                }
                val scroll = key(state) { rememberScrollState() }
                Column(
                    Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val notice = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    when (state) {
                        is ExportState.Saved -> ExportSummary(state.result, notice)
                        ExportState.Writing -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(stringResource(R.string.export_writing), notice)
                        }
                        else -> {
                            val problem = when {
                                !ready -> R.string.export_need_recovery
                                !idle -> R.string.backup_need_idle
                                state == ExportState.PickerFailed -> R.string.export_picker_failed
                                state == ExportState.Failed -> R.string.export_failed
                                else -> null
                            }
                            if (problem != null) {
                                Text(stringResource(problem), notice, color = MaterialTheme.colorScheme.error)
                            } else if (state == ExportState.Cancelled) {
                                Text(stringResource(R.string.export_cancelled), notice)
                            }
                            Text(stringResource(R.string.export_contents))
                            Text(stringResource(R.string.export_exclusions))
                            Text(stringResource(R.string.export_privacy), style = MaterialTheme.typography.titleMedium)
                            Button(
                                enabled = ready && idle && !model.busy,
                                onClick = { model.choose { picker.launch(null) } },
                            ) {
                                Text(stringResource(R.string.export_choose))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportSummary(result: SpreadsheetResult, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.export_saved, result.folder),
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(stringResource(R.string.export_rows, result.sets, result.cardio, result.bodyweight))
    if (result.incompleteWorkouts > 0 || result.incompleteCardio > 0) {
        Text(
            stringResource(R.string.export_incomplete, result.incompleteWorkouts, result.incompleteCardio),
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (result.invalidWeight) {
        Text(stringResource(R.string.export_invalid_weight), color = MaterialTheme.colorScheme.error)
    }
}
