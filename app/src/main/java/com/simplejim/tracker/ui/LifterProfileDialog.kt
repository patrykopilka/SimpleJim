package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.standards.LifterProfile
import java.math.RoundingMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LifterProfileDialog(
    current: LifterProfile?,
    referenceSex: String,
    onSave: (LifterProfile) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var sex by rememberSaveable(current) { mutableStateOf(current?.sex ?: referenceSex) }
    var age by rememberSaveable(current) { mutableStateOf(current?.age?.toString().orEmpty()) }
    var unit by rememberSaveable(current) { mutableStateOf(current?.weightUnit ?: "lb") }
    var confirming by rememberSaveable(current) { mutableStateOf(false) }

    // Convert from the last entry each time so toggling units never compounds rounding.
    var enteredUnit by rememberSaveable(current) { mutableStateOf(unit) }
    var enteredWeight by rememberSaveable(current) {
        mutableStateOf(current?.weight?.stripTrailingZeros()?.toPlainString().orEmpty())
    }
    val weight = if (unit == enteredUnit) enteredWeight else {
        LifterProfile.parseWeight(enteredWeight)?.let {
            LifterProfile.convertWeight(it, enteredUnit, unit)
                .setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        } ?: enteredWeight
    }
    val draft = LifterProfile.parse(sex, age, weight, unit)
    val ageError = age.isNotEmpty() && LifterProfile.parseAge(age) == null
    val weightError = weight.isNotEmpty() && LifterProfile.parseWeight(weight) == null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val focus = LocalFocusManager.current
        val weightFocus = remember { FocusRequester() }
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        Surface(
            modifier = Modifier.systemBarsPadding().imePadding().padding(12.dp)
                .widthIn(max = 480.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Lifter profile", Modifier.semantics { heading() }, style = type.titleLarge)
                Text(
                    "Home and Athlete use your current age, sex and weight to score lifts and runs, including earlier workouts. Your profile stays on this device.",
                    style = type.bodyMedium, color = colors.onSurfaceVariant,
                )
                ProfileChoices("Sex", listOf("M" to "Male", "F" to "Female"), sex) { sex = it }
                OutlinedTextField(
                    value = age,
                    onValueChange = { if (it.length <= 32) age = it },
                    label = { Text("Age (years)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = ageError,
                    supportingText = if (ageError) {
                        { Text("Use a whole number from 1 to 120.") }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { weightFocus.requestFocus() }),
                )
                ProfileChoices("Weight unit", listOf("lb" to "lb", "kg" to "kg"), unit) { unit = it }
                OutlinedTextField(
                    value = weight,
                    onValueChange = {
                        if (it != weight && it.length <= 32) {
                            enteredWeight = it
                            enteredUnit = unit
                        }
                    },
                    label = { Text("Bodyweight ($unit)") },
                    modifier = Modifier.fillMaxWidth().focusRequester(weightFocus),
                    singleLine = true,
                    isError = weightError,
                    supportingText = if (weightError) {
                        { Text("Enter a positive weight with up to 4 digits and 3 decimal places.") }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                )
                draft?.scoringNote()?.let { note ->
                    Text(
                        note,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = type.bodyMedium, color = colors.onSurfaceVariant,
                    )
                }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = draft != null,
                    onClick = { draft?.let(onSave) },
                ) { Text("Save profile") }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    if (current != null) {
                        TextButton(onClick = {
                            focus.clearFocus()
                            confirming = true
                        }) { Text("Remove profile", color = colors.error) }
                    }
                }
            }
        }
    }
    if (confirming && current != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Remove profile?") },
            text = { Text("Scores on Home and Athlete will be hidden. Any saved VO₂ max reading will be removed. Your workouts and personal records will stay available.") },
            confirmButton = {
                TextButton(onClick = onRemove) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep profile") } },
        )
    }
}

internal fun LifterProfile.scoringNote(): String? {
    if (age < 18) return "Under 18, only personal progress is available."
    val limits = if (sex == "M") 55.0..160.0 else 43.0..135.0
    val kg = weightIn("kg").toDouble()
    return listOfNotNull(
        if (age > 77) "Strength benchmarks use the age 77 factor." else null,
        if (kg !in limits) "Strength benchmarks use ${kg.coerceIn(limits).toInt()} kg. Total loads still use your entered weight." else null,
    ).joinToString(" ").ifEmpty { null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileChoices(
    label: String,
    choices: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            modifier = Modifier.widthIn(min = 96.dp).align(Alignment.CenterVertically),
            style = MaterialTheme.typography.labelLarge,
        )
        for ((value, title) in choices) {
            FilterChip(selected = selected == value, onClick = { onSelect(value) }, label = { Text(title) })
        }
    }
}
