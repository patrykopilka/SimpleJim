package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.cardio.DistanceUnit
import com.simplejim.tracker.scoring.CHECK_IMPROVEMENT
import com.simplejim.tracker.scoring.CONFIRM_ABOVE_AGE_GRADE
import com.simplejim.tracker.scoring.RunPerformance
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.display
import com.simplejim.tracker.scoring.scoreText
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

internal fun RunPerformance.description(): String {
    val kind = if (treadmill) "Treadmill" else "Outdoor run"
    val distance = decimal(requireNotNull(entry.distanceThousandths))
    val unit = DistanceUnit.valueOf(requireNotNull(entry.distanceUnit)).shortLabel()
    return "$kind · $distance $unit in ${clock(entry.durationSeconds)}"
}

internal fun RunPerformance.scoreLabel(): String? = rating?.let {
    (if (atLeast) "At least " else "") + it.score.scoreText()
}

internal fun RunPerformance.metrics(): String {
    val time = "5K equivalent ${clock(t5Seconds.roundToLong())}"
    val grade = ageGrade ?: return time
    val percent = String.format(Locale.ROOT, "%.1f", grade)
    val bound = if (grade > CONFIRM_ABOVE_AGE_GRADE && percent.toDouble() == CONFIRM_ABOVE_AGE_GRADE) ">" else ""
    return "$time · Age grade $bound$percent%"
}

@Composable
internal fun RunReviewDialog(
    runs: List<RunPerformance>,
    onReview: (String, RunReview) -> Unit,
    onDismiss: () -> Unit,
    enabled: Boolean = true,
    bestRuns: Set<String> = emptySet(),
    reviews: ReviewViewModel? = null,
) {
    // Bring warnings and records to the top once. Keep each row in place as choices change.
    val order = remember(runs.map { it.entry.id }) {
        runs.asReversed().sortedBy {
            when {
                it.needsConfirmation || it.checkImprovement -> 0
                it.entry.id in bestRuns -> 1
                else -> 2
            }
        }.map { it.entry.id }
    }
    val rows = remember(runs) {
        val byId = runs.associateBy { it.entry.id }
        order.mapNotNull(byId::get)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            Modifier.systemBarsPadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Review run", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
                if (reviews != null) ReviewNotice(reviews, showRuns = true)
                LazyColumn {
                    item {
                        Text(
                            "Changes apply immediately. Excluding a run keeps it in Cardio history.",
                            Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    items(rows, key = { it.entry.id }) { run ->
                        HorizontalDivider()
                        RunChoice(run, enabled) { onReview(run.entry.id, it) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunChoice(run: RunPerformance, enabled: Boolean, update: (RunReview) -> Unit) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val review = run.review
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(run.description(), Modifier.semantics { heading() }, style = type.titleMedium)
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).inZone(run.entry.zoneId)
        Text(date.format(Date(run.entry.recordedAt)), style = type.bodySmall, color = colors.onSurfaceVariant)
        Text(run.metrics(), style = type.bodyMedium)
        run.rating?.let {
            Text("${run.scoreLabel()} · ${it.level.title}", style = type.titleMedium, color = colors.secondary)
            Text("5K target for 100 · ${clock(it.targetSeconds.roundToLong())}", style = type.bodySmall)
        }
        if (run.ageGrade != null && run.lowConfidence) Text("Low confidence", style = type.labelMedium)
        when {
            review.excluded -> Text("Excluded from scoring", style = type.labelLarge)
            run.needsConfirmation -> Text(
                "Age grade above ${CONFIRM_ABOVE_AGE_GRADE.display()}%. Confirm the time and distance before this run counts.",
                style = type.bodyMedium, color = colors.error,
            )
            run.checkImprovement -> Text(
                "More than ${(CHECK_IMPROVEMENT * 100).display()}% faster than your previous best 5K equivalent. This run counts. Please check the entry.",
                style = type.bodyMedium, color = colors.tertiary,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewChip("All-out effort", review.allOut, enabled && !review.excluded) {
                update(review.copy(allOut = !review.allOut))
            }
            ReviewChip("Confirm", review.confirmed, enabled && !review.excluded) {
                update(review.copy(confirmed = !review.confirmed))
            }
            ReviewChip("Exclude", review.excluded, enabled) { update(review.copy(excluded = !review.excluded)) }
            TextButton(onClick = { update(RunReview()) }, enabled = enabled && review != RunReview()) { Text("Reset") }
        }
    }
}

@Composable
private fun ReviewChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, enabled = enabled,
        label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Default.Check, null) } } else null,
    )
}
