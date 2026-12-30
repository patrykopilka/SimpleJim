package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.Movement
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.Variation
import com.simplejim.tracker.data.reviewableMovement
import com.simplejim.tracker.standards.standardNumber
import java.text.DateFormat
import java.util.Date

internal data class ReviewSet(
    val key: SetKey,
    val performedAt: Long,
    val name: String,
    val set: WorkoutSet,
    val movement: Movement,
    val savedAt: Long,
    val zoneId: String?,
)

internal fun reviewableSets(
    history: List<WorkoutSession>,
    now: Long,
    legacyBenchSessionIds: Set<Long>,
): List<ReviewSet> = buildList {
    for (session in history.sortedByDescending { it.performedAt }) {
        if (session.hasUnreadableDetails || session.id <= 0 || session.performedAt !in 1L..now) continue
        for ((index, exercise) in session.exercises.withIndex()) {
            // Ask about every potentially eligible lift. This alone never confirms the set.
            for ((position, set) in exercise.sets.withIndex()) {
                val movement = reviewableMovement(
                    exercise.name, session.countsAsLegacyBench(set, legacyBenchSessionIds), set.weight, set.reps,
                ) ?: continue
                add(ReviewSet(SetKey(session.id, index, position), session.performedAt, exercise.name, set, movement, session.savedAt, session.zoneId))
            }
        }
    }
}

@Composable
internal fun SetReviewDialog(
    history: List<WorkoutSession>,
    reviews: ReviewViewModel,
    legacyBenchSessionIds: Set<Long>,
    onDismiss: () -> Unit,
) {
    val choices = reviews.confirmations(history)
    val sets = remember(history, legacyBenchSessionIds) {
        reviewableSets(history, System.currentTimeMillis(), legacyBenchSessionIds)
    }
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(sets, query) { sets.filter { it.name.contains(query.trim(), ignoreCase = true) } }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            Modifier.systemBarsPadding().imePadding().padding(12.dp)
                .widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Review sets", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                ReviewNotice(reviews, showSets = true)
                if (sets.size > 6) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        label = { Text("Find a lift") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                key(query) {
                    LazyColumn {
                        item {
                            Text(
                                when {
                                    sets.isEmpty() -> "Save a set of 1–10 reps of a scoring lift or variation to review it here."
                                    results.isEmpty() -> "No matching lifts."
                                    else -> "Your choices update scores immediately. To calibrate a variation, confirm technique and effort on both lifts tested within 28 days."
                                },
                                Modifier.padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        items(results, key = { it.set.setId ?: it.key.toString() }) { row ->
                            HorizontalDivider()
                            val current = choices[row.key] ?: Confirmation()
                            ReviewChoice(row, current, reviews.canWrite && row.set.setId != null) {
                                reviews.updateSet(row, current, it)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewChoice(row: ReviewSet, current: Confirmation, enabled: Boolean, update: (Confirmation) -> Unit) {
    val formatter = if (isBackdatedWorkout(row.savedAt, row.performedAt)) {
        DateFormat.getDateInstance(DateFormat.MEDIUM)
    } else {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }
    val date = formatter.inZone(row.zoneId).format(Date(row.performedAt))
    val description = "Set ${row.key.setIndex + 1} · ${standardNumber(row.set.weight)} lb × ${row.set.reps}"
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(row.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("$date  ·  $description", style = MaterialTheme.typography.bodySmall)
        Text(row.movement.techniqueQuestion(), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(enabled = enabled, selected = current.standardMet == true, onClick = {
                update(current.copy(standardMet = true))
            }, label = { Text("Yes") })
            FilterChip(enabled = enabled, selected = current.standardMet == false, onClick = {
                update(Confirmation(false))
            }, label = { Text("No") })
            TextButton(enabled = enabled && current.standardMet != null, onClick = { update(Confirmation()) }) { Text("Reset") }
        }
        if (current.standardMet == true) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    enabled = enabled,
                    value = current.testedToFailure,
                    role = Role.Checkbox,
                    onValueChange = { update(current.copy(testedToFailure = it)) },
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Checkbox(current.testedToFailure, onCheckedChange = null)
                Text("Tested to failure", style = MaterialTheme.typography.bodyMedium)
            }
        } else if (current.standardMet == false) {
            Text("Excluded from scoring. Still in History.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Movement.techniqueQuestion(): String = when (this) {
    Lift.BENCH -> "Did you pause the bar on your chest on every rep?"
    Lift.ROW -> "Did each strict rep start with the bar at rest on the floor?"
    Lift.SQUAT -> "Was this a back squat with the hip crease below the top of the knee?"
    Lift.DEADLIFT -> "Did every conventional or sumo rep start on the floor and reach lockout?"
    Lift.OVERHEAD_PRESS -> "Did you press a barbell standing, without leg drive?"
    Lift.PULL_UP -> "Did you use an overhand grip, from a dead hang to chin over bar?"
    Lift.STRICT_CURL -> "Was your back against a wall with no swing on each barbell curl?"
    Lift.CLOSE_GRIP_BENCH -> "Did you use a close grip and full range on every press?"
    is Variation -> "Did every rep use the listed variation with full range and controlled form?"
}
