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
import com.simplejim.tracker.scoring.GroupReading
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.LiftScore
import com.simplejim.tracker.scoring.LoggedLoad
import com.simplejim.tracker.scoring.MatchedProgress
import com.simplejim.tracker.scoring.ScoreChange
import com.simplejim.tracker.scoring.ScoresOnDate
import com.simplejim.tracker.scoring.StrengthGroup
import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.scoring.display
import com.simplejim.tracker.scoring.loadChange
import com.simplejim.tracker.scoring.loggedLoad
import com.simplejim.tracker.scoring.loggedSet
import com.simplejim.tracker.scoring.matched
import com.simplejim.tracker.scoring.overallReading
import com.simplejim.tracker.scoring.previous
import com.simplejim.tracker.scoring.reading
import com.simplejim.tracker.scoring.scoreChange
import com.simplejim.tracker.scoring.scoreText
import com.simplejim.tracker.scoring.scoringNote
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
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
        val readings = groups.associateWith(current::reading)
        val previous = groups.associateWith { timeline.previous(it, range) }
        val changes = groups.associateWith { group ->
            range?.let { scoreChange(previous[group], readings[group]) }
        }
        val axes = groups.map {
            RadarAxis(it.label, readings[it]?.rating?.score, previous[it]?.rating?.score)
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
                            StrengthRangeSelector(range, onSelect = onRangeChange)
                            if (range != null) {
                                ProgressLegend(range, timeline.today, axes.any { it.previous != null })
                            }
                        }
                        StrengthRadar(axes, Modifier.padding(vertical = 6.dp))
                        if (range != null) {
                            ProgressSummary(changes.values)
                            Caption("Both dates use your current profile and reviews.")
                        } else {
                            Caption("All-time bests · 100 matches each lift’s reference.")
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
            val reading = readings[group]
            val prior = previous[group]
            val open = expanded == group
            item(key = group.name) {
                val hasRecentVariation = group.lifts.any { lift ->
                    timeline.recent.lifts[lift]?.substituted == true && current.lifts[lift]?.substituted == false
                }
                GroupRow(group, reading, changes[group], open, hasRecentVariation) {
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
                        LiftDetails(lift, timeline, range, requireNotNull(lifter), canAdd, onAdd)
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
            val coverage = "${reading.sources.size} of 6 lifts"
            Caption(if (reading.flags.isEmpty()) coverage else "$coverage · ${reading.flags}")
        }
        if (previous != null) scoreChange(previous.overallReading(), reading)?.let { ChangeLabel(it) }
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
    change: ScoreChange?,
    expanded: Boolean,
    hasRecentVariation: Boolean,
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
            if (reading != null) {
                if (group.lifts.size > 1) Caption("${reading.sources.size} of ${group.lifts.size} lifts")
                if (reading.flags.isNotEmpty()) Caption(reading.flags)
                if (hasRecentVariation) Caption("Recent score uses a variation")
            }
            if (change != null) ChangeLabel(change)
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
    timeline: FoundationalTimeline,
    range: StrengthRange?,
    lifter: LifterProfile,
    canAdd: Boolean,
    onAdd: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val result = timeline.current.lifts[lift]
    val recent = timeline.recent.lifts[lift]
    Surface(panel, color = colors.surface) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(lift.detailTitle, style = type.titleSmall)
            if (result == null) {
                Caption("Not yet scored")
            } else {
                val total = if (lift == Lift.PULL_UP) " total" else ""
                val benchmark = if (result.estimatedBenchmark) "Bench-based reference" else "Reference"
                Caption("$benchmark · ${lifter.mass(result.expectedKg)}$total")
                Caption(if (recent == result) "Best all-time and in the last 90 days" else "All-time best")
                val matched = recent?.let { timeline.matched(it.source, range) }
                LiftEvidence(result, lifter, matched.takeIf { recent == result })
                if (recent != result) {
                    HorizontalDivider(Modifier.padding(vertical = 5.dp), color = colors.outlineVariant)
                    if (recent == null) {
                        Caption("No score in the last 90 days")
                    } else {
                        Caption("Last 90 days")
                        LiftEvidence(recent, lifter, matched)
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
private fun LiftEvidence(result: LiftScore, lifter: LifterProfile, matched: MatchedProgress?) {
    val source = result.source
    val kind = if (result.substituted) "Converted" else "Direct"
    val effort = if (result.effortUnknown) "Effort unknown" else "Tested to failure"
    val technique = if (source.confirmation.standardMet == true) "Technique confirmed" else "Technique unreviewed"
    Text(
        "${result.score.scoreText()} · ${result.level.title}",
        style = MaterialTheme.typography.titleMedium, color = radarPrimaryColor(),
    )
    Text("$kind · ${source.day.display()}", style = MaterialTheme.typography.labelLarge)
    Text("${source.name} · ${source.loggedSet}", style = MaterialTheme.typography.bodyMedium)
    Caption("$effort · $technique")
    val basis = when (source.movement.loggedLoad) {
        LoggedLoad.ADDED -> " total"
        LoggedLoad.EACH -> " combined"
        LoggedLoad.TOTAL -> ""
    }
    val estimate = if (source.reps == 1) "Logged single" else "Estimated 1RM"
    Caption("$estimate · ${lifter.mass(source.maxKg)}$basis")
    BodyweightNote(result)
    result.conversion?.let {
        val ratio = if (it.confirmedPairs >= 2) "Personal ratio" else "Listed ratio"
        val pairs = when (it.confirmedPairs) {
            0 -> ""
            1 -> " · 1 pair"
            else -> " · ${it.confirmedPairs} pairs"
        }
        Caption("$ratio · Divide by ${it.ratio.display(3)}$pairs")
        val total = if (result.lift == Lift.PULL_UP) " total" else ""
        Caption("Estimated equivalent · ${lifter.mass(result.maxKg)}$total")
    }
    if (matched != null) {
        Text("Matched work · ${matched.loadChange()}", style = MaterialTheme.typography.labelLarge)
        Caption("${matched.earlier.day.display()} · ${matched.earlier.loggedSet}")
        Caption("${matched.current.day.display()} · ${matched.current.loggedSet}")
    }
}

@Composable
private fun BodyweightNote(result: LiftScore) {
    if (result.usesCurrentProfileForPastSet && result.source.movement.loggedLoad == LoggedLoad.ADDED) {
        Caption("Total reconstructed with current bodyweight")
    }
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
                val kind = if (lift.substituted) "Converted" else "Direct"
                val effort = if (lift.effortUnknown) "Effort unknown" else "Tested to failure"
                Caption("${lift.source.loggedSet} · $kind · $effort")
                BodyweightNote(lift)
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
                Text("What 100 means", style = type.titleMedium)
                Text("100 means the lift matches its reference. A score of 80 means 80% of that load. Squat, bench and deadlift use historical raw powerlifting results from tested categories, adjusted for your age, sex and bodyweight.")
                Text("Back, Shoulders and Arms use approximate targets based on the bench reference. SimpleJim sets the level cutoffs. Scores do not give percentile ranks. Compare uses separate exercise tables.")
                for (level in StrengthLevel.entries) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(level.title)
                        Text(if (level == StrengthLevel.BEGINNER) "Under ${StrengthLevel.NOVICE.minimum.display()}" else "${level.minimum.display()}+")
                    }
                }
                Text("What counts", style = type.titleMedium)
                Text("Use a below-parallel back squat, deadlift from the floor, strict standing overhead press, overhand pull-up and Pendlay Row from the floor. For Arms, use a strict wall curl and close-grip bench.")
                Text("Log Paused Bench Press for Chest. Bench Press sets saved before the two names were separated count as paused unless excluded in Review sets. New Bench Press records stay in History.")
                Text("Singles use the logged load. For 2–10 reps we average Epley and Brzycki. An estimate can be high or low. Effort stays unknown unless you mark Tested to failure. We count both dumbbells and add current bodyweight for pull-ups, chin-ups and dips.")
                Text("We pick one set per lift per workout. A 1–5 rep set wins if it reaches 95% of that workout’s highest estimate from 1–10 reps. We then use the highest winning max across workouts.")
                Text("Direct and converted lifts", style = type.titleMedium)
                Text("All-time best includes every eligible workout. Last 90 days uses only sets up to 90 days old. A direct lift takes priority in each period. An older direct lift can set your all-time score while a variation sets your recent score.")
                Text("Some variations require calibration. Confirm technique and failure on both lifts within 28 days. The 95% rule also selects each day’s tests. One accepted pair unlocks the listed ratio. Two or more use your median. Pairs count through day 365 from the later test.")
                Text("Scores over time", style = type.titleMedium)
                Text("The radar compares all-time bests through each date using your current profile and reviews. All starts at each group’s first score. We show changes only with comparable results within 90 days of each date and new work after the earlier date.")
                Text("Matched work uses the exercise, reps and reviews behind the 90-day score. We compare the heaviest load on the latest matching day within 90 days of each date. All starts at the first matching day. Actual effort can still differ.")
                Text("Overall strength", style = type.titleMedium)
                Text("Legs, push and pull contribute equally using geometric means. A missing lift makes its region provisional. A missing region or more than two substitutions leaves overall unscored. Arms is estimated separately and excluded from overall.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
