package com.simplejim.tracker.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.data.SpreadsheetExporter
import com.simplejim.tracker.data.SpreadsheetResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal sealed interface ExportState {
    data object Closed : ExportState
    data object Ready : ExportState
    data object Choosing : ExportState
    data object Writing : ExportState
    data object Cancelled : ExportState
    data object PickerFailed : ExportState
    data object Failed : ExportState
    data class Saved(val result: SpreadsheetResult) : ExportState
}

/** Keep one in-flight picker or write through rotation. Never retain the folder for another export. */
internal class SpreadsheetExportViewModel(
    application: Application,
    private val export: suspend (Uri) -> SpreadsheetResult,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, SpreadsheetExporter(application)::export)

    var state by mutableStateOf<ExportState>(ExportState.Closed)
        private set
    val visible get() = state != ExportState.Closed
    val busy get() = state == ExportState.Choosing || state == ExportState.Writing

    fun show() {
        if (!visible) state = ExportState.Ready
    }

    fun close() {
        if (!busy) state = ExportState.Closed
    }

    fun choose(launch: () -> Unit) {
        if (!visible || busy) return
        state = ExportState.Choosing
        try {
            launch()
        } catch (_: Exception) {
            state = ExportState.PickerFailed
        }
    }

    fun selected(tree: Uri?, available: Boolean) {
        if (state != ExportState.Choosing) return
        if (tree == null || !available) {
            state = ExportState.Cancelled
            return
        }
        state = ExportState.Writing
        viewModelScope.launch {
            state = try {
                ExportState.Saved(export(tree))
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                ExportState.Failed
            }
        }
    }
}
