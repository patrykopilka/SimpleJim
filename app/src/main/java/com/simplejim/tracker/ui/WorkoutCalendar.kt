package com.simplejim.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.WorkoutAction
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioState
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.motion.loadMotionCatalog
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.ui.theme.logBorder
import com.simplejim.tracker.ui.theme.logEdge
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun WorkoutCalendar(
    modifier: Modifier,
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    lastSaved: WorkoutSession?,
    cardio: CardioState,
    onRetryCardio: (() -> Unit)?,
    pendingWorkout: ChartWorkout?,
    onWorkoutOpened: () -> Unit,
    onChange: ((Long, WorkoutAction) -> Unit)?,
    undoBar: @Composable () -> Unit,
    onChart: (String) -> Unit,
    onBack: () -> Unit,
    onCardioChange: ((CardioEntry, WorkoutAction) -> Unit)? = null,
) {
    var chartKind by rememberSaveable { mutableStateOf<CardioKind?>(null) }
    val scroll = rememberScrollState()
    BackHandler(enabled = chartKind == null, onBack = onBack)
    val revision = rememberClockRevision()
    val zone = remember(revision) { ZoneId.systemDefault() }
    val today = remember(revision) { LocalDate.now(zone) }
    val current = YearMonth.from(today)
    var month by rememberSaveable {
        val start = calendarStart(lastSaved, history.firstOrNull(), cardio.entries.firstOrNull(), zone)
        mutableStateOf(YearMonth.from(start ?: today))
    }
    var selected by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var focus by rememberSaveable { mutableStateOf<ChartWorkout?>(null) }
    fun openWorkout(workout: ChartWorkout) {
        val date = workout.localDate ?: Instant.ofEpochMilli(workout.timestamp).atZone(zone).toLocalDate()
        month = YearMonth.from(date)
        selected = date
        focus = workout
        chartKind = null
    }
    // A chart can point outside the day restored by the History state holder.
    if (pendingWorkout != null) {
        LaunchedEffect(pendingWorkout) {
            openWorkout(pendingWorkout)
            onWorkoutOpened()
        }
    }
    val context = LocalContext.current.applicationContext
    // Retire the old cards immediately. A deleted or moved workout must not be actionable
    // while the new month grid and muscle groups are being calculated.
    val projection = remember(history, cardio.entries, zone, catalog) {
        mutableStateOf<Map<LocalDate, WorkoutDay>?>(null)
    }
    LaunchedEffect(projection) {
        if (!catalog.loading) {
            val motions = if (history.isEmpty()) null else loadMotionCatalog(context)
            projection.value = withContext(Dispatchers.Default) {
                workoutDays(history, zone, motions, catalog, cardio.entries)
            }
        }
    }
    val days = projection.value
    val chart = chartKind
    if (chart != null) {
        CardioChartScreen(modifier, cardio, chart, "Back to workout", onRetryCardio, ::openWorkout) { chartKind = null }
        return
    }
    val locale = LocalConfiguration.current.locales[0]
    val fullDate = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale) }
    Column(
        modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 12.dp).padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val panel = Modifier.widthIn(max = 560.dp).fillMaxWidth()
        Row(panel.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to workout history") }
            Text("Workout calendar", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (month != current) TextButton(onClick = { month = current }) { Text("Today") }
        }
        if (cardio.historyUnavailable) CardioLoadError(panel, onRetryCardio)
        Surface(panel.logEdge(), shape = MaterialTheme.shapes.medium, border = logBorder()) {
            if (days == null) {
                Text("Loading workouts…", Modifier.padding(16.dp))
            } else {
                MonthGrid(month, today, days, fullDate, onMonth = { month = it }, onDay = { selected = it })
            }
        }
    }
    val date = selected
    if (days != null && pendingWorkout == null && date != null) {
        key(date, focus) {
            WorkoutDayDialog(
                fullDate.format(date), days[date], focus, onChart, { chartKind = it }, onChange, onCardioChange, undoBar,
            ) {
                selected = null
                focus = null
            }
        }
    } else {
        undoBar()
    }
}

@Composable
internal fun CardioLoadError(modifier: Modifier, onRetry: (() -> Unit)?) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Could not refresh cardio history.", Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        )
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry cardio") }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    days: Map<LocalDate, WorkoutDay>,
    fullDate: DateTimeFormatter,
    onMonth: (YearMonth) -> Unit,
    onDay: (LocalDate) -> Unit,
) {
    val locale = fullDate.locale
    val latest = remember(days, today) { YearMonth.from(maxOf(today, days.keys.maxOrNull() ?: today)) }
    val dates = remember(month) { (1..month.lengthOfMonth()).map(month::atDay) }
    val active = dates.mapNotNull(days::get)
    val start = WeekFields.of(locale).firstDayOfWeek
    val leading = (dates.first().dayOfWeek.value - start.value + 7) % 7
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.padding(horizontal = 6.dp, vertical = 16.dp)) {
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                val label = month.format(DateTimeFormatter.ofPattern("LLLL uuuu", locale))
                Text(label, style = type.titleMedium)
                val count = active.sumOf { it.workoutCount }
                val summary = when {
                    count == 0 -> "No workouts this month"
                    count == 1 -> "1 workout"
                    active.size == 1 -> "$count workouts on 1 day"
                    else -> "$count workouts on ${active.size} days"
                }
                Text(summary, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            IconButton(onClick = { onMonth(month.minusMonths(1)) }, enabled = month > YearMonth.of(1970, 1)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month")
            }
            IconButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month < latest) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month")
            }
        }
        Row(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
            val style = if (LocalConfiguration.current.fontScale > 1.25f) TextStyle.NARROW else TextStyle.SHORT
            repeat(7) { offset ->
                Text(
                    start.plus(offset.toLong()).getDisplayName(style, locale),
                    Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1,
                    style = type.labelMedium, color = colors.onSurfaceVariant,
                )
            }
        }
        for (week in -leading until dates.size step 7) {
            Row {
                repeat(7) { offset ->
                    val date = dates.getOrNull(week + offset)
                    if (date == null) Spacer(Modifier.weight(1f))
                    else CalendarDay(Modifier.weight(1f), date, fullDate.format(date), today, days[date]) { onDay(date) }
                }
            }
        }
        if (active.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 14.dp))
            GroupKey(active.flatMap { it.groups }.distinct().sorted(), Modifier.padding(horizontal = 10.dp))
        }
    }
}

@Composable
private fun CalendarDay(
    modifier: Modifier,
    date: LocalDate,
    label: String,
    today: LocalDate,
    day: WorkoutDay?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val description = if (day == null) "No workouts" else {
        val count = if (day.workoutCount == 1) "1 workout" else "${day.workoutCount} workouts"
        "$count, ${day.groups.joinToString { it.label }}"
    }
    Column(
        modifier.heightIn(min = 54.dp).clip(MaterialTheme.shapes.small)
            .clickable(enabled = date <= today || day != null, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$label, $description" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.background(if (date == today) colors.primary else Color.Transparent, CircleShape)
                .sizeIn(minWidth = 30.dp, minHeight = 30.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (day != null || date == today) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    date == today -> colors.onPrimary
                    day != null -> colors.onSurface
                    date > today -> colors.outline
                    else -> colors.onSurfaceVariant
                },
            )
        }
        val dark = colors.surface.luminance() < .5f
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            if (day == null) return@Canvas
            val step = minOf(10.dp.toPx(), size.width / day.groups.size)
            val radius = minOf(3.75.dp.toPx(), step * .38f)
            day.groups.forEachIndexed { i, group ->
                val x = center.x + (i - (day.groups.size - 1) / 2f) * step
                drawCircle(group.color(dark), radius, Offset(x, center.y))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupKey(groups: List<WorkoutGroup>, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val compact = groups.size > 6
    FlowRow(
        modifier, maxItemsInEachRow = if (compact) 4 else 3, horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        groups.forEach { group ->
            Row(
                Modifier.widthIn(min = if (compact) 68.dp else 84.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.size(9.dp).background(group.color(dark), CircleShape))
                Text(group.label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

internal fun WorkoutGroup.color(dark: Boolean) = when (this) {
    WorkoutGroup.CHEST -> if (dark) Color(0xFFFF8580) else Color(0xFFDA4148)
    WorkoutGroup.BACK -> if (dark) Color(0xFF80AAFF) else Color(0xFF2767DB)
    WorkoutGroup.SHOULDERS -> if (dark) Color(0xFFFFC258) else Color(0xFFBF7300)
    WorkoutGroup.ARMS -> if (dark) Color(0xFFCA97FF) else Color(0xFF8F45D4)
    WorkoutGroup.LEGS -> if (dark) Color(0xFF5ADC91) else Color(0xFF008754)
    WorkoutGroup.CORE -> if (dark) Color(0xFF50D7F7) else Color(0xFF008BA5)
    WorkoutGroup.CARDIO -> if (dark) Color(0xFFFF80CD) else Color(0xFFC41482)
    WorkoutGroup.OTHER -> if (dark) Color(0xFFB2B7C0) else Color(0xFF717783)
}

@Composable
private fun WorkoutDayDialog(
    label: String,
    day: WorkoutDay?,
    focus: ChartWorkout?,
    onChart: (String) -> Unit,
    onCardioChart: (CardioKind) -> Unit,
    onChange: ((Long, WorkoutAction) -> Unit)?,
    onCardioChange: ((CardioEntry, WorkoutAction) -> Unit)?,
    undoBar: @Composable () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.systemBarsPadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                // The muscle key precedes the strength and cardio cards. Keep their normal order.
                val target = remember(day, focus) { day?.indexOfWorkout(focus) }
                val scroll = rememberLazyListState(initialFirstVisibleItemIndex = target?.plus(1) ?: 0)
                LazyColumn(Modifier.weight(1f, fill = false), state = scroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (day == null) {
                        item { Text("No workouts logged on this day.", style = MaterialTheme.typography.bodyMedium) }
                    } else {
                        item { GroupKey(day.groups) }
                        itemsIndexed(day.sessions, key = { _, session -> session.id }) { index, session ->
                            val name = if (day.cardio.isEmpty()) "Workout" else "Strength"
                            val workout = if (day.sessions.size == 1) name else "$name ${day.sessions.size - index}"
                            val title = if (isBackdatedWorkout(session.savedAt, session.performedAt)) workout else {
                                val zone = session.zoneId?.let { ZoneId.of(it) } ?: ZoneId.systemDefault()
                                val time = Instant.ofEpochMilli(session.performedAt).atZone(zone)
                                "$workout · ${time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}"
                            }
                            HistorySessionCard(session, title, onChart, highlighted = index == target, onChange = onChange)
                        }
                        itemsIndexed(day.cardio, key = { _, entry -> entry.id }) { index, entry ->
                            CardioHistoryRecord(
                                entry, inCalendar = true, highlighted = day.sessions.size + index == target,
                                onChange = onCardioChange, onChart = onCardioChart,
                            )
                        }
                    }
                }
                undoBar()
            }
        }
    }
}

@Composable
internal fun SelectedWorkoutLabel() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(bottom = 4.dp),
    ) {
        ChartIcon()
        Text("Selected workout", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}
