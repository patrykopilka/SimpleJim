package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.Vo2Reading
import com.simplejim.tracker.Vo2Source
import com.simplejim.tracker.scoring.Athlete
import com.simplejim.tracker.scoring.CONFIRM_ABOVE_AGE_GRADE
import com.simplejim.tracker.scoring.RECENT_DAYS
import com.simplejim.tracker.scoring.ScoresOnDate
import com.simplejim.tracker.scoring.VO2_INPUT_RANGE
import com.simplejim.tracker.scoring.Vo2Projection
import com.simplejim.tracker.scoring.display
import com.simplejim.tracker.scoring.latestVo2Run
import com.simplejim.tracker.scoring.projectVo2
import com.simplejim.tracker.scoring.scoreText
import com.simplejim.tracker.ui.theme.LogRule
import com.simplejim.tracker.ui.theme.logBorder
import com.simplejim.tracker.ui.theme.logEdge
import java.time.LocalDate
import kotlin.math.roundToLong

private val Vo2Source.label get() = if (this == Vo2Source.WATCH) "Watch" else "Lab"

@Composable
internal fun Vo2Card(
    modifier: Modifier,
    athlete: Athlete,
    home: HomeTimeline,
    reading: Vo2Reading?,
    onSave: (Vo2Reading?) -> Unit,
) {
    val today = home.strength.today
    val recent = home.strength.recent
    val strength = recent.ratings.overall
    val field = remember(home) { home.running?.latestVo2Run(strength) }
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    var editing by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.logEdge(), shape = MaterialTheme.shapes.medium, border = logBorder()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("VO₂ max", Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                TextButton(onClick = { editing = true }) {
                    Text(if (reading == null) "Add reading" else "Edit reading")
                }
            }
            val intro = if (strength != null) {
                "Each projection pairs a running level with your $RECENT_DAYS-day strength score of ${strength.score.scoreText()}."
            } else {
                "Preview your running level. An athlete rating also needs strength from the last $RECENT_DAYS days."
            }
            Text("$intro Your records stay unchanged.", style = type.bodyMedium, color = colors.onSurfaceVariant)
            if (reading != null) {
                LogRule(Modifier.padding(vertical = 10.dp))
                Text("${reading.source.label} · ${reading.day.display()}", style = type.labelLarge)
                Text("${reading.value.display(2)} mL/kg/min", style = type.titleLarge, color = colors.secondary)
                if (reading.isRecent(today)) {
                    projectVo2(athlete, reading.value, strength)?.let { Projection(it, recent) }
                } else {
                    Text("Choose a reading from the last $RECENT_DAYS days to see a projection.", style = type.bodySmall)
                }
            } else if (field == null) {
                Text("Add a watch or lab value in mL/kg/min.", Modifier.padding(top = 8.dp), style = type.bodyMedium)
            }
            if (home.running != null) {
                LogRule(Modifier.padding(vertical = 10.dp))
                val run = field?.run
                if (run != null) {
                    Text("12-minute estimate · ${run.day.display()}", style = type.labelLarge)
                    Text("≈ ${field.vo2Max.display()} mL/kg/min", style = type.titleLarge, color = colors.secondary)
                    Text(run.description(), style = type.bodyMedium)
                    Projection(field, recent)
                } else {
                    Text("From a saved run", style = type.labelLarge)
                    Text(
                        "The latest scored outdoor run of 1–2 miles in exactly 12 minutes qualifies. It must be within the last $RECENT_DAYS days and marked All-out effort in Review run.",
                        style = type.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
            }
            if (field != null || reading != null) {
                Text(
                    "Cooper’s 12-minute model was developed with male service members. Individual results can vary.",
                    Modifier.padding(top = 8.dp), style = type.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }
    }
    if (editing) Vo2Dialog(reading, today, onDismiss = { editing = false }) {
        onSave(it)
        editing = false
    }
}

@Composable
private fun Projection(result: Vo2Projection, recent: ScoresOnDate) {
    val type = MaterialTheme.typography
    val running = result.running
    val rating = result.athlete
    Text("5K equivalent ${clock(result.t5Seconds.roundToLong())} · Provisional", style = type.bodySmall)
    Text("Projected running level · ${running.score.scoreText()} · ${running.level.title}", style = type.titleSmall)
    if (rating != null) {
        Text("Projected athlete rating · ${rating.score.scoreText()} · ${rating.level.title}", style = type.titleSmall)
    } else {
        Text(recent.nextLift(), style = type.bodySmall)
    }
    if (result.run == null && running.ageGrade > CONFIRM_ABOVE_AGE_GRADE) {
        Text("Check this reading. The projected age grade exceeds ${CONFIRM_ABOVE_AGE_GRADE.display()}%.", style = type.bodySmall)
    }
}

@Composable
private fun Vo2Dialog(
    reading: Vo2Reading?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: (Vo2Reading?) -> Unit,
) {
    var source by rememberSaveable { mutableStateOf(reading?.source ?: Vo2Source.WATCH) }
    var raw by rememberSaveable { mutableStateOf(reading?.value?.toString().orEmpty()) }
    var day by rememberSaveable { mutableStateOf(reading?.day ?: today) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val value = Vo2Reading.parseValue(raw)
    val draft = value?.let { Vo2Reading(source, it, day) }
    val range = "${VO2_INPUT_RANGE.start.display()}–${VO2_INPUT_RANGE.endInclusive.display()}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("VO₂ max reading") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (option in Vo2Source.entries) {
                        FilterChip(source == option, { source = option }, { Text(option.label) })
                    }
                }
                OutlinedTextField(
                    value = raw,
                    onValueChange = { if (it.length <= 32) raw = it },
                    label = { Text("VO₂ max (mL/kg/min)") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    isError = raw.isNotEmpty() && value == null,
                    supportingText = { Text("Preview range · $range mL/kg/min") },
                )
                TextButton(onClick = { picking = true }) { Text("Reading date · ${day.display()}") }
                if (day !in today.minusDays(RECENT_DAYS)..today) {
                    Text("Choose a date in the last $RECENT_DAYS days.", color = MaterialTheme.colorScheme.error)
                }
                Text("Only one reading is saved. A new value replaces the previous one.", style = MaterialTheme.typography.bodySmall)
                if (reading != null) {
                    TextButton(onClick = { removing = true }) {
                        Text("Remove reading", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = draft?.isRecent(today) == true, onClick = { draft?.let(onSave) }) {
                Text("Save reading")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (picking) PastDateDialog(
        title = "Reading date", initial = day, today = today, earliest = today.minusDays(RECENT_DAYS),
        onDismiss = { picking = false },
        onSelect = {
            day = it
            picking = false
        },
    )
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove VO₂ max reading?") },
        text = { Text("Your saved runs and recorded scores will stay unchanged.") },
        confirmButton = { TextButton(onClick = { onSave(null) }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep reading") } },
    )
}
