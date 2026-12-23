package com.simplejim.tracker.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplejim.tracker.R
import com.simplejim.tracker.SimpleJimTab

@Composable
internal fun DesignMark(design: Design, primary: Color, modifier: Modifier) {
    val resource = design.mark ?: return
    Image(
        painterResource(resource), contentDescription = null, modifier = modifier,
        colorFilter = if (design == Design.Kilo) ColorFilter.tint(primary) else null,
    )
}

@Composable
internal fun Masthead(
    selected: SimpleJimTab,
    keyboardVisible: Boolean,
    select: (SimpleJimTab) -> Unit,
    appearanceButton: @Composable () -> Unit,
) {
    val design = LocalDesign.current
    val c = MaterialTheme.colorScheme
    val kilo = design == Design.Kilo
    val titleColor = if (design == Design.Wizard) c.primary else c.onBackground
    val appName = stringResource(R.string.app_name)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Shorten only the fixed masthead while typing. The log itself stays scrollable.
        val small = keyboardVisible || maxHeight < 480.dp
        val width = maxWidth / LocalDensity.current.fontScale
        val font = when {
            width < 210.dp -> 16
            small || width < 280.dp -> 20
            width < 350.dp -> design.wordmarkSize * 4 / 5
            else -> design.wordmarkSize
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = if (small) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (kilo) 6.dp else 9.dp),
        ) {
            if (width >= 230.dp) {
                val size = when {
                    small -> 38.dp
                    kilo -> 44.dp
                    else -> 64.dp
                }
                DesignMark(design, c.primary, Modifier.size(size))
            }
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    Text(
                        text = appName.substringBefore(" "),
                        style = design.display(font),
                        color = titleColor,
                        modifier = Modifier.semantics { heading() }
                            .rotate(if (design == Design.Rat || design == Design.Bro) -3f else 0f),
                    )
                    if (' ' in appName && !small) {
                        Text(appName.substringAfter(" "), style = MaterialTheme.typography.labelSmall,
                            color = c.onSurfaceVariant)
                    }
                }
                if (!kilo) Signature(design, Modifier.weight(1f).height(36.dp))
            }
            appearanceButton()
        }
    }

    AppTabs(selected, select, Modifier.padding(top = if (keyboardVisible || kilo) 0.dp else 6.dp))
}

@Composable
internal fun AppTabs(selected: SimpleJimTab, select: (SimpleJimTab) -> Unit, modifier: Modifier = Modifier) {
    val design = LocalDesign.current
    val c = MaterialTheme.colorScheme
    val underline = design == Design.Kilo || design == Design.Classic
    val solid = design == Design.Bro || design == Design.Rat
    val tabs = SimpleJimTab.entries
    val style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val widest = tabs.maxOf { measurer.measure(it.name, style).size.width }
    val tabWidth = with(LocalDensity.current) { maxOf(48.dp, widest.toDp() + 14.dp) }
    val scroll = rememberScrollState()
    val overflow = scroll.maxValue
    val viewport = scroll.viewportSize
    LaunchedEffect(selected, overflow, viewport) {
        if (overflow in 1 until Int.MAX_VALUE) {
            val center = (viewport + overflow) * (tabs.indexOf(selected) + 0.5f) / tabs.size
            scroll.scrollTo((center - viewport / 2f).toInt().coerceIn(0, overflow))
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        Row(
            Modifier.horizontalScroll(scroll).width(maxOf(maxWidth, tabWidth * tabs.size)).selectableGroup(),
        ) {
            for (tab in tabs) {
                val active = tab == selected
                val fill = if (active && solid) c.primary else Color.Transparent
                val label = when {
                    active && solid -> c.onPrimary
                    active -> c.primary
                    else -> c.onSurfaceVariant
                }
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(active, role = Role.Tab, onClick = { select(tab) })
                        .padding(if (underline) 0.dp else 4.dp)
                        .background(fill, design.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tab.name, color = label, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        style = style, maxLines = 1, softWrap = false,
                    )
                    if (active && underline) {
                        Box(Modifier.align(Alignment.BottomCenter).width(42.dp).height(3.dp).background(c.primary))
                    }
                    if (active && design == Design.Wizard) {
                        Canvas(Modifier.align(Alignment.BottomCenter).width(48.dp).height(6.dp)) {
                            drawLine(label, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
                            drawPath(Path().apply {
                                moveTo(center.x, 0f)
                                lineTo(center.x + center.y, center.y)
                                lineTo(center.x, size.height)
                                lineTo(center.x - center.y, center.y)
                                close()
                            }, label)
                        }
                    }
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.align(Alignment.BottomCenter),
            color = if (design == Design.Bro) c.onBackground else c.outlineVariant,
            thickness = if (design == Design.Bro) 2.dp else 1.dp,
        )
    }
}

/** Small details in the spare space between the wordmark and the appearance control. */
@Composable
private fun Signature(design: Design, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Canvas(modifier) {
        val u = 1.dp.toPx()
        val w = size.width / u
        if (w < 30) return@Canvas
        when (design) {
            Design.Bro -> {
                repeat((w / 5).toInt()) { x ->
                    val f = 1 - x * 5f / w
                    repeat(6) { y ->
                        drawCircle(c.primary.copy(alpha = 0.66f), u * 1.65f * f,
                            Offset((2 + x * 5 + (y % 2) * 2) * u, (6 + y * 5) * u))
                    }
                }
            }
            Design.Wizard -> {
                fun star(x: Float, y: Float, r: Float) {
                    val a = x * size.width
                    val b = y * size.height
                    val h = r * u
                    val points = Path().apply {
                        moveTo(a - h, b)
                        quadraticBezierTo(a, b, a, b - h * 1.4f)
                        quadraticBezierTo(a, b, a + h, b)
                        quadraticBezierTo(a, b, a, b + h * 1.4f)
                        quadraticBezierTo(a, b, a - h, b)
                    }
                    drawPath(points, c.primary)
                }
                star(0.22f, 0.65f, 3f)
                star(0.56f, 0.31f, 5.5f)
                star(0.86f, 0.66f, 1.8f)
            }
            Design.Rat -> {
                repeat(4) { i ->
                    val x = center.x + (i * 6 - 9) * u
                    drawLine(c.primary, Offset(x + 2 * u, (7 + i % 2) * u), Offset(x - 3 * u, (29 - i % 3) * u), 2.6f * u)
                }
                drawLine(c.tertiary, center + Offset(-15f, 7f) * u, center + Offset(15f, -6f) * u, 3 * u)
            }
            else -> Unit
        }
    }
}
