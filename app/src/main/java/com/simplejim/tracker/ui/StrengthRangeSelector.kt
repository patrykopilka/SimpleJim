package com.simplejim.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.LocalDesign

private val datedRanges = listOf(
    null to "Now",
    StrengthRange.ONE_MONTH to "1M",
    StrengthRange.THREE_MONTHS to "3M",
    StrengthRange.SIX_MONTHS to "6M",
    StrengthRange.ONE_YEAR to "1Y",
    StrengthRange.FIVE_YEARS to "5Y",
)
private val groupRanges = datedRanges + (StrengthRange.ALL_TIME to "All")

@Composable
internal fun StrengthRangeSelector(
    selected: StrengthRange?,
    includeAllTime: Boolean = true,
    onSelect: (StrengthRange?) -> Unit,
) {
    // Only the strength radar can compare each group against a different first day.
    val ranges = if (includeAllTime) groupRanges else datedRanges
    val classic = LocalDesign.current == Design.Classic
    val colors = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelLarge
    val minSegmentWidth = with(LocalDensity.current) { maxOf(44.dp, label.fontSize.toDp() * 2.5f + 8.dp) }
    val scroll = rememberScrollState()
    val overflow = scroll.maxValue
    LaunchedEffect(selected, overflow) {
        // Keep the selected segment visible after restoration or a change in available width.
        if (overflow in 1 until Int.MAX_VALUE) {
            val index = ranges.indexOfFirst { it.first == selected }
            scroll.scrollTo(overflow * index / ranges.lastIndex)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(if (classic) RoundedCornerShape(14.dp) else MaterialTheme.shapes.medium).background(colors.surfaceVariant),
    ) {
        Row(
            Modifier.horizontalScroll(scroll).width(maxOf(maxWidth, minSegmentWidth * ranges.size)).selectableGroup(),
        ) {
            ranges.forEach { (range, text) ->
                val active = selected == range
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(range) })
                        .semantics { contentDescription = range?.label ?: "Current only" }
                        .padding(3.dp)
                        .background(if (active) colors.secondary else Color.Transparent,
                            if (classic) RoundedCornerShape(11.dp) else MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text,
                        style = label,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) colors.onSecondary else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
