package com.simplejim.tracker.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplejim.tracker.R

internal val LocalDesign = staticCompositionLocalOf { Design.Default }

// The display faces are reserved for short headings. Keep forms and set values in a reading face.
internal enum class Design(
    val key: String,
    val label: String,
    @DrawableRes val mark: Int?,
    val face: FontFamily,
    val wordmarkSize: Int,
    val radius: Int,
    val cut: Boolean = false,
) {
    Kilo("kilo", "Kilo", R.drawable.mark_kilo, FontFamily.SansSerif, 27, 12),
    Bro("broscience", "Bro Science", R.drawable.mark_broscience, FontFamily(Font(R.font.bangers)), 42, 8),
    Wizard("wizard", "Wizard Lifter", R.drawable.mark_wizard, FontFamily(Font(R.font.uncialantiqua)), 28, 12, true),
    Rat("rat", "Gym Rat", R.drawable.mark_rat, FontFamily(Font(R.font.permanentmarker)), 33, 6),
    Classic("classic", "Original", null, FontFamily.Default, 22, 16);

    companion object {
        val Default = Kilo
        fun fromKey(value: Any?): Design = entries.firstOrNull { it.key == value } ?: Default
    }

    fun shape(size: Int) = if (cut) CutCornerShape(size.dp) else RoundedCornerShape(size.dp)

    val shapes by lazy {
        if (this == Classic) Shapes() else Shapes(
            extraSmall = shape(radius / 3),
            small = shape(radius / 2),
            medium = shape(radius),
            large = shape(radius),
            extraLarge = shape(radius),
        )
    }

    fun display(size: Int) = TextStyle(
        fontFamily = face,
        fontSize = size.sp,
        lineHeight = (size * 1.22f).sp,
        fontWeight = if (this == Kilo) FontWeight.Bold else FontWeight.Normal,
        letterSpacing = when (this) {
            Bro -> 0.7.sp
            Kilo -> (-size * 0.035f).sp
            else -> 0.sp
        },
    )

    val typography by lazy {
        if (this == Classic) return@lazy SimpleJimTypography
        val heading = when (this) {
            Wizard -> TextStyle(fontFamily = FontFamily.Serif, fontSize = 23.sp, lineHeight = 30.sp)
            Rat -> display(21)
            Bro -> display(29)
            else -> display(23)
        }
        val numbers = if (this == Wizard) FontFamily.Serif else FontFamily.Default
        SimpleJimTypography.copy(
            titleLarge = heading,
            headlineMedium = SimpleJimTypography.headlineMedium.copy(fontFamily = numbers, fontSize = 27.sp),
            labelLarge = SimpleJimTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
    }

    private val day by lazy { palette(false) }
    private val night by lazy { palette(true) }
    fun colors(dark: Boolean): ColorScheme = if (dark) night else day

    private fun palette(dark: Boolean): ColorScheme {
        if (this == Classic) return if (dark) DarkColors else LightColors

        // Paper, panel, ink, main action, current data, secondary action / comparison.
        val swatches = when (this) {
            Classic -> error("Original uses the existing Material schemes")
            Bro -> if (dark) swatch(0x1C1916, 0x2A2521, 0xFFF4D9, 0xFF7956, 0xFFB243, 0x86CFEB)
                else swatch(0xFFF6E4, 0xFFFCF5, 0x211B19, 0xBB3016, 0xAA2B12, 0x174D77)
            Wizard -> if (dark) swatch(0x151125, 0x241D37, 0xF7EEDC, 0xF5CF83, 0xC5ACFF, 0xF5CF83)
                else swatch(0xF7F2E9, 0xFFFCF6, 0x2E2240, 0x563783, 0x603E92, 0x7D4C12)
            Rat -> if (dark) swatch(0x101111, 0x202121, 0xFAF9F3, 0xD0FA39, 0xD0FA39, 0xFF93B0)
                else swatch(0xF1F3E9, 0xFFFFFF, 0x171915, 0x252918, 0x405B04, 0xA82751)
            Kilo -> if (dark) swatch(0x10141B, 0x1B212C, 0xF1F5FC, 0x9FBEFF, 0x90B8FF, 0xB1C2D9)
                else swatch(0xF5F7FB, 0xFFFFFF, 0x192437, 0x2A56B5, 0x2854A5, 0x445C78)
        }
        val (paper, panel, ink, main, current) = swatches
        val extra = swatches.last()
        val base = if (dark) DarkColors else LightColors
        val onAccent = if (dark) Color(0xFF101112) else Color.White
        fun tint(color: Color, alpha: Float) = color.copy(alpha = alpha).compositeOver(panel)
        val field = tint(ink, if (dark) 0.075f else 0.065f)
        val muted = tint(ink, if (dark) 0.77f else 0.79f)
        return base.copy(
            primary = main, onPrimary = onAccent,
            primaryContainer = tint(main, 0.10f), onPrimaryContainer = ink,
            secondary = current, onSecondary = onAccent,
            secondaryContainer = tint(current, 0.10f), onSecondaryContainer = ink,
            tertiary = extra, onTertiary = onAccent,
            tertiaryContainer = tint(extra, 0.10f), onTertiaryContainer = ink,
            background = paper, onBackground = ink,
            surface = panel, onSurface = ink, surfaceVariant = field, onSurfaceVariant = muted,
            surfaceTint = main, outline = tint(ink, 0.60f), outlineVariant = tint(ink, if (this == Kilo) 0.12f else 0.21f),
            inverseSurface = ink, inverseOnSurface = panel, inversePrimary = paper,
        )
    }
}

private fun swatch(paper: Int, panel: Int, ink: Int, main: Int, current: Int, extra: Int) =
    listOf(paper, panel, ink, main, current, extra).map { Color(it or 0xFF000000.toInt()) }
