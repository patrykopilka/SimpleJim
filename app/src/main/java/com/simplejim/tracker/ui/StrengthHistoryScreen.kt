package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.StrengthHistoryState
import com.simplejim.tracker.strength.StrengthSessionRow
import com.simplejim.tracker.strength.estimateLabel
import com.simplejim.tracker.strength.exerciseDisplayName
import com.simplejim.tracker.strength.setSummary
import com.simplejim.tracker.strength.sourceSetLabel
import com.simplejim.tracker.strength.strengthDateTime
import com.simplejim.tracker.strength.strengthSessionRows

@Composable
internal fun StrengthHistoryScreen(
    modifier: Modifier,
    state: StrengthHistoryState,
    onSelectExercise: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onOpenWorkout: ((ChartWorkout) -> Unit)? = null,
) {
    val selected = state.selectedKey?.let(state.exercises::get)
    var newestFirst by rememberSaveable(state.selectedKey) { mutableStateOf(true) }
    var showRecords by rememberSaveable(state.selectedKey) { mutableStateOf(false) }
    val pickerScroll = rememberLazyListState()
    val scroll = if (selected == null) pickerScroll else key(state.selectedKey) { rememberLazyListState() }
    LazyColumn(
        state = scroll,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TextButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
                Text(if (state.backToExercises) "Back to exercises" else "Back to workout history")
            }
            Text(
                selected?.let(::exerciseDisplayName) ?: "Strength history",
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() },
            )
        }
        when {
            state.isLoading -> item { StrengthStatus("Loading saved strength sets…") }
            state.failedToLoad -> item {
                StrengthStatus("Strength history could not be loaded. Your saved workouts were not changed.")
                OutlinedButton(onClick = onRetry) { Text("Try again") }
            }
            state.exercises.isEmpty() -> item {
                Text("No complete saved strength sets to show. Drafts and unreadable sets do not appear here.")
            }
            selected == null -> {
                item { Text("Choose an exercise to see your records and progress over time.") }
                items(state.exercises.keys.sorted(), key = { it }) { key ->
                    OutlinedButton(onClick = { onSelectExercise(key) }, modifier = Modifier.fillMaxWidth()) {
                        ChartIcon()
                        Text(exerciseDisplayName(state.exercises.getValue(key)), Modifier.weight(1f).padding(horizontal = 12.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }
            else -> {
                item { StrengthChartBrowser(selected, onOpenWorkout) }
                if (selected.heaviestActual.load.value > 0) {
                    item {
                        OutlinedButton(
                            onClick = { showRecords = !showRecords },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Records by rep count", Modifier.weight(1f))
                            Icon(if (showRecords) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                if (showRecords) "Collapse" else "Expand")
                        }
                    }
                    if (showRecords) {
                        item {
                            Text("Your heaviest set for each rep count. A logged single is not necessarily a tested max.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        items(selected.recordsByReps.values.toList(), key = { "record-${it.reps}" }) { record ->
                            Text(sourceSetLabel(record), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            StrengthHeading("Sessions")
                            Text(if (newestFirst) "Newest first" else "Oldest first",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (selected.sessions.size > 1) {
                            TextButton(onClick = { newestFirst = !newestFirst }) {
                                Text(if (newestFirst) "Show oldest first" else "Show newest first")
                            }
                        }
                    }
                    if (selected.sessions.any { it.bestEstimate != null }) {
                        Text(
                            "Estimated 1RM uses the Epley formula for weighted sets of 2–10 reps. It may differ from your actual max.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(strengthSessionRows(selected, newestFirst), key = { "${it.point.sessionId}:${it.point.performedAt}" }) { row ->
                    StrengthSessionItem(row)
                }
            }
        }
    }
}

@Composable
private fun StrengthStatus(label: String) {
    Text(label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun StrengthHeading(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun StrengthSessionItem(row: StrengthSessionRow) {
    val point = row.point
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StrengthHeading("Session ${row.ordinal} · ${strengthDateTime(point.performedAt, sessionId = point.sessionId)}")
            if (point.heaviestActual.load.value == 0.0) {
                Text("Most reps: ${setSummary(point.mostReps)}")
                return@Column
            }
            Text("Observed heaviest: ${setSummary(point.heaviestActual)}")
            if (point.mostReps != point.heaviestActual) Text("Most reps: ${setSummary(point.mostReps)}")
            point.heaviestSingle?.let { Text("Logged single: ${setSummary(it)}") }
            val estimate = point.bestEstimate
            if (estimate == null) {
                Text("Estimated 1RM: no qualifying set")
            } else {
                Text("Estimated 1RM: ${estimateLabel(estimate)}")
                Text("Estimate from: ${setSummary(estimate.sourceSet)}")
            }
        }
    }
}
