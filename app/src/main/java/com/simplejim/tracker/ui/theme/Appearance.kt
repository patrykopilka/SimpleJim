package com.simplejim.tracker.ui.theme

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.data.AppearancePreferences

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

internal class AppearanceSettings(private val preferences: AppearancePreferences) {
    constructor(preferences: SharedPreferences) : this(AppearancePreferences(preferences))

    var current by mutableStateOf(readAppearance())
        private set

    var design by mutableStateOf(Design.fromKey(preferences.designKey))
        private set

    fun selectDesign(value: Design) {
        preferences.saveDesign(value.key)
        design = value
    }

    private fun readAppearance(): Appearance {
        val key = preferences.themeKey
        return Appearance.entries.firstOrNull { it.key == key } ?: Appearance.System
    }

    fun select(appearance: Appearance) {
        preferences.saveTheme(appearance.key)
        current = appearance
    }
}

@Composable
internal fun AppearanceButton(
    appearance: Appearance,
    onDesignChange: (Design) -> Unit,
    onSelect: (Appearance) -> Unit,
) {
    val design = LocalDesign.current
    var open by rememberSaveable { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    IconButton(
        onClick = { open = true },
        modifier = Modifier.semantics {
            contentDescription = "Appearance"
            stateDescription = "${design.label}, ${appearance.label}"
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
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(12.dp),
                shape = RoundedCornerShape(22.dp),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Appearance", Modifier.weight(1f), style = SimpleJimTypography.titleLarge)
                        TextButton(onClick = { open = false }) { Text("Cancel") }
                    }
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ModeChoices(appearance) {
                            open = false
                            onSelect(it)
                        }
                        Text("Theme", style = SimpleJimTypography.titleMedium)
                        DesignChoices(design) {
                            open = false
                            onDesignChange(it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeChoices(selected: Appearance, choose: (Appearance) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val stacked = maxWidth < 310.dp * LocalDensity.current.fontScale
        val items: @Composable () -> Unit = {
            for (option in Appearance.entries) {
                Row(
                    modifier = Modifier.heightIn(min = 48.dp).selectable(
                        selected = option == selected,
                        role = Role.RadioButton,
                        onClick = { choose(option) },
                    ).padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RadioButton(option == selected, onClick = null)
                    Text(option.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (stacked) Column { items() }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { items() }
    }
}

@Composable
private fun DesignChoices(selected: Design, choose: (Design) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = if (maxWidth < 310.dp * LocalDensity.current.fontScale) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in Design.entries.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in row) {
                        val swatch = item.colors(dark)
                        val active = item == selected
                        Surface(
                            modifier = Modifier.weight(1f).selectable(
                                selected = active, role = Role.RadioButton, onClick = { choose(item) },
                            ),
                            shape = RoundedCornerShape(12.dp),
                            color = swatch.background,
                            border = if (active) BorderStroke(2.dp, swatch.primary)
                                else BorderStroke(1.dp, swatch.outlineVariant),
                        ) {
                            Row(
                                Modifier.heightIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                DesignMark(item, swatch.primary, Modifier.size(38.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        item.label, color = swatch.onSurface, style = SimpleJimTypography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Canvas(Modifier.size(32.dp, 7.dp)) {
                                        listOf(swatch.primary, swatch.secondary, swatch.tertiary).distinct()
                                            .forEachIndexed { i, color ->
                                                drawCircle(color, size.height / 2, Offset((4 + i * 11).dp.toPx(), center.y))
                                            }
                                    }
                                }
                                if (active) RadioButton(true, onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = swatch.primary))
                            }
                        }
                    }
                }
            }
        }
    }
}
