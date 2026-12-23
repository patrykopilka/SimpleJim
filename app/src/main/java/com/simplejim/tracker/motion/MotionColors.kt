package com.simplejim.tracker.motion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.simplejim.tracker.ui.theme.Design
import kotlin.math.floor

/** Every colour in the picture, mixed from the card behind it, its text colour and two muscle colours. */
internal class MotionColors(panel: Color, ink: Color, main: Color, support: Color, dark: Boolean) {
    /** The same colours for the 3D figure. */
    val palette = MotionPalette(panel, ink, main, support, dark)

    val gap = panel
    val body = mix(panel, ink, if (dark) .66 else .24)
    val line = mix(body, if (dark) panel else ink, if (dark) .3 else .2)
    val pad = mix(panel, ink, if (dark) .33 else .5)
    val steel = mix(panel, ink, if (dark) .5 else .55)
    val plate = mix(panel, ink, if (dark) .22 else .72)
    val rim = mix(panel, ink, if (dark) .14 else .9)
    val ring = mix(panel, ink, if (dark) .33 else .55)
    val frame = mix(panel, ink, if (dark) .28 else .42)
    val floor = mix(panel, ink, if (dark) .07 else .055)

    /** Belly, edge, dark fibres and light fibres. */
    val main = shades(main, panel, dark)
    val support = shades(support, panel, dark)

    fun of(color: GearColor) = when (color) {
        GearColor.Pad -> pad
        GearColor.Steel -> steel
        GearColor.Plate -> plate
        GearColor.Frame -> frame
    }

    companion object {
        /** Main and supporting muscle colours for each theme. They are stronger than the theme's own accents. */
        fun of(design: Design, panel: Color, ink: Color, dark: Boolean): MotionColors {
            val (main, support) = when (design) {
                Design.Kilo -> if (dark) 0xFF6FA3FF to 0xFF7FDCC4 else 0xFF2854A5 to 0xFF52AB9B
                Design.Bro -> if (dark) 0xFFFF7956 to 0xFF86CFEB else 0xFFBB3016 to 0xFF5A93BD
                Design.Wizard -> if (dark) 0xFFB08CFF to 0xFFF5CF83 else 0xFF603E92 to 0xFFC98F35
                Design.Rat -> if (dark) 0xFFD0FA39 to 0xFFFF93B0 else 0xFF4D6D05 to 0xFFD9688C
                Design.Classic -> if (dark) 0xFF8FE0B0 to 0xFFFF9C94 else 0xFF35604B to 0xFFCF7A72
            }
            return MotionColors(panel, ink, Color(main), Color(support), dark)
        }

        private fun shades(c: Color, panel: Color, dark: Boolean): Array<Color> {
            val deep = if (dark) panel else Color.Black
            return arrayOf(
                c, mix(c, deep, if (dark) .2 else .16), mix(c, deep, if (dark) .4 else .36),
                mix(c, Color.White, if (dark) .34 else .3),
            )
        }

        fun mix(a: Color, b: Color, t: Double): Color {
            val x = a.toArgb()
            val y = b.toArgb()
            fun part(shift: Int): Int {
                val from = x shr shift and 255
                return floor(from + ((y shr shift and 255) - from) * t + .5).toInt()
            }
            return Color(part(16), part(8), part(0))
        }
    }
}
