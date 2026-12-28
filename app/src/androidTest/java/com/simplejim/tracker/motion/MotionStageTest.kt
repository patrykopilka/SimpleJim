package com.simplejim.tracker.motion

import android.opengl.GLES30
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.ui.theme.Design
import java.nio.ByteBuffer
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Draws the 3D figures on the phone's own graphics chip. */
@RunWith(AndroidJUnit4::class)
class MotionStageTest {
    @Test
    fun everyExerciseDrawsAFigureWithColouredMuscles() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val catalog = MotionCatalog.parse(
            assets.open(MotionCatalog.ASSET).bufferedReader().use { it.readText() }, assets.open(Machine.ASSET).use { it.readBytes() },
        )
        val palette = MotionColors.of(Design.Kilo, Color(0xFF1B212C), Color(0xFFF1F5FC), dark = true).palette
        val stage = MotionStage(smoothEdges = false)
        val pixels = ByteBuffer.allocateDirect(SIZE * SIZE * 4)
        try {
            stage.openHidden(SIZE)
            var nanos = 0L
            for (motion in catalog.motions) {
                val player = MotionPlayer(motion)
                for (zoom in listOf(0.0, 1.0)) {
                    val turn = if (zoom > 0) motion.closeUp.turn else motion.turn
                    val height = if (zoom > 0) motion.closeUp.height else motion.height
                    val start = System.nanoTime()
                    stage.draw(MotionShot(player, motion.duration / 3, turn, height, zoom, palette), SIZE)
                    pixels.clear()
                    GLES30.glReadPixels(0, 0, SIZE, SIZE, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
                    nanos += System.nanoTime() - start
                    assertEquals(motion.name, GLES30.GL_NO_ERROR, GLES30.glGetError())
                    var figure = 0
                    var blue = 0
                    for (i in 0 until SIZE * SIZE) {
                        val color = List(3) { pixels.get(i * 4 + it).toInt() and 255 }
                        if (color.indices.sumOf { abs(color[it] - (palette.panel[it] * 255).toInt()) } > 60) figure++
                        // Bluer than the grey body, and not the green of a supporting muscle.
                        if (color[2] - color[0] > 40 && color[2] > color[1]) blue++
                    }
                    assertTrue("${motion.name} is missing", figure > SIZE * SIZE / 50)
                    assertTrue("${motion.name} has no main muscle, zoom $zoom: $blue", blue > if (zoom > 0) SIZE * SIZE / 100 else 20)
                }
            }
            Log.i("MotionStageTest", "Average picture: ${nanos / 1e6 / catalog.motions.size / 2} ms at $SIZE px")
        } finally {
            stage.release()
        }
    }

    private companion object {
        const val SIZE = 480
    }
}
