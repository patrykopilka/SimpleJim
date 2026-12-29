package com.simplejim.tracker.motion

import android.util.Log
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.ui.theme.Design
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MotionRendererTest {
    @Test
    fun everyExerciseDrawsAFigure() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val catalog = MotionCatalog.parse(
            assets.open(MotionCatalog.ASSET).bufferedReader().use { it.readText() }, assets.open(Machine.ASSET).use { it.readBytes() },
        )
        val ink = Color(0xFFF1F5FC)
        val colors = MotionColors.of(Design.Kilo, Color(0xFF1B212C), ink, dark = true)
        var nanos = 0L
        for (motion in catalog.motions) {
            val renderer = MotionRenderer(motion)
            for (turn in listOf(motion.turn, motion.turn + 60)) {
                val image = ImageBitmap(SIZE, SIZE)
                renderer.draw(Canvas(image), SIZE, SIZE, motion.duration / 2, colors, turn)
                val pixels = image.toPixelMap()
                val body = (0 until SIZE step 4).sumOf { x -> (0 until SIZE step 4).count { y -> pixels[x, y] == colors.body } }
                assertTrue("${motion.name} is missing at $turn degrees", body > 150)
                // The order of the parts is known now, so this is the time of an ordinary frame.
                val start = System.nanoTime()
                renderer.draw(Canvas(image), SIZE, SIZE, motion.duration / 3, colors, turn)
                nanos += System.nanoTime() - start
            }
        }
        Log.i("MotionRendererTest", "Average frame: ${nanos / 1e6 / catalog.motions.size / 2} ms at $SIZE px")
    }

    private companion object {
        const val SIZE = 720
    }
}
