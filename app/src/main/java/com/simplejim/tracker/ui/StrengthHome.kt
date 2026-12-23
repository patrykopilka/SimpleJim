package com.simplejim.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LiftRating
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.standards.StrengthComparisonDialog
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.StrengthProfile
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
    dashboard: StrengthDashboard?,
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
    val profile = dashboard?.primary
    val ageProfile = dashboard?.age
    var help by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    val active = if (focus == "age" && ageProfile != null) ageProfile else profile
    val secondary = ageProfile.takeIf { focus == null }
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
        if (profile == null || active == null) {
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
        val axes = radarMuscles.map { group ->
            val score = active.byMuscle[group]?.firstOrNull()?.level
            val age = secondary?.byMuscle?.get(group)?.firstOrNull()?.level
            if (active.dimension == "age") RadarAxis(group.label, null, score)
            else RadarAxis(group.label, score, age)
        }
        val measured = axes.count { it.level != null || it.ageLevel != null }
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
                        ProfileHeader(profile, ageProfile, focus, { editing = true }) { selected ->
                            focus = if (focus == selected) null else selected
                        }
                    }
                    StrengthRadar(axes)
                    if (measured == 0) {
                        Text(
                            if (active.ratings.isEmpty() && secondary?.ratings.isNullOrEmpty()) "Your first strength level"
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
        val groups = radarMuscles.sortedByDescending {
            it in active.byMuscle || secondary?.byMuscle?.containsKey(it) == true
        } + Muscle.OTHER
        for (group in groups) {
            val lifts = active.byMuscle[group].orEmpty()
            val ageLifts = secondary?.byMuscle?.get(group).orEmpty()
            val empty = lifts.isEmpty() && ageLifts.isEmpty()
            val open = group == expanded
            item(key = group.name) {
                GroupSummary(group, lifts, open, if (secondary != null) ageLifts else null, active.dimension == "age") {
                    when {
                        empty -> browseGroup = group
                        open -> expanded = null
                        else -> expanded = group
                    }
                }
            }
            if (open && !empty) {
                val exercises = (lifts + ageLifts).map { it.exercise }.distinct()
                items(exercises, key = { "result-$it" }) { name ->
                    LiftDetails(name, active, secondary) { age ->
                        comparingAge = age
                        comparison = name
                    }
                }
                item {
                    TextButton(onClick = { browseGroup = group }) { Text("Browse ${group.label.lowercase()} exercises") }
                }
            }
        }
        val unrated = active.unrated.filterKeys { it !in secondary?.ratings.orEmpty() }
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
    if (profile != null && active != null) {
        if (editing) {
            fun update(value: LifterProfile?) {
                editing = false
                focus = null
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
                    comparingAge = active.dimension == "age" || (it !in active.ratings && it in secondary?.ratings.orEmpty())
                    comparison = it
                },
                onDismiss = { browseGroup = null },
            )
        }
        comparison?.let { name ->
            val exercise = catalog.templates.firstOrNull { it.name == name } ?: return@let
            val result = if (comparingAge && ageProfile != null) ageProfile else active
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileHeader(
    profile: StrengthProfile,
    age: StrengthProfile?,
    focus: String?,
    onEdit: () -> Unit,
    onFocus: (String) -> Unit,
) {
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
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        for (result in listOfNotNull(profile, age)) {
            val isAge = result.dimension == "age"
            val axis = result.ratings.values.firstNotNullOfOrNull { it.referenceAxis }?.let(::standardNumber)
            val label = when {
                result.dimension == "overall" -> "Overall"
                isAge -> if (axis == null) "Age" else "Age $axis"
                else -> if (axis == null) "Bodyweight" else "Weight $axis ${lifter.weightUnit}"
            }
            val color = if (isAge) radarAgeColor() else radarPrimaryColor()
            val legend: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Canvas(Modifier.size(23.dp, 12.dp)) {
                        val pattern = if (isAge) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
                        drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = pattern)
                        drawCircle(color, 4.dp.toPx())
                        if (isAge) drawCircle(androidx.compose.ui.graphics.Color.White, 2.dp.toPx())
                    }
                    Text(label, style = MaterialTheme.typography.labelLarge, color = color)
                }
            }
            if (age == null) legend()
            else FilterChip(
                selected = focus == result.dimension,
                onClick = { onFocus(result.dimension) },
                label = legend,
            )
        }
    }
}

@Composable
private fun LiftDetails(
    name: String,
    primary: StrengthProfile,
    secondary: StrengthProfile?,
    onCompare: (Boolean) -> Unit,
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.widthIn(max = 570.dp).fillMaxWidth()) {
        Column {
            for (result in listOfNotNull(primary, secondary)) {
                val lift = result.ratings[name] ?: continue
                val age = result.dimension == "age"
                val label = when {
                    secondary == null -> lift.band
                    age -> "Age · ${lift.band}"
                    else -> "Weight · ${lift.band}"
                }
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
                    Text(label, style = type.labelMedium, color = if (age) radarAgeColor() else radarPrimaryColor())
                }
            }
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
private fun GroupSummary(
    group: Muscle,
    lifts: List<LiftRating>,
    expanded: Boolean,
    ageLifts: List<LiftRating>?,
    ageOnly: Boolean,
    onClick: () -> Unit,
) {
    val best = lifts.firstOrNull() ?: ageLifts?.firstOrNull()
    val ageBest = ageLifts?.firstOrNull()
    val singleColor = if (ageOnly) radarAgeColor() else MaterialTheme.colorScheme.secondary
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val other = group == Muscle.OTHER
    val hint = when {
        best == null -> "Browse exercises"
        other -> "Individual comparisons"
        ageBest != null && (ageBest.exercise != best.exercise || ageBest.unit != best.unit) ->
            "Weight · ${best.exercise} ${best.performance()}\nAge · ${ageBest.exercise} ${ageBest.performance()}"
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
                other -> Text("${(lifts + ageLifts.orEmpty()).distinctBy { it.exercise }.size} rated", style = type.labelLarge)
                ageLifts != null -> Column(horizontalAlignment = Alignment.End) {
                    Text("Weight · ${lifts.firstOrNull()?.band ?: "Unrated"}", style = type.labelMedium, color = radarPrimaryColor())
                    Text("Age · ${ageBest?.band ?: "Unrated"}", style = type.labelMedium, color = radarAgeColor())
                }
                else -> Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(best.band, style = type.labelLarge, color = singleColor)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(strengthBands.size) { index ->
                            Surface(
                                modifier = Modifier.width(14.dp).height(4.dp),
                                color = if (index < best.level) singleColor else colors.outlineVariant,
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
                Text("Strength Level publishes separate age and bodyweight tables for each sex. We match each to your nearest listed value, choosing the lower one in a tie. The chart shows the two ratings independently. Tap a legend label to focus on it, then tap it again to see both.")
                Text("Update your profile when your age or weight changes. Your current profile applies to all saved sets. Without a profile, we use overall standards for your selected sex.")
                Text("Singles use the logged weight. For 2–10 reps we estimate your one-rep max with Epley’s formula, weight × (1 + reps ÷ 30).")
                Text("Include the bar for barbell lifts and log one dumbbell for dumbbell lifts. Use 0 lb for bodyweight reps. For weighted pull-ups, chin-ups, dips and muscle-ups we rate only singles because past sets don’t record your bodyweight on that day.")
                Text("Drafts and unreadable workouts are skipped. Your data stays on this device.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
