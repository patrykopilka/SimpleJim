package com.simplejim.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LiftRating
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.StrengthComparisonDialog
import com.simplejim.tracker.standards.StrengthProfile
import com.simplejim.tracker.standards.radarMuscles
import com.simplejim.tracker.standards.sexes
import com.simplejim.tracker.standards.strengthBands
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date

@Composable
internal fun StrengthHome(
    modifier: Modifier,
    profile: StrengthProfile?,
    catalog: ExerciseCatalog,
    referenceSex: String,
    onReferenceChange: (String) -> Unit,
    onTrack: () -> Unit,
    onAdd: (String) -> Unit,
    canAdd: Boolean,
    loadFailed: Boolean,
    draftError: Boolean,
    hasDraft: Boolean,
) {
    var help by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<Muscle?>(null) }
    var browseGroup by rememberSaveable { mutableStateOf<Muscle?>(null) }
    var comparison by rememberSaveable { mutableStateOf<String?>(null) }
    var showUnrated by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
    ) {
        item {
            Row(
                Modifier.widthIn(max = 570.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Strength profile", Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                TextButton(onClick = { help = true }) { Text("How it works", color = colors.tertiary) }
            }
        }
        if (profile == null) {
            item {
                if (loadFailed) {
                    Text("Could not load saved sets. Open Track to retry.")
                    TextButton(onClick = onTrack) { Text("Open Track") }
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Loading saved sets…", Modifier.padding(12.dp))
                }
            }
            return@LazyColumn
        }
        val axes = radarMuscles.map { RadarAxis(it.label, profile.byMuscle[it]?.firstOrNull()?.level) }
        val measured = axes.count { it.level != null }
        if (draftError || hasDraft) {
            item {
                TextButton(onClick = onTrack) {
                    if (draftError) Text("Draft needs attention · Open Track", color = colors.error)
                    else Text("Resume workout", color = colors.tertiary)
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.widthIn(max = 570.dp).fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(Modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ReferenceSelector(referenceSex, onReferenceChange)
                    StrengthRadar(axes)
                    if (measured == 0) {
                        Text(
                            if (profile.ratings.isEmpty()) "Your first strength level"
                            else "Other lifts have individual ratings only",
                            style = type.titleMedium,
                        )
                        Text(
                            "Save a set from Quick add to start your chart. Log 1–10 reps with weight, or use 0 lb for bodyweight reps.",
                            Modifier.padding(vertical = 6.dp), style = type.bodyMedium, color = colors.onSurfaceVariant,
                        )
                        if (!hasDraft && !draftError) {
                            Button(onClick = onTrack, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                Text("Log a workout")
                            }
                        }
                    } else {
                        Text(
                            "All-time bests  ·  Beginner to Elite",
                            Modifier.padding(top = 5.dp, bottom = 12.dp),
                            style = type.bodySmall, color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Row(
                Modifier.widthIn(max = 570.dp).fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Muscle groups", Modifier.weight(1f).semantics { heading() }, style = type.titleMedium)
                Text("$measured of ${axes.size} rated", style = type.labelLarge, color = colors.secondary)
            }
        }
        val groups = radarMuscles.sortedByDescending { it in profile.byMuscle } + Muscle.OTHER
        for (group in groups) {
            val lifts = profile.byMuscle[group].orEmpty()
            val open = group == expanded
            item(key = group.name) {
                GroupSummary(group, lifts, open) {
                    when {
                        lifts.isEmpty() -> browseGroup = group
                        open -> expanded = null
                        else -> expanded = group
                    }
                }
            }
            if (open) {
                items(lifts, key = { "result-${it.exercise}" }) { lift ->
                    Surface(Modifier.widthIn(max = 570.dp).fillMaxWidth()) {
                        Row(
                            modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Compare saved set") {
                                comparison = lift.exercise
                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(lift.exercise, style = type.titleSmall)
                                val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(lift.performedAt))
                                Text("${lift.performance()}  ·  $date", style = type.bodySmall, color = colors.onSurfaceVariant)
                            }
                            Text(lift.band, style = type.labelLarge, color = colors.secondary)
                        }
                    }
                }
                item {
                    TextButton(onClick = { browseGroup = group }) { Text("Browse ${group.label.lowercase()} exercises") }
                }
            }
        }
        if (profile.unrated.isNotEmpty()) {
            item {
                val count = profile.unrated.size
                TextButton(onClick = { showUnrated = !showUnrated }) {
                    Text(if (showUnrated) "Hide unrated exercises" else "Show unrated exercises ($count)")
                }
            }
            if (showUnrated) {
                items(profile.unrated.toList()) { (name, reason) ->
                    Column(Modifier.widthIn(max = 570.dp).fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(name, style = type.titleSmall)
                        Text(reason, style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (profile.skippedSessions > 0) {
            item { Text("Skipped incomplete workouts (${profile.skippedSessions})", style = type.bodySmall) }
        }
    }

    if (help) MethodDialog { help = false }
    if (profile != null) {
        browseGroup?.let { group ->
            ExercisePicker(
                templates = catalog.templates.filter { it.muscle == group },
                canAdd = canAdd,
                onAdd = onAdd,
                onCompare = { comparison = it },
                onDismiss = { browseGroup = null },
            )
        }
        comparison?.let { name ->
            val exercise = catalog.templates.firstOrNull { it.name == name } ?: return@let
            StrengthComparisonDialog(
                name, catalog.standards[name].orEmpty(), exercise.load,
                saved = profile.ratings[name], referenceSex = profile.referenceSex,
            ) { comparison = null }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReferenceSelector(selected: String, onSelect: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "Compare with", Modifier.weight(1f).align(Alignment.CenterVertically),
            style = MaterialTheme.typography.labelLarge,
        )
        for (option in sexes) {
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(if (option == "M") "Male" else "Female") },
            )
        }
    }
}

private fun LiftRating.performance(): String {
    val amount = if (estimated) value.setScale(1, RoundingMode.HALF_UP).takeIf { it.signum() > 0 } ?: value else value
    val number = amount.stripTrailingZeros().toPlainString()
    return when {
        unit == "reps" -> "$number reps"
        unit == "load-lb" -> "+$number lb single"
        estimated -> "$number lb est. 1RM"
        else -> "$number lb single"
    }
}

@Composable
private fun GroupSummary(group: Muscle, lifts: List<LiftRating>, expanded: Boolean, onClick: () -> Unit) {
    val best = lifts.firstOrNull()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val other = group == Muscle.OTHER
    val hint = when {
        best == null -> "Browse exercises"
        other -> "Individual comparisons"
        else -> "${best.exercise}   ${best.performance()}"
    }
    Column(Modifier.widthIn(max = 570.dp).fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(
                role = Role.Button,
                onClickLabel = when {
                    best == null -> "Browse exercises"
                    expanded -> "Collapse"
                    else -> "Show saved lifts"
                },
                onClick = onClick,
            ).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(group.label, style = type.titleSmall, fontWeight = FontWeight.Bold)
                Text(hint, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            when {
                best == null -> Text("Unrated", style = type.labelLarge, color = colors.onSurfaceVariant)
                other -> Text("${lifts.size} rated", style = type.labelLarge)
                else -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(best.band, style = type.labelLarge, color = colors.secondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(strengthBands.size) { index ->
                            Surface(
                                modifier = Modifier.width(14.dp).height(4.dp),
                                color = if (index < best.level) colors.secondary else colors.outlineVariant,
                                shape = RoundedCornerShape(3.dp),
                            ) {}
                        }
                    }
                }
            }
            Text(if (expanded) "−" else if (best == null) "›" else "+", style = type.titleMedium, color = colors.onSurfaceVariant)
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun MethodDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How levels work") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Each spoke shows the highest level reached by any saved exercise in that group, across all time. Each exercise counts toward one primary group. Other lifts have individual comparisons only.")
                Text("The five rings are Beginner, Novice, Intermediate, Advanced and Elite. A dot inside the first ring is below Beginner. A gap means no eligible set.")
                Text("We use the overall Strength Level standards for the selected group. Singles use the logged weight. For 2–10 reps we estimate your one-rep max with Epley’s formula, weight × (1 + reps ÷ 30).")
                Text("Log barbell weights including the bar and dumbbell weights per dumbbell. Use 0 lb for bodyweight reps. For weighted pull-ups, chin-ups, dips and muscle-ups, only a single with added weight can be rated without your bodyweight.")
                Text("Drafts and unreadable workouts are skipped. Your data stays on this device.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
