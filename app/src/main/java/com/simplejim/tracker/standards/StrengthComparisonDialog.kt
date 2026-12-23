package com.simplejim.tracker.standards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
internal fun StrengthComparisonDialog(
    name: String,
    source: List<StandardRow>,
    load: LoadConvention = LoadConvention.TOTAL,
    saved: LiftRating? = null,
    referenceSex: String = "M",
    dashboard: StrengthDashboard? = null,
    initialDimension: String = "overall",
    onDismiss: () -> Unit,
) {
    val rows = remember(source, load) {
        source.filter { it.isUsable() && (it.unit != "ratio" || load != LoadConvention.NONE) }.distinct()
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.systemBarsPadding().imePadding().padding(12.dp)
                .widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 680.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Strength standards",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.semantics { contentDescription = "Close comparison" },
                    ) { Text("Close") }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(
                        "Benchmarks from the Strength Level community. Your input stays in this comparison.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (rows.isEmpty()) {
                        Text("No standards are available for this exercise.")
                    } else {
                        ComparisonForm(name, rows, load, saved?.takeIf { it.exercise == name }, referenceSex, dashboard, initialDimension)
                    }
                }
            }
        }
    }
}

private fun LiftRating.valueFor(target: String): BigDecimal? = when {
    unit == target -> value
    unit == "lb" && target == "ratio" -> value
    unit == "lb" && target == "kg" -> LifterProfile.convertWeight(value, "lb", "kg")
    unit == "load-lb" && target == "load-kg" -> LifterProfile.convertWeight(value, "lb", "kg")
    else -> null
}

private fun LiftRating.sourceLabel(): String {
    val kind = when {
        unit == "reps" -> "Logged reps"
        estimated -> "Estimated 1RM"
        else -> "Logged single"
    }
    return "$kind · $sourceName · ${standardNumber(weightLb)} lb × $reps"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparisonForm(
    name: String,
    rows: List<StandardRow>,
    load: LoadConvention,
    original: LiftRating?,
    referenceSex: String,
    dashboard: StrengthDashboard?,
    initialDimension: String,
) {
    val lifter = dashboard?.primary?.lifter
    val winners = listOfNotNull(dashboard?.primary, dashboard?.age).associate { it.dimension to it.ratings[name] }
    var sourceDimension by rememberSaveable(name, initialDimension) { mutableStateOf(initialDimension) }
    val saved = winners[sourceDimension] ?: original
    val availableSexes = sexes.filter { sex -> rows.any { it.sex == sex } }
    var sexChoice by rememberSaveable(name, referenceSex) { mutableStateOf(referenceSex) }
    val sex = sexChoice.takeIf { it in availableSexes } ?: availableSexes.first()
    val availableUnits = units.filter { unit -> rows.any { it.sex == sex && it.unit == unit } }
    val originalUnit = saved?.unit ?: availableUnits.first()
    var unitChoice by rememberSaveable(name, original?.unit, initialDimension, lifter) {
        mutableStateOf(
            if (lifter != null && initialDimension == "bodyweight") comparisonUnit(originalUnit, lifter.weightUnit)
            else originalUnit,
        )
    }
    val savedUnit = availableUnits.firstOrNull { it == saved?.unit }
        ?: availableUnits.firstOrNull { saved?.valueFor(it) != null }
    val unit = unitChoice.takeIf { it in availableUnits } ?: savedUnit ?: availableUnits.first()
    val choices = rows.filter { it.sex == sex && it.unit == unit }
    val groups = dimensions.filter { group -> choices.any { it.dimension == group } }
    var groupChoice by rememberSaveable(name, initialDimension) { mutableStateOf(initialDimension) }
    val dimension = groupChoice.takeIf { it in groups } ?: groups.first()
    val references = choices.filter { it.dimension == dimension }
    val weightUnits = references.map { it.bodyweightUnit }.distinct()
    var bodyweightChoice by rememberSaveable(name, lifter) { mutableStateOf(lifter?.weightUnit ?: "lb") }
    val bodyweightUnit = bodyweightChoice.takeIf { it in weightUnits } ?: weightUnits.first()
    val groupRows = references.filter { it.bodyweightUnit == bodyweightUnit }
    val automatic = groupRows.profileRow(dimension, lifter?.takeIf { it.sex == sex })?.axis
    var axis by rememberSaveable(name, sex, unit, dimension, bodyweightUnit, automatic) { mutableStateOf(automatic) }
    // An intentionally cleared field is still a manual edit. Only null follows the saved set.
    var manualInput by rememberSaveable(name, unit, saved) { mutableStateOf<String?>(null) }
    val savedValue = saved?.valueFor(unit)
    val usingSaved = manualInput == null && savedValue != null
    val displayValue = if (saved?.estimated == true && savedValue != null && savedValue.stripTrailingZeros().scale() > 3) {
        savedValue.setScale(3, RoundingMode.DOWN).takeIf { it.signum() != 0 } ?: savedValue
    } else savedValue
    val input = manualInput ?: displayValue?.stripTrailingZeros()?.toPlainString().orEmpty()
    val ratioUnit = if (savedValue != null) "lb" else lifter?.weightUnit
    val profileMass = if (unit == "ratio" && ratioUnit != null) lifter?.weightIn(ratioUnit) else null
    var weightOverride by rememberSaveable(name, unit, profileMass) { mutableStateOf<String?>(null) }
    val weightInput = weightOverride ?: profileMass?.setScale(3, RoundingMode.HALF_UP)
        ?.stripTrailingZeros()?.toPlainString().orEmpty()

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in availableSexes) {
            val label = if (option == "M") "Male" else "Female"
            if (availableSexes.size == 1) {
                Text(label, modifier = Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.labelLarge)
            } else {
                FilterChip(
                    selected = sex == option,
                    onClick = { sexChoice = option },
                    label = { Text(label) },
                )
            }
        }
        if (availableUnits.size > 1) {
            for (option in availableUnits) {
                val title = when {
                    option.isSignedLoad() -> "1RM ${option.substringAfter('-')}"
                    option == "ratio" -> "Ratio"
                    else -> option
                }
                FilterChip(selected = unit == option, onClick = { unitChoice = option }, label = { Text(title) })
            }
        }
    }
    // A saved set may have peers in a different unit, such as a metric weight row
    // and an age row in pounds. Both must remain reachable directly.
    val followDashboard = lifter != null && usingSaved && sex == lifter.sex && unit != "ratio"
    val visibleGroups = if (followDashboard) dimensions.filter { it in groups || winners[it] != null } else groups
    if (visibleGroups.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (group in visibleGroups) {
                FilterChip(
                    selected = dimension == group,
                    onClick = {
                        groupChoice = group
                        // Automatically follow the dashboard's unit when switching the saved set
                        // between tables. Manual measurements stay in the user's chosen unit.
                        if (followDashboard && lifter != null && group != "overall") {
                            // For e.g. pull-ups, reps can win one table and added load the other.
                            sourceDimension = group
                            val target = if (group == "bodyweight") lifter.weightUnit else "lb"
                            val matchingUnit = comparisonUnit(winners[group]?.unit ?: unit, target)
                            if (matchingUnit in availableUnits) unitChoice = matchingUnit
                            bodyweightChoice = lifter.weightUnit
                        }
                    },
                    label = { Text(group.replaceFirstChar { it.uppercase() }) },
                )
            }
        }
    }
    if (dimension == "bodyweight" && weightUnits.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in weightUnits) {
                FilterChip(
                    selected = bodyweightUnit == option,
                    onClick = { bodyweightChoice = option },
                    label = { Text("Bodyweight in $option") },
                )
            }
        }
    }
    if (dimension != "overall") {
        AxisSelector(
            dimension = dimension,
            unit = bodyweightUnit,
            values = groupRows.mapNotNull { it.axis }.distinct().sorted(),
            selected = axis,
            onSelect = { axis = it },
        )
    }
    val isRatio = unit == "ratio"
    val loadUnit = when {
        !isRatio -> unit
        ratioUnit != null -> ratioUnit
        else -> "kg or lb"
    }
    val label = when (unit) {
        "reps" -> "Reps"
        "sec" -> "Duration (seconds)"
        "load-lb", "load-kg" -> "1RM load adjustment (${unit.substringAfter('-')})"
        else -> when (load) {
            LoadConvention.CARRY -> "Per hand over 20 m ($loadUnit)"
            LoadConvention.DUMBBELL -> "1RM per dumbbell ($loadUnit)"
            LoadConvention.BAR -> "1RM including bar ($loadUnit)"
            else -> "1RM ($loadUnit)"
        }
    }
    if (usingSaved && saved != null) {
        Text(saved.sourceLabel(), style = MaterialTheme.typography.labelLarge)
        if (displayValue != savedValue) {
            Text("The comparison uses the full estimate.", style = MaterialTheme.typography.bodySmall)
        }
    } else if (savedUnit != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Manual comparison", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = {
                manualInput = null
                if (savedValue == null) unitChoice = savedUnit
            }) { Text("Use saved set") }
        }
    }
    if (isRatio && savedValue == null) {
        Text("Use the same unit for load and bodyweight.", style = MaterialTheme.typography.bodySmall)
    } else if (unit.isSignedLoad()) {
        Text(
            "Enter a negative number for assistance, 0 for bodyweight or a positive number for extra weight.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val measurement = if (usingSaved) savedValue else comparisonValue(input, unit)
    val bodyweight = when {
        !isRatio -> BigDecimal.ONE
        weightOverride == null -> profileMass
        else -> comparisonValue(weightInput, unit)
    }
    MeasurementField(input, label, unit, measurement == null, next = isRatio) { manualInput = it }
    if (isRatio) {
        val weightLabel = if (ratioUnit == null) "Bodyweight (same unit)" else "Bodyweight ($ratioUnit)"
        MeasurementField(weightInput, weightLabel, unit, bodyweight == null) { weightOverride = it }
    }
    val row = groupRows.singleOrNull { it.axis == axis }
    if (row != null) {
        val band = highestBand(measurement, row.levels, signedLoad = unit.isSignedLoad(), bodyweight = bodyweight)
        if (measurement != null && bodyweight != null) {
            if (isRatio) {
                Text(
                    "Load ${displayRatio(measurement, bodyweight)}",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Text(
                text = when {
                    row.levels.last() == null -> "All thresholds are below one rep. No distinct level is available."
                    band == null -> "Below the Beginner threshold"
                    else -> "Meets the $band threshold"
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        ThresholdTable(row, band)
    } else if (dimension != "overall" && axis == null) {
        Text("Select a listed $dimension to see the thresholds.", style = MaterialTheme.typography.bodyMedium)
    } else {
        Text("No unique set of thresholds is available for this selection.")
    }
}

@Composable
private fun MeasurementField(
    input: String,
    label: String,
    unit: String,
    missing: Boolean,
    next: Boolean = false,
    onChange: (String) -> Unit,
) {
    val invalid = input.isNotEmpty() && missing
    OutlinedTextField(
        value = input,
        onValueChange = { if (it.length <= MAX_COMPARISON_LENGTH) onChange(it) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) {
            {
                Text(
                    when {
                        unit == "reps" -> "Enter a positive whole number."
                        unit.isSignedLoad() -> "Enter a number, such as −5, 0 or +10."
                        else -> "Enter a number above zero."
                    },
                )
            }
        } else null,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = when {
                unit == "reps" -> KeyboardType.Number
                // Some decimal keyboards omit the minus key.
                unit.isSignedLoad() -> KeyboardType.Text
                else -> KeyboardType.Decimal
            },
            imeAction = if (next) ImeAction.Next else ImeAction.Done,
        ),
    )
}

@Composable
private fun AxisSelector(
    dimension: String,
    unit: String,
    values: List<Double>,
    selected: Double?,
    onSelect: (Double) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val suffix = when {
        dimension == "age" -> "years"
        unit == "kg" -> "kg"
        else -> "lb"
    }
    fun label(value: Double) = "${standardNumber(value)} $suffix"
    Box {
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                focus.clearFocus()
                expanded = true
            },
        ) {
            Text(if (selected == null) "Select $dimension ($suffix)" else "Change $dimension · ${label(selected)}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (value in values) {
                DropdownMenuItem(
                    text = { Text(label(value)) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThresholdTable(row: StandardRow, band: String?) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider()
    strengthBands.forEachIndexed { index, label ->
        val reached = band == label
        Surface(
            color = if (reached) colors.secondaryContainer else colors.surface,
            contentColor = if (reached) colors.onSecondaryContainer else colors.onSurface,
            shape = MaterialTheme.shapes.small,
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                Text(
                    row.levels[index]?.let {
                        val sign = if (row.unit.isSignedLoad() && it > 0) "+" else ""
                        if (row.unit == "ratio") "${BigDecimal.valueOf(it).setScale(2).toPlainString()}× bodyweight"
                        else "$sign${standardNumber(it)} ${row.unit.removePrefix("load-")}"
                    } ?: "< 1 rep",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
