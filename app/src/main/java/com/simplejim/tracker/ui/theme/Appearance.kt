package com.simplejim.tracker.ui.theme

import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

internal enum class Appearance(val key: String, val label: String) {
    System("system", "Follow system"),
    Light("light", "Light"),
    Dark("dark", "Dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }
}

internal class AppearanceSettings(private val preferences: SharedPreferences) {
    var current by mutableStateOf(readAppearance())
        private set

    private fun readAppearance(): Appearance {
        val key = preferences.all["theme"]
        return Appearance.entries.firstOrNull { it.key == key } ?: Appearance.System
    }

    fun select(appearance: Appearance) {
        preferences.edit().putString("theme", appearance.key).apply()
        current = appearance
    }
}

@Composable
internal fun AppearanceButton(appearance: Appearance, onSelect: (Appearance) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    IconButton(
        onClick = { open = true },
        modifier = Modifier.semantics {
            contentDescription = "Appearance"
            stateDescription = appearance.label
        },
    ) {
        Canvas(Modifier.size(24.dp)) {
            val width = 1.8.dp.toPx()
            val radius = 5.75.dp.toPx()
            drawCircle(ink, radius, style = Stroke(width))
            drawArc(
                color = ink, startAngle = -90f, sweepAngle = 180f, useCenter = true,
                topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2),
            )
            repeat(8) { i ->
                rotate(i * 45f) {
                    drawLine(
                        ink, center - Offset(0f, 8.75.dp.toPx()), center - Offset(0f, 10.5.dp.toPx()),
                        strokeWidth = width, cap = StrokeCap.Round,
                    )
                }
            }
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Appearance") },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    for (option in Appearance.entries) {
                        val selected = option == appearance
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = {
                                        open = false
                                        onSelect(option)
                                    },
                                ).padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            RadioButton(selected, onClick = null)
                            Text(option.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}
