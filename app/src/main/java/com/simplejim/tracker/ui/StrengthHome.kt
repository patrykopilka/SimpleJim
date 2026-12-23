package com.simplejim.tracker.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LiftRating
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.MuscleEstimate
import com.simplejim.tracker.standards.StrengthComparisonDialog
import com.simplejim.tracker.standards.StrengthProfile
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.StrengthTimeline
import com.simplejim.tracker.standards.radarMuscles
import com.simplejim.tracker.standards.sexes
import com.simplejim.tracker.standards.standardNumber
import com.simplejim.tracker.standards.strengthBands
import java.math.RoundingMode
import java.text.DateFormat
import java.util.Date

@Composable
internal fun StrengthHome(
    modifier: Modifier,
    timeline: StrengthTimeline?,
    selectedRange: StrengthRange?,
    onRangeChange: (StrengthRange?) -> Unit,
    catalog: ExerciseCatalog,
    referenceSex: String,
    onReferenceChange: (String) -> Unit,
    onTrack: () -> Unit,
    onAdd: (String) -> Unit,
    canAdd: Boolean,
    loadFailed: Boolean,
    draftError: Boolean,
    hasDraft: Boolean,
    onProfileChange: (LifterProfile?) -> Unit,
) {
    val dashboard = timeline?.current
    val prior = selectedRange?.let { timeline?.past?.get(it) }
    val ageProfile = dashboard?.age
    var help by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var comparingAge by rememberSaveable { mutableStateOf(false) }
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
        if (timeline == null || dashboard == null) {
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
        val profile = dashboard.primary
        val axes = radarMuscles.map {
            RadarAxis(it.label, dashboard.estimates[it]?.score, prior?.estimates?.get(it)?.score)
        }
        val measured = dashboard.estimates.size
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
                    if (profile.lifter == null) {
                        ReferenceSelector(referenceSex, onReferenceChange) { editing = true }
                    } else {
                        ProfileHeader(profile) { editing = true }
                    }
                    if (measured > 0) {
                        StrengthRangeSelector(selectedRange, onRangeChange)
                        if (selectedRange != null && prior != null) {
                            ProgressLegend(selectedRange, timeline.today, prior.estimates.isNotEmpty())
                        }
                    }
                    StrengthRadar(axes, Modifier.padding(top = if (measured > 0) 8.dp else 0.dp))
                    if (measured == 0) {
                        Text(
                            if (profile.ratings.isEmpty() && ageProfile?.ratings.isNullOrEmpty()) "Your first strength level"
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
                    } else if (prior != null) {
                        ProgressSummary(axes, prior.estimates.isNotEmpty())
                    } else {
                        Text(
                            if (ageProfile != null) "Estimated levels  ·  Age and bodyweight"
                            else "All-time bests  ·  Beginner to Elite",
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
        val groups = radarMuscles.sortedByDescending { it in dashboard.estimates } + Muscle.OTHER
        for (group in groups) {
            val estimate = dashboard.estimates[group]
            val previous = prior?.estimates?.get(group)
            val lifts = profile.byMuscle[group].orEmpty()
            val ageLifts = ageProfile?.byMuscle?.get(group).orEmpty()
            val exercises = (lifts + ageLifts).map { it.exercise }.distinct()
            val empty = exercises.isEmpty()
            val open = group == expanded
            item(key = group.name) {
                GroupSummary(group, estimate, exercises.size, open, ageProfile != null, prior != null, previous) {
                    when {
                        empty -> browseGroup = group
                        open -> expanded = null
                        else -> expanded = group
                    }
                }
            }
            if (open && !empty) {
                if (previous != null) {
                    item(key = "previous-${group.name}") { PreviousLifts(selectedRange, previous) }
                }
                if (estimate?.weight != null && estimate.age != null) {
                    item(key = "estimate-${group.name}") { EstimateBreakdown(estimate) }
                }
                items(exercises, key = { "result-$it" }) { name ->
                    LiftDetails(name, profile, ageProfile, estimate) { age ->
                        comparingAge = age
                        comparison = name
                    }
                }
                item {
                    TextButton(onClick = { browseGroup = group }) { Text("Browse ${group.label.lowercase()} exercises") }
                }
            }
        }
        val unrated = profile.unrated.filterKeys { it !in ageProfile?.ratings.orEmpty() }
        if (unrated.isNotEmpty()) {
            item {
                val count = unrated.size
                TextButton(onClick = { showUnrated = !showUnrated }) {
                    Text(if (showUnrated) "Hide unrated exercises" else "Show unrated exercises ($count)")
                }
            }
            if (showUnrated) {
                items(unrated.toList()) { (name, reason) ->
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
    if (dashboard != null) {
        val profile = dashboard.primary
        if (editing) {
            fun update(value: LifterProfile?) {
                editing = false
                expanded = null
                onProfileChange(value)
            }
            LifterProfileDialog(
                current = profile.lifter, referenceSex = referenceSex, onSave = ::update,
                onRemove = { update(null) }, onDismiss = { editing = false },
            )
        }
        browseGroup?.let { group ->
            ExercisePicker(
                templates = catalog.templates.filter { it.muscle == group },
                canAdd = canAdd,
                onAdd = onAdd,
                onCompare = {
                    comparingAge = it !in profile.ratings && it in ageProfile?.ratings.orEmpty()
                    comparison = it
                },
                onDismiss = { browseGroup = null },
            )
        }
        comparison?.let { name ->
            val exercise = catalog.templates.firstOrNull { it.name == name } ?: return@let
            val result = if (comparingAge && ageProfile != null) ageProfile else profile
            StrengthComparisonDialog(
                name, catalog.standards[name].orEmpty(), exercise.load,
                saved = result.ratings[name], referenceSex = result.referenceSex,
                dashboard = dashboard, initialDimension = result.dimension,
            ) { comparison = null }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReferenceSelector(selected: String, onSelect: (String) -> Unit, edit: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TextButton(onClick = edit, modifier = Modifier.weight(1f)) { Text("Set up profile", color = MaterialTheme.colorScheme.secondary) }
        for (option in sexes) {
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(if (option == "M") "Male" else "Female") },
            )
        }
    }
}

@Composable
private fun ProfileHeader(profile: StrengthProfile, onEdit: () -> Unit) {
    val lifter = profile.lifter ?: return
    val sex = if (lifter.sex == "M") "Male" else "Female"
    val weight = lifter.weight.stripTrailingZeros().toPlainString()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$sex · ${lifter.age} years · $weight ${lifter.weightUnit}",
            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
        )
        TextButton(onClick = onEdit) { Text("Edit profile", color = MaterialTheme.colorScheme.secondary) }
    }
    if (!lifter.ageInRange || !lifter.weightInRange) {
        Text(
            when {
                profile.dimension == "overall" -> "Age and weight outside the listed ranges. Showing overall levels."
                !lifter.ageInRange -> "Age outside the listed range. Showing bodyweight only."
                else -> "Bodyweight outside the listed range. Showing age only."
            },
            modifier = Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EstimateBreakdown(estimate: MuscleEstimate) {
    val weight = estimate.weight ?: return
    val age = estimate.age ?: return
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.widthIn(max = 570.dp).fillMaxWidth(),
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                "Weight ${weight.level}/5  ·  Age ${age.level}/5",
                style = MaterialTheme.typography.titleSmall,
            )
            Text("Average of both ratings · ${standardNumber(estimate.score)}/5", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LiftDetails(
    name: String,
    primary: StrengthProfile,
    secondary: StrengthProfile?,
    estimate: MuscleEstimate?,
    onCompare: (Boolean) -> Unit,
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.widthIn(max = 570.dp).fillMaxWidth()) {
        Column {
            for (result in listOfNotNull(primary, secondary)) {
                val lift = result.ratings[name] ?: continue
                val age = result.dimension == "age"
                val axis = lift.referenceAxis?.let(::standardNumber)
                val label = when {
                    axis == null -> "Overall"
                    age -> "Age $axis"
                    else -> "Weight $axis ${result.lifter?.weightUnit.orEmpty()}"
                }
                val included = if (age) lift == estimate?.age else lift == estimate?.weight
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Compare saved set") {
                        onCompare(age)
                    }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = type.titleSmall)
                        val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(lift.performedAt))
                        Text("${lift.performance()}  ·  $date", style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Column(Modifier.widthIn(max = 120.dp), horizontalAlignment = Alignment.End) {
                        Text(label, style = type.bodySmall, color = colors.onSurfaceVariant)
                        Text(
                            lift.band, style = type.labelLarge,
                            color = if (included || secondary == null) colors.secondary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

internal fun LiftRating.performance(): String {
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
private fun GroupSummary(
    group: Muscle,
    estimate: MuscleEstimate?,
    exerciseCount: Int,
    expanded: Boolean,
    personalized: Boolean,
    comparing: Boolean,
    previous: MuscleEstimate?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val weight = estimate?.weight
    val age = estimate?.age
    val best = weight ?: age ?: estimate?.overall
    val hint = when {
        exerciseCount == 0 -> "Browse exercises"
        group == Muscle.OTHER || best == null -> "Individual comparisons"
        weight != null && age != null && weight.exercise != age.exercise -> "${weight.exercise} · ${age.exercise}"
        weight != null && age != null && weight.unit != age.unit -> "${best.exercise} · Two sets"
        personalized && age == null -> "${best.exercise} · Weight only"
        personalized && weight == null -> "${best.exercise} · Age only"
        else -> "${best.exercise}   ${best.performance()}"
    }
    Column(Modifier.widthIn(max = 570.dp).fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(
                role = Role.Button,
                onClickLabel = when {
                    exerciseCount == 0 -> "Browse exercises"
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
                if (comparing && estimate != null) ScoreChange(previous, estimate)
                Text(hint, style = type.bodySmall, color = colors.onSurfaceVariant)
            }
            when {
                estimate != null -> ScoreLabel(estimate)
                exerciseCount == 0 -> Text("Unrated", style = type.labelLarge, color = colors.onSurfaceVariant)
                else -> Text("$exerciseCount rated", style = type.labelLarge)
            }
            Canvas(Modifier.size(16.dp)) {
                val middle = Offset(center.x, size.height * if (expanded) 0.35f else 0.65f)
                val y = size.height - middle.y
                for (x in listOf(0.2f, 0.8f)) {
                    drawLine(colors.onSurfaceVariant, Offset(size.width * x, y), middle, 1.7.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun ScoreLabel(estimate: MuscleEstimate) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.widthIn(max = 140.dp), horizontalAlignment = Alignment.End) {
        Text(estimate.band, style = type.labelLarge, color = colors.secondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("${standardNumber(estimate.score)}/5", style = type.labelMedium, color = colors.onSurfaceVariant)
            Canvas(Modifier.size(68.dp, 5.dp)) {
                val gap = 3.dp.toPx()
                val width = (size.width - gap * 4) / 5
                if (width <= 0f) return@Canvas
                val radius = CornerRadius(size.height / 2)
                repeat(strengthBands.size) { index ->
                    val left = Offset(index * (width + gap), 0f)
                    val part = (estimate.score - index).coerceIn(0.0, 1.0).toFloat()
                    drawRoundRect(colors.outlineVariant, left, Size(width, size.height), radius)
                    if (part > 0) drawRoundRect(colors.secondary, left, Size(width * part, size.height), radius)
                }
            }
        }
    }
}

@Composable
private fun MethodDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How levels work") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Each spoke shows one estimate for a muscle group. SimpleJim averages your best age rating and your best bodyweight rating across all saved workouts. Each counts for half. The two best ratings can come from different lifts.")
                Text("Choose a month or year to see your best levels through that date in your local time zone. All compares each group with its first day of rated sets. Now hides the comparison.")
                Text("Both lines use your current profile. A break from training won’t lower a personal best. A score can change when a second comparison becomes available. Tap a muscle group to see the sets behind each score.")
                Text("Beginner is 1, Novice 2, Intermediate 3, Advanced 4 and Elite 5. Below Beginner counts as 0. A plus marks a half step, so Intermediate+ means 3.5 out of 5. A gap means no eligible set.")
                Text("Strength Level publishes separate tables by age and by bodyweight for each sex. We use the nearest listed values, choosing the lower one in a tie. The combined level is a SimpleJim estimate. Tap a muscle group to see the original comparisons.")
                Text("If only one comparison is available, we use it on its own. Outside both ranges we use overall standards. Each exercise counts toward one primary group. Other lifts have individual comparisons only.")
                Text("Update your profile when your age or weight changes. Your current profile applies to all saved sets. Without a profile, we use overall standards for your selected sex.")
                Text("Singles use the logged weight. For 2–10 reps we estimate your one-rep max with Epley’s formula, weight × (1 + reps ÷ 30).")
                Text("Include the bar for barbell lifts and log one dumbbell for dumbbell lifts. Use 0 lb for bodyweight reps. For weighted pull-ups, chin-ups, dips and muscle-ups we rate only singles because past sets don’t record your bodyweight on that day.")
                Text("Drafts and unreadable workouts are skipped. Your data stays on this device.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
