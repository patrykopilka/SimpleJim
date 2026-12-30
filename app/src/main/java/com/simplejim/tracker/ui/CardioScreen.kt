package com.simplejim.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.WorkoutAction
import com.simplejim.tracker.cardio.CardioDraft
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioError
import com.simplejim.tracker.cardio.CardioField
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioState
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.cardio.DisplayedDistance
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.cardio.StairMachineEntry
import com.simplejim.tracker.cardio.canChart
import com.simplejim.tracker.cardio.paceForHistory
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardioScreen(
    modifier: Modifier,
    viewModel: CardioViewModel,
    onOpenWorkout: ((ChartWorkout) -> Unit)? = null,
    onChange: ((CardioEntry, WorkoutAction) -> Unit)? = null,
    undoBar: @Composable () -> Unit = {},
) {
    val state = viewModel.state
    val enabled = !state.saving
    LaunchedEffect(viewModel) { viewModel.refresh() }

    val scroll = rememberLazyListState()
    var chartKind by rememberSaveable { mutableStateOf<CardioKind?>(null) }
    val selected = chartKind
    if (selected != null) {
        CardioChartScreen(modifier, state, selected, "Back to cardio history", viewModel::refresh, onOpenWorkout) {
            chartKind = null
        }
        return
    }

    val focus = viewModel.focusEntry
    if (focus != null) {
        LaunchedEffect(focus) {
            val index = state.entries.indexOfFirst { it.id == focus.id }
            // Activity picker, measurements, Save and the history heading precede the cards.
            if (index >= 0) scroll.scrollToItem(index + 4)
            viewModel.entryFocused()
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Log cardio", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(
                "Only saved cardio entries survive closing the app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardioKind.entries.forEach { kind ->
                    FilterChip(
                        selected = state.kind == kind,
                        onClick = { viewModel.select(kind) },
                        label = { Text(kind.label()) },
                        enabled = enabled,
                    )
                }
            }
        }
        item { CardioFields(state, viewModel::edit) }
        item {
            Button(onClick = viewModel::save, enabled = enabled) { Text(if (enabled) "Save cardio" else "Saving cardio…") }
            state.message?.let { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
        item {
            Text("Cardio history", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (state.historyUnavailable) {
                Text("Could not load cardio history.")
                TextButton(onClick = viewModel::refresh) { Text("Retry history") }
            } else if (state.entries.isEmpty()) {
                Text("No cardio recorded yet.")
            }
        }
        items(state.entries, key = { it.id }) { entry ->
            CardioHistoryRecord(entry, onChange = onChange) { chartKind = it }
        }
    }
    undoBar()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardioFields(state: CardioState, edit: ((CardioDraft) -> CardioDraft) -> Unit) {
    val draft = state.draft
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardioFieldInput(state, CardioField.DURATION, "Duration", draft.duration, KeyboardType.Text, "mm:ss or hh:mm:ss") {
            edit { draft -> draft.copy(duration = it) }
        }
        if (state.kind == CardioKind.STAIRS) {
            CardioFieldInput(state, CardioField.FLOORS, "Floors", draft.floors, KeyboardType.Decimal) {
                edit { draft -> draft.copy(floors = it) }
            }
            CardioFieldInput(state, CardioField.LEVEL, "Displayed level (optional)", draft.level, KeyboardType.Decimal) {
                edit { draft -> draft.copy(level = it) }
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DistanceUnit.entries.forEach { unit ->
                    FilterChip(
                        selected = draft.unit == unit,
                        onClick = { edit { it.copy(unit = unit) } },
                        label = { Text(unit.shortLabel()) },
                        enabled = !state.saving,
                    )
                }
            }
            CardioFieldInput(state, CardioField.DISTANCE, "Distance (${draft.unit.shortLabel()})", draft.distance, KeyboardType.Decimal) {
                edit { draft -> draft.copy(distance = it) }
            }
            if (state.kind == CardioKind.TREADMILL) {
                CardioFieldInput(
                    state, CardioField.INCLINE, "Incline (%) (optional)", draft.incline, KeyboardType.Text,
                    "Use a steady grade only. Leave blank if it changed.",
                ) {
                    edit { draft -> draft.copy(incline = it) }
                }
            }
        }
    }
}

@Composable
private fun CardioFieldInput(
    state: CardioState,
    field: CardioField,
    label: String,
    value: String,
    keyboard: KeyboardType,
    hint: String? = null,
    edit: (String) -> Unit,
) {
    val error = state.issues.firstOrNull { it.field == field }?.error
    val helper = when (error) {
        CardioError.REQUIRED -> "Enter a value."
        CardioError.INVALID_FORMAT -> if (field == CardioField.DURATION) "Use mm:ss or hh:mm:ss." else "Use a number, up to three decimal places."
        CardioError.OUT_OF_RANGE -> when (field) {
            CardioField.DURATION -> "Use a positive duration; seconds and clock minutes must be below 60."
            CardioField.LEVEL -> "Level cannot be negative."
            else -> "Enter a value greater than zero."
        }
        null -> hint
    }
    OutlinedTextField(
        value = value,
        onValueChange = edit,
        label = { Text(label) },
        supportingText = if (helper == null) null else { { Text(helper) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = !state.saving,
        isError = error != null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
internal fun CardioChartScreen(
    modifier: Modifier,
    state: CardioState,
    selected: CardioKind,
    backLabel: String,
    onRetry: (() -> Unit)?,
    onOpenWorkout: ((ChartWorkout) -> Unit)?,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text(backLabel) }
        Text(selected.label(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        when {
            state.historyUnavailable -> {
                Text("Could not load cardio history.")
                if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry history") }
            }
            !state.historyReady -> Text("Loading cardio history…")
            else -> {
                val metrics = remember(state.entries, selected) { cardioProgressMetrics(state.entries, selected) }
                if (metrics.isEmpty()) Text("No saved sessions to chart.") else ProgressChart(metrics, onOpenWorkout)
            }
        }
    }
}

@Composable
internal fun CardioHistoryRecord(
    entry: CardioEntry,
    inCalendar: Boolean = false,
    highlighted: Boolean = false,
    onChange: ((CardioEntry, WorkoutAction) -> Unit)? = null,
    onChart: (CardioKind) -> Unit,
) {
    val kind = CardioKind.entries.firstOrNull { it.name == entry.kind }
    val details = cardioDetails(entry, kind)
    Card(
        Modifier.fillMaxWidth().testTag("cardio-${entry.id}"),
        border = if (highlighted) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(if (inCalendar) 16.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (highlighted) SelectedWorkoutLabel()
            val title = kind?.label() ?: "Cardio"
            val time = Date(entry.recordedAt)
            val whenSaved = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).inZone(entry.zoneId).format(time)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (details == null) title else "$title · ${clock(entry.durationSeconds)}",
                    modifier = Modifier.weight(1f),
                    style = if (inCalendar) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                )
                if (kind != null && entry.canChart(kind)) ProgressButton(title) { onChart(kind) }
                if (kind != null && onChange != null) {
                    WorkoutOptions("$title · $whenSaved", cardio = true) { onChange(entry, it) }
                }
            }
            val summary = details ?: "Details unavailable. The saved entry is unchanged."
            if (inCalendar) {
                Text(summary, style = MaterialTheme.typography.bodyMedium)
                Text(DateFormat.getTimeInstance(DateFormat.SHORT).inZone(entry.zoneId).format(time), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(summary)
                Text(whenSaved)
            }
        }
    }
}

internal fun cardioDetails(entry: CardioEntry, kind: CardioKind?): String? {
    if (entry.detailsIncomplete || kind == null || entry.durationSeconds <= 0) return null
    return when (kind) {
        CardioKind.TREADMILL, CardioKind.OUTDOOR_RUN, CardioKind.OUTDOOR_WALK -> {
            val unit = DistanceUnit.entries.firstOrNull { it.name == entry.distanceUnit } ?: return null
            val amount = entry.distanceThousandths?.takeIf { it > 0 } ?: return null
            val distance = DisplayedDistance(amount, unit)
            val pace = entry.paceForHistory(distance) ?: return null
            listOf(
                "${decimal(distance.thousandths)} ${unit.shortLabel()}",
                "${clock(pace)}/${unit.shortLabel()} average",
                entry.inclineThousandths?.takeIf { kind == CardioKind.TREADMILL }?.let { "${decimal(it)}% incline" },
            )
        }
        CardioKind.STAIRS -> {
            val floors = entry.floorThousandths?.takeIf { it > 0 } ?: return null
            val stair = StairMachineEntry(entry.durationSeconds, floors, entry.levelThousandths)
            listOf(
                "${decimal(stair.floorThousandths)} floors",
                "${stair.averageFloorsPerMinute().toPlainString()} floors/min average",
                entry.levelThousandths?.let { "Level ${decimal(it)}" },
            )
        }
    }.filterNotNull().joinToString(" · ")
}

internal fun CardioKind.label() = when (this) {
    CardioKind.TREADMILL -> "Treadmill"
    CardioKind.STAIRS -> "Stair machine"
    CardioKind.OUTDOOR_RUN -> "Outdoor run"
    CardioKind.OUTDOOR_WALK -> "Outdoor walk"
}
internal fun DistanceUnit.shortLabel() = if (this == DistanceUnit.MILE) "mi" else "km"
internal fun decimal(value: Long) = BigDecimal.valueOf(value, 3).stripTrailingZeros().toPlainString()
internal fun clock(seconds: Long): String =
    if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
