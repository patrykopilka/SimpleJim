package com.simplejim.tracker.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTest {
    @Test
    fun savedKeysKeepTheirMeaningAcrossRenamesAndReordering() {
        val stored = mapOf(
            "classic" to Design.Classic,
            "broscience" to Design.Bro,
            "wizard" to Design.Wizard,
            "rat" to Design.Rat,
            "kilo" to Design.Kilo,
        )
        assertEquals(stored.size, Design.entries.size)
        assertEquals(stored, Design.entries.associateBy { it.key })
    }

    @Test
    fun originalKeepsItsPalettesAlongsideFourDistinctThemes() {
        assertNull(Design.Classic.mark)
        assertSame(LightColors, Design.Classic.colors(dark = false))
        assertSame(DarkColors, Design.Classic.colors(dark = true))
        assertTrue(Design.entries.filterNot { it == Design.Classic }.all { it.mark != null })
        assertEquals(Design.entries.size, Design.entries.map { it.label }.distinct().size)
        val palettes = Design.entries.flatMap { listOf(it.colors(false), it.colors(true)) }
        assertEquals(palettes.size, palettes.map { it.background to it.primary }.distinct().size)
    }

    @Test
    fun normalTextMeetsMinimumContrastInBothModes() {
        for (design in Design.entries) for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            fun checkText(role: String, foreground: Color, background: Color) {
                val a = foreground.luminance()
                val b = background.luminance()
                val ratio = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
                assertTrue("${design.label} $mode $role contrast was $ratio", ratio >= 4.5)
            }
            with(design.colors(dark)) {
                checkText("onBackground", onBackground, background)
                checkText("onSurface", onSurface, surface)
                checkText("onSurfaceVariant", onSurfaceVariant, surfaceVariant)
                checkText("onPrimary", onPrimary, primary)
                checkText("onSecondary", onSecondary, secondary)
                checkText("primary on surface", primary, surface)
                checkText("secondary on surface", secondary, surface)
                checkText("tertiary on surface", tertiary, surface)
            }
        }
    }
}
