package com.simplejim.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.LocalDesign
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.util.Locale

@Composable
internal fun WorkoutDateField(
    date: LocalDate?,
    onDateChange: (LocalDate?) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val isToday = date == null || date == today
    val formatted = (date ?: today).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    val classic = LocalDesign.current == Design.Classic
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (classic) RoundedCornerShape(14.dp) else MaterialTheme.shapes.small,
        color = if (isToday) colors.surfaceVariant else colors.secondaryContainer,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Choose workout date") {
                        picking = true
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Outlined.DateRange, contentDescription = null, tint = colors.secondary)
                Column(Modifier.weight(1f)) {
                    if (classic) Text("Workout date", style = type.labelMedium, color = colors.onSurfaceVariant)
                    Text(
                        when {
                            isToday -> "Today · $formatted"
                            date != null && date < today -> "Backdated · $formatted"
                            else -> formatted
                        },
                        style = type.titleSmall, color = colors.onSurface,
                    )
                }
                if (isToday) Text("Change", style = type.labelLarge, color = colors.secondary)
            }
            if (!isToday) {
                TextButton(onClick = { onDateChange(null) }, enabled = enabled, modifier = Modifier.padding(end = 4.dp)) {
                    Text("Today")
                }
            }
        }
    }
    if (picking && enabled) key(today) {
        PastDateDialog(
            title = "Workout date",
            initial = date ?: today,
            today = today,
            onDismiss = { picking = false },
            onSelect = {
                picking = false
                onDateChange(it.takeUnless { day -> day == today })
            },
        )
    }
}

// Material represents a calendar day as midnight UTC. Interpreting this instant
// in the device zone would shift dates back a day west of Greenwich.
private fun LocalDate.pickerMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PastDateDialog(
    title: String,
    initial: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
    earliest: LocalDate = LocalDate.of(1970, 1, 1),
) {
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < 360 || configuration.screenHeightDp < 560 ||
        configuration.fontScale > 1.3f
    val validDays = remember(earliest, today) {
        val first = earliest.pickerMillis()
        val last = today.pickerMillis()
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in first..last
        }
    }
    var typing by rememberSaveable { mutableStateOf(compact) }
    var digits by rememberSaveable { mutableStateOf("") }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.coerceIn(earliest, today).pickerMillis(),
        yearRange = earliest.year..today.year,
        selectableDates = validDays,
    )
    // The built-in text mode can coerce impossible dates to the last day of
    // the month. Keep numeric input separate until it forms a strict date.
    val locale = configuration.locales[0]
    val pattern = remember(locale) {
        val order = android.text.format.DateFormat.getBestDateTimePattern(locale, "yyyyMMdd")
            .filter { it in "yMd" }.toList().distinct()
        order.joinToString("") { if (it == 'y') "uuuu" else it.toString().repeat(2) }
    }
    val parser = remember(pattern) { DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT) }
    val typed = if (digits.length == 8) runCatching { LocalDate.parse(digits, parser) }.getOrNull() else null
    val selection = if (typing) typed else state.selectedDateMillis?.let {
        Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate()
    }
    val valid = selection != null && selection in earliest..today
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { if (selection != null && valid) onSelect(selection) },
            ) { Text("Set date") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = {
                    if (typing && valid && selection != null) {
                        state.selectedDateMillis = selection.pickerMillis()
                        state.displayedMonthMillis = selection.pickerMillis()
                    }
                    typing = !typing
                    digits = ""
                }) { Text(if (typing) "Calendar" else "Type date") }
            }
            if (typing) {
                val hint = pattern.replace('u', 'Y').replace('d', 'D')
                val error = when {
                    digits.length < 8 -> null
                    typed == null -> "Enter a valid date."
                    typed.year < 1970 -> "Choose a date in 1970 or later."
                    typed < earliest -> "Choose ${earliest.display()} or later."
                    typed > today -> "Choose today or an earlier date."
                    else -> null
                }
                OutlinedTextField(
                    value = digits,
                    onValueChange = { input ->
                        val next = input.filter(Char::isDigit).map { it.digitToInt() }.joinToString("")
                        if (next.length <= 8) digits = next
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(hint) },
                    supportingText = {
                        Text(error ?: typed?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
                            ?: "Enter eight digits, including the year.")
                    },
                    singleLine = true,
                    isError = error != null,
                )
            } else {
                Text(
                    selection?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) ?: "Choose a date",
                    Modifier.padding(start = 24.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                DatePicker(state = state, title = null, headline = null, showModeToggle = false)
            }
        }
    }
}
