package com.simplejim.tracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.ChartWorkout
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

@Composable
internal fun ProgressButton(exercise: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.semantics { contentDescription = "View $exercise chart" }) {
        ChartIcon()
        Text("Chart", Modifier.padding(start = 6.dp))
    }
}

@Composable
internal fun ChartIcon() {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(19.dp)) {
        val points = listOf(.06f to .78f, .37f to .42f, .61f to .61f, .94f to .18f)
            .map { (x, y) -> Offset(x * size.width, y * size.height) }
        points.zipWithNext { a, b -> drawLine(ink, a, b, 2.dp.toPx(), StrokeCap.Round) }
        points.forEach { drawCircle(ink, 1.8.dp.toPx(), it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgressChart(metrics: List<ProgressMetric>, onOpenWorkout: ((ChartWorkout) -> Unit)?) {
    var selected by rememberSaveable(metrics) { mutableIntStateOf(0) }
    val metric = metrics.getOrElse(selected) { metrics.first() }
    val count = metric.points.size
    val lastPage = lastProgressPage(count)
    var page by rememberSaveable(count) { mutableStateOf<Int?>(0) }
    val window = remember(count, page) { ProgressWindow(count, page?.coerceIn(0, lastPage)) }
    val indices = window.indices
    var cursor by rememberSaveable(metric) { mutableStateOf<Int?>(null) }
    fun openPage(index: Int?) {
        page = index
        cursor = null
    }
    val lastMeasurement = remember(metric, window) { indices.lastOrNull { metric.points[it].value != null } }
    val current = cursor?.takeIf { it in indices } ?: lastMeasurement ?: indices.last
    val point = metric.points[current]
    val date = remember(rememberClockRevision()) { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    fun dateAt(index: Int) = metric.points[index].workout.localDate?.display()
        ?: date.format(Date(metric.points[index].timestamp))
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (metrics.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                metrics.forEachIndexed { i, item ->
                    FilterChip(
                        selected = item == metric, onClick = { selected = i }, label = { Text(item.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.secondary, selectedLabelColor = colors.onSecondary,
                        ),
                    )
                }
            }
        }
        Surface(
            shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant),
            color = colors.surface, modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                val record = metric.recordIndex
                val selectedLabel = when (current) {
                    metric.latestIndex -> "Latest"
                    else -> "Session ${current + 1}"
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stack = count == 1 || maxWidth < 256.dp * LocalDensity.current.fontScale
                    val width = if (stack) maxWidth else (maxWidth - 14.dp) / 2
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChartStat(
                            title = "Personal record",
                            value = metric.display(checkNotNull(metric.points[record].value)),
                            date = dateAt(record), record = true,
                            modifier = Modifier.width(width).clickable(onClickLabel = "Show record session") {
                                if (record !in indices) page = null
                                cursor = record
                            },
                        )
                        if (count > 1) {
                            // When the selected value is the record, compare it with the first result.
                            val change = if (current == record && record != metric.firstIndex) {
                                checkNotNull(point.value) - checkNotNull(metric.points[metric.firstIndex].value)
                            } else null
                            ChartStat(
                                title = if (change == null) selectedLabel else "Change",
                                value = if (change == null) point.value?.let(metric::display) ?: "—"
                                    else (if (change > 0) "+" else "−") + metric.display(abs(change)),
                                date = if (change == null) dateAt(current) else "Since ${dateAt(metric.firstIndex)}",
                                record = false,
                                modifier = Modifier.width(width).semantics(mergeDescendants = true) {
                                    liveRegion = LiveRegionMode.Polite
                                },
                            )
                        }
                    }
                }
                if (lastMeasurement == null) {
                    Text("No qualifying sets in these sessions.", Modifier.padding(vertical = 24.dp))
                } else {
                    ProgressLine(metric, window, current, onOpenWorkout?.let { open ->
                        { index -> open(metric.points[index].workout) }
                    }) { cursor = it }
                }
                val start = dateAt(indices.first)
                val end = dateAt(indices.last)
                if (start != end) {
                    Row(
                        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$start – $end" },
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(start, style = type.labelSmall, color = colors.onSurfaceVariant)
                        Text(end, style = type.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (count > 1) {
                        IconButton({ cursor = current - 1 }, enabled = current > indices.first) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous session")
                        }
                    }
                    val open = if (onOpenWorkout == null) Modifier else Modifier.clickable(
                        role = Role.Button, onClickLabel = "Open workout on ${dateAt(current)}",
                    ) { onOpenWorkout(point.workout) }
                    Column(
                        Modifier.weight(1f).then(open).heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "Session ${current + 1} of $count", style = type.labelMedium,
                            color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                        )
                        Text(point.detail, style = type.titleSmall, textAlign = TextAlign.Center)
                        if (onOpenWorkout != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(vertical = 4.dp),
                            ) {
                                Icon(Icons.Outlined.DateRange, null, Modifier.size(16.dp), tint = colors.primary)
                                Text("View in calendar", style = type.labelLarge, color = colors.primary)
                            }
                        }
                    }
                    if (count > 1) {
                        IconButton({ cursor = current + 1 }, enabled = current < indices.last) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next session")
                        }
                    }
                }
                if (lastPage > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val index = page ?: 0
                        TextButton({ openPage(index + 1) }, enabled = page != null && index < lastPage) { Text("Older") }
                        TextButton({ openPage(if (page == null) 0 else null) }) {
                            Text(if (page == null) "Recent" else "All")
                        }
                        TextButton({ openPage(index - 1) }, enabled = index > 0) { Text("Newer") }
                    }
                    Text(
                        "Sessions ${indices.first + 1} to ${indices.last + 1} of $count",
                        style = type.labelMedium, color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        val hint = if (onOpenWorkout != null && lastMeasurement != null) "Tap a point to open its workout." else ""
        Text(
            if (hint.isEmpty()) metric.description else "${metric.description.trimEnd('.')}. $hint",
            style = type.bodySmall, color = colors.onSurfaceVariant,
        )
        if (count == 1) Text("Log another session to see your trend.", style = type.bodySmall)
    }
}

@Composable
private fun ChartStat(title: String, value: String, date: String, record: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val color = if (record) colors.secondary else colors.onSurface
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (record) Icon(Icons.Filled.Star, null, Modifier.size(16.dp), tint = color)
            Text(title, color = color, style = type.labelLarge)
        }
        Text(value, style = type.headlineMedium, color = color, fontWeight = FontWeight.Bold)
        Text(date, style = type.bodySmall, color = colors.onSurfaceVariant)
    }
}
