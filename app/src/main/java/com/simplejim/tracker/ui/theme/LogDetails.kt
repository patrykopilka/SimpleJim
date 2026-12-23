package com.simplejim.tracker.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun logBorder(): BorderStroke? {
    val c = MaterialTheme.colorScheme
    return when (LocalDesign.current) {
        Design.Bro -> BorderStroke(2.dp, c.onSurface)
        Design.Wizard -> BorderStroke(1.dp, c.primary.copy(alpha = 0.58f))
        else -> null
    }
}

@Composable
internal fun Modifier.logEdge(): Modifier {
    val c = MaterialTheme.colorScheme
    return when (val design = LocalDesign.current) {
        Design.Bro -> padding(end = 4.dp, bottom = 4.dp).drawBehind {
            drawRoundRect(
                c.onBackground, topLeft = Offset(4.dp.toPx(), 4.dp.toPx()), size = size,
                cornerRadius = CornerRadius(design.radius.dp.toPx()),
            )
        }
        else -> this
    }
}

@Composable
internal fun ExerciseHeading(index: Int, value: String, change: (String) -> Unit, modifier: Modifier) {
    val design = LocalDesign.current
    val c = MaterialTheme.colorScheme
    val heading = when (design) {
        Design.Wizard -> MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
        else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
    }
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value, change,
        modifier = modifier.heightIn(min = 48.dp).onFocusChanged { focused = it.isFocused }
            .semantics {
                heading()
                contentDescription = "Exercise ${index + 1} name"
            },
        singleLine = focused,
        maxLines = if (focused) 1 else 3,
        textStyle = heading.copy(color = c.onSurface),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        decorationBox = { input ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    (index + 1).toString().padStart(2, '0'),
                    style = design.display(if (design == Design.Wizard || design == Design.Kilo) 17 else 23),
                    color = c.secondary,
                )
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text("Name (e.g. Squat)", color = c.onSurfaceVariant)
                    input()
                }
                Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp), tint = if (focused) c.primary else c.onSurfaceVariant)
            }
        },
    )
}

@Composable
internal fun SetLine(
    setNumber: Int,
    description: String,
    weight: String,
    reps: String,
    hasNext: Boolean,
    onWeightChange: (String) -> Unit,
    onRepsChange: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val heading = MaterialTheme.typography.labelMedium
    val gap = Arrangement.spacedBy(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (setNumber == 1) {
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = gap) {
                listOf("Set", "Weight (lb)", "Reps").forEachIndexed { i, label ->
                    Text(label, Modifier.weight(if (i == 0) 0.4f else 1f), style = heading,
                        textAlign = TextAlign.Center, color = c.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            Text(
                setNumber.toString(), Modifier.weight(0.4f), textAlign = TextAlign.Center, fontFamily = FontFamily.SansSerif,
                color = c.onSurfaceVariant, fontWeight = FontWeight.SemiBold,
            )
            NumberCell(Modifier.weight(1f), "$description, weight in pounds", weight, onWeightChange,
                KeyboardType.Decimal, ImeAction.Next)
            NumberCell(Modifier.weight(1f), "$description, reps", reps, onRepsChange,
                KeyboardType.Number, if (hasNext) ImeAction.Next else ImeAction.Done)
        }
    }
}

@Composable
private fun NumberCell(
    modifier: Modifier, description: String, value: String, change: (String) -> Unit,
    keyboard: KeyboardType, action: ImeAction,
) {
    val design = LocalDesign.current
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    var focused by remember { mutableStateOf(false) }
    val field = when {
        focused -> Modifier.background(c.primaryContainer, shape).border(2.dp, c.primary, shape)
        design == Design.Bro -> Modifier.border(1.5.dp, c.onSurface, shape)
        else -> Modifier.background(c.surfaceVariant, shape)
    }
    BasicTextField(
        value, change, singleLine = true,
        modifier = modifier.heightIn(min = 48.dp).then(field)
            .onFocusChanged { focused = it.isFocused }.semantics { contentDescription = description },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = action),
        cursorBrush = SolidColor(c.primary),
        textStyle = MaterialTheme.typography.titleLarge.copy(
            fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp, color = c.onSurface,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", textAlign = TextAlign.Center,
        ),
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                if (value.isEmpty() && !focused) Text("—", color = c.onSurfaceVariant)
                input()
            }
        },
    )
}

@Composable
internal fun LogRule(modifier: Modifier = Modifier) {
    val design = LocalDesign.current
    val c = MaterialTheme.colorScheme
    if (design == Design.Classic || design == Design.Kilo) {
        HorizontalDivider(modifier, color = c.outlineVariant)
        return
    }
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        val u = 1.dp.toPx()
        val start = Offset(0f, center.y)
        val end = Offset(size.width, center.y)
        when (design) {
            Design.Wizard -> {
                val ink = c.primary.copy(alpha = 0.65f)
                drawLine(ink, start, center - Offset(9 * u, 0f), u)
                drawLine(ink, center + Offset(9 * u, 0f), end, u)
                drawPath(Path().apply {
                    moveTo(center.x, center.y - 4 * u)
                    lineTo(center.x + 4 * u, center.y)
                    lineTo(center.x, center.y + 4 * u)
                    lineTo(center.x - 4 * u, center.y)
                    close()
                }, c.primary)
            }
            Design.Bro -> drawLine(c.onSurface, start, end, 2 * u)
            Design.Rat -> {
                drawLine(c.outlineVariant, start, end, u)
                drawLine(c.secondary, start, start + Offset(24 * u, 0f), 3 * u)
            }
            else -> Unit
        }
    }
}
