package com.simplejim.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.scoring.FoundationalTimeline
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.LiftScore
import com.simplejim.tracker.scoring.ScoresOnDate
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.standardNumber
import com.simplejim.tracker.strength.LoadUnit
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.LocalDesign
import com.simplejim.tracker.ui.theme.LogRule
import com.simplejim.tracker.ui.theme.logBorder
import com.simplejim.tracker.ui.theme.logEdge

private val panel = Modifier.widthIn(max = 570.dp).fillMaxWidth()
private val groups = StrengthGroup.entries

@Composable
internal fun StrengthHome(
    modifier: Modifier = Modifier,
    timeline: FoundationalTimeline?,
    selectedRange: StrengthRange?,
    onRangeChange: (StrengthRange?) -> Unit,
    lifter: LifterProfile?,
    referenceSex: String,
    onProfileChange: (LifterProfile?) -> Unit,
    hasHistory: Boolean,
    onReview: () -> Unit,
    onHistory: () -> Unit,
    onTrack: () -> Unit,
    onAdd: (String) -> Unit,
    canAdd: Boolean,
    loadFailed: Boolean,
    draftError: Boolean,
    hasDraft: Boolean,
    athleteCard: @Composable (Modifier, StrengthRange?) -> Unit = { _, _ -> },
) {
    var help by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<StrengthGroup?>(null) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val adult = lifter != null && lifter.age >= 18
    val range = selectedRange.takeIf { timeline?.first?.isNotEmpty() == true }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
    ) {
        if (adult && timeline != null) {
            item(key = "athlete") { athleteCard(panel.padding(top = 10.dp), range) }
        }
        item {
            Row(panel, verticalAlignment = Alignment.CenterVertically) {
                Text("Strength profile", Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                TextButton(onClick = { help = true }) { Text("How it works", color = colors.tertiary) }
            }
        }
        if (draftError || hasDraft) {
            item {
                TextButton(onClick = onTrack) {
                    if (draftError) Text("Draft needs attention · Open Track", color = colors.error)
                    else Text("Resume workout", color = colors.tertiary)
                }
            }
        }
        if (timeline == null) {
            item {
                if (loadFailed) {
                    Text("Could not load saved sets. Open Track to retry.")
                    TextButton(onClick = onTrack) { Text("Open Track") }
                } else {
                    LinearProgressIndicator(panel)
                    Text("Loading saved sets…", Modifier.padding(12.dp))
                }
            }
            return@LazyColumn
        }

        val current = timeline.current
        val previous = groups.associateWith { timeline.previous(it, range) }
        val axes = groups.map {
            RadarAxis(it.label, current.ratings.groups[it]?.score, previous[it]?.rating?.score)
        }
        val count = axes.count { it.level != null }
        item {
            Surface(
                panel.logEdge(), border = logBorder(),
                shape = if (LocalDesign.current == Design.Classic) RoundedCornerShape(18.dp) else MaterialTheme.shapes.medium,
            ) {
                Column(
                    Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (lifter == null) {
                        Text("Your strength across six groups", panel.padding(top = 16.dp), style = type.titleMedium)
                        Text(
                            "Add your age, sex and weight to score your saved lifts and runs. Your profile stays on this device.",
                            panel.padding(vertical = 10.dp), style = type.bodyMedium, color = colors.onSurfaceVariant,
                        )
                        Button(onClick = { editing = true }, modifier = panel) { Text("Set up profile") }
                    } else {
                        ProfileHeader(lifter) { editing = true }
                    }
                    if (adult) {
                        OverallScore(current, timeline.recent, range?.let { timeline.past[it] })
                        if (timeline.first.isNotEmpty()) {
                            StrengthRangeSelector(range, onRangeChange)
                            if (range != null) {
                                ProgressLegend(range, timeline.today, axes.any { it.previous != null })
                            }
                        }
                        StrengthRadar(axes, Modifier.padding(vertical = 6.dp))
                        if (range != null) {
                            ProgressSummary(axes)
                            Caption("Earlier scores use your current profile.")
                        } else {
                            Caption("All-time bests · 100 is the competitor median")
                        }
                    }
                }
            }
        }
        if (!adult) {
            item {
                if (lifter != null) {
                    Text("Personal progress", panel.padding(top = 18.dp), style = type.titleMedium)
                    Text("Follow your saved loads and estimated maxes in Strength history.", panel.padding(top = 6.dp))
                }
                if (!hasDraft && !draftError) TextButton(onClick = onTrack) { Text("Log a workout") }
                TextButton(onClick = onHistory) { Text("View strength history") }
            }
            item(key = "running-times") { athleteCard(panel.padding(top = 10.dp), null) }
            return@LazyColumn
        }
        item {
            Row(panel.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Muscle groups", Modifier.semantics { heading() }, style = type.titleMedium)
                    Caption("$count of 6 scored")
                }
                if (hasHistory) TextButton(onClick = onReview) { Text("Review sets", color = colors.secondary) }
            }
            if (count == 0) {
                Text(
                    if (hasHistory) "Review your sets to confirm technique, or open a group to log a lift."
                    else "Open a group to log your first lift.",
                    panel.padding(vertical = 8.dp), style = type.bodyMedium,
                )
            }
        }
        for (group in groups) {
            val reading = current.reading(group)
            val prior = previous[group]
            val open = expanded == group
            item(key = group.name) {
                GroupRow(group, reading, prior, open, range != null) {
                    expanded = if (open) null else group
                }
            }
            if (open) {
                if (group.lifts.size > 1 && reading != null) {
                    item(key = "recent-$group") {
                        RecentScore(timeline.recent.reading(group), panel.padding(14.dp))
                    }
                }
                for (lift in group.lifts) {
                    item(key = "lift-$lift") {
                        LiftDetails(
                            lift, current.lifts[lift], timeline.recent.lifts[lift],
                            requireNotNull(lifter), canAdd, onAdd,
                        )
                    }
                }
                if (prior != null) {
                    item(key = "earlier-$group") { EarlierReading(prior) }
                }
            }
        }
        item {
            TextButton(onClick = onHistory) { Text("View strength history") }
        }
    }
    if (editing) {
        LifterProfileDialog(
            lifter, referenceSex,
            onSave = { editing = false; onProfileChange(it) },
            onRemove = { editing = false; onProfileChange(null) },
            onDismiss = { editing = false },
        )
    }
    if (help) MethodDialog { help = false }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ProfileHeader(lifter: LifterProfile, edit: () -> Unit) {
    val sex = if (lifter.sex == "M") "Male" else "Female"
    val weight = lifter.weight.stripTrailingZeros().toPlainString()
    Row(panel, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$sex · ${lifter.age} years · $weight ${lifter.weightUnit}",
            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
        )
        TextButton(onClick = edit) { Text("Edit profile", color = MaterialTheme.colorScheme.secondary) }
    }
    lifter.scoringNote()?.let { Caption(it) }
}

@Composable
private fun OverallScore(current: ScoresOnDate, recent: ScoresOnDate, previous: ScoresOnDate?) {
    val reading = current.overallReading()
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    LogRule()
    Column(panel.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("Overall strength · All-time best", style = type.labelLarge, color = colors.onSurfaceVariant)
        if (reading == null) {
            Text("Not yet scored", style = type.titleMedium)
            Caption(
                if (current.lifts.values.count { it.substituted } > 2) "Overall allows up to two substituted lifts."
                else "Score one lift in each region · legs, push and pull.",
            )
        } else {
            Text(
                "${reading.value} · ${reading.rating.level.title}",
                style = type.headlineMedium, color = colors.secondary,
            )
            if (reading.flags.isNotEmpty()) Caption(reading.flags)
        }
        if (previous != null) ScoreChange(previous.overallReading(), reading)
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant)
        RecentScore(recent.overallReading(), Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentScore(reading: GroupReading?, modifier: Modifier) {
    val type = MaterialTheme.typography
    FlowRow(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Last 90 days", Modifier.padding(end = 8.dp), style = type.labelLarge)
        if (reading == null) {
            Caption("No recent score")
        } else {
            Column {
                Text("${reading.value} · ${reading.rating.level.title}", style = type.titleSmall)
                if (reading.flags.isNotEmpty()) Caption(reading.flags)
            }
        }
    }
}

@Composable
private fun GroupRow(
    group: StrengthGroup,
    reading: GroupReading?,
    previous: GroupReading?,
    expanded: Boolean,
    comparing: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val label = if (expanded) "Collapse" else "Expand"
    Row(
        panel.clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(group.label, style = type.titleSmall)
            if (reading != null && reading.flags.isNotEmpty()) Caption(reading.flags)
            else if (group == StrengthGroup.ARMS) Caption("Estimated")
            if (comparing) ScoreChange(previous, reading)
        }
        Column(Modifier.weight(0.75f), horizontalAlignment = Alignment.End) {
            if (reading == null) Caption("Not yet scored")
            else {
                Text(reading.value, color = radarPrimaryColor(), style = type.titleMedium)
                Text(reading.rating.level.title, color = colors.secondary, style = type.labelMedium)
            }
        }
        Text(
            if (expanded) "−" else "+",
            Modifier.padding(start = 14.dp, end = 4.dp),
            style = type.titleMedium, color = colors.onSurfaceVariant,
        )
    }
    HorizontalDivider(color = colors.outlineVariant)
}

private fun LifterProfile.mass(kg: Double): String {
    val value = if (weightUnit == "kg") kg else LoadUnit.Pounds.fromKilograms(kg)
    return "${value.display()} $weightUnit"
}

@Composable
private fun LiftDetails(
    lift: Lift,
    result: LiftScore?,
    recent: LiftScore?,
    lifter: LifterProfile,
    canAdd: Boolean,
    onAdd: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(panel, color = colors.surface) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(lift.detailTitle, style = type.titleSmall)
            if (result == null) {
                Caption("Not yet scored")
            } else {
                val total = if (lift == Lift.PULL_UP) " total" else ""
                val benchmark = if (result.estimatedBenchmark) "Estimated benchmark" else "Benchmark"
                Caption("$benchmark · ${lifter.mass(result.expectedKg)}$total")
                Caption(if (recent == result) "Best all-time and in the last 90 days" else "All-time best")
                LiftResult(result, lifter)
                if (recent != result) {
                    HorizontalDivider(Modifier.padding(vertical = 5.dp), color = colors.outlineVariant)
                    if (recent == null) {
                        Caption("No score in the last 90 days")
                    } else {
                        Caption("Last 90 days")
                        LiftResult(recent, lifter)
                    }
                }
            }
            TextButton(onClick = { onAdd(lift.title) }, enabled = canAdd) {
                Text("Log ${lift.title}", color = if (canAdd) colors.secondary else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LiftResult(result: LiftScore, lifter: LifterProfile) {
    val source = result.source
    val prefix = if (result.atLeast) "At least " else ""
    val total = if (result.lift == Lift.PULL_UP) " total" else ""
    Text(
        "$prefix${result.score.scoreText()} · ${result.level.title}",
        style = MaterialTheme.typography.titleMedium, color = radarPrimaryColor(),
    )
    Text(
        "${source.name} · ${standardNumber(source.loggedLb)} lb × ${source.reps} · ${source.day.display()}",
        style = MaterialTheme.typography.bodyMedium,
    )
    val max = if (source.reps == 1 && !result.substituted) "Single" else "Estimated 1RM"
    Caption("$max · ${lifter.mass(result.maxKg)}$total")
    result.conversion?.let {
        val ratio = if (it.confirmedPairs >= 2) "Personal ratio" else "Listed ratio"
        Caption("Estimated from ${lifter.mass(source.maxKg)} · $ratio ${it.ratio.display(3)}")
    }
    Caption(
        listOfNotNull(
            if (result.lowConfidence) "Low confidence" else "Good confidence",
            "Estimated with current profile".takeIf { result.usesCurrentProfileForPastSet },
        ).joinToString(" · "),
    )
}

@Composable
private fun EarlierReading(prior: GroupReading) {
    val blue = radarPreviousColor()
    Surface(panel, color = blue.copy(alpha = 0.08f)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "${prior.day.display()} · ${prior.value} · ${prior.rating.level.title}",
                color = blue, style = MaterialTheme.typography.titleSmall,
            )
            if (prior.flags.isNotEmpty()) Caption(prior.flags)
            for (lift in prior.sources) {
                Caption("${lift.source.name} · ${lift.score.scoreText()} · ${lift.source.day.display()}")
            }
        }
    }
}

@Composable
private fun MethodDialog(onDismiss: () -> Unit) {
    val type = MaterialTheme.typography
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How strength scores work") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("The scale changed", style = type.titleMedium)
                Text("Home replaces the 0–5 scale with an index. A score of 100 represents the estimated median for a drug-tested raw competitor of your sex, age and bodyweight. Levels have new cutoffs. Compare still uses the original exercise tables.")
                for (level in StrengthLevel.entries) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(level.title)
                        Text(if (level == StrengthLevel.BEGINNER) "Under ${StrengthLevel.NOVICE.minimum.display()}" else "${level.minimum.display()}+")
                    }
                }
                Text("What counts", style = type.titleMedium)
                Text("Use a below-parallel back squat, deadlift from the floor, strict standing overhead press, overhand pull-up and Pendlay Row from the floor. For Arms, use a strict wall curl and close-grip bench.")
                Text("Log Paused Bench Press for Chest. Bench Press sets saved before this update count as paused unless excluded in Review sets. New Bench Press sets keep their records but do not score Chest.")
                Text("Singles use the logged load. For 2–10 reps we average Epley and Brzycki. Unknown effort gives a lower bound. We add both dumbbells and include bodyweight for pull-ups, chin-ups and dips.")
                Text("We pick one set per lift in each workout. A 1–5 rep set wins if its estimated max is within 5% of that workout’s best. We then take the highest winning max across workouts. Sets of 6–10 reps have low confidence.")
                Text("Scores over time", style = type.titleMedium)
                Text("All-time best combines your best eligible lifts across all saved workouts. Those sets never expire. Last 90 days uses only sets up to 90 days old. Expand a group to see the sets and dates behind each score.")
                Text("The radar shows all-time bests. Choose a date to compare with your bests up to that day. Both use your current profile and set reviews. All compares each group to its first scored day.")
                Text("Overall strength", style = type.titleMedium)
                Text("Legs, push and pull contribute equally using geometric means. A missing lift makes its region provisional. A missing region or more than two substitutions leaves overall unscored. Arms is estimated separately and excluded from overall.")
                Text("Benchmarks for Back, Shoulders and Arms use ratios of expected bench strength. These estimates are approximate. The scores are not percentiles.")
                Text("A direct lift takes priority in each period. A variation can fill a missing lift, so a recent estimate can exceed an older direct result. Confirm both tests within 28 days to calibrate. One pair unlocks the listed ratio. Two or more use your median. Calibration pairs expire after 180 days.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
