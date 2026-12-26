package com.simplejim.tracker.motion

import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionFibresTest {
    private val catalog = MotionCatalog.parse(File("src/main/assets/${MotionCatalog.ASSET}").readText())

    @Test
    fun everyPictureHasOnlyGoodNumbers() {
        val scene = MotionScene()
        for (motion in catalog.motions) {
            val player = MotionPlayer(motion)
            for (i in 0 until 6) {
                scene.set(MotionShot(player, motion.duration * i / 6, motion.turn, motion.height, i / 5.0, PALETTE))
                assertTrue(motion.name, scene.nets.all(Float::isFinite) && scene.view.all(Float::isFinite))
                assertTrue(motion.name, (0 until scene.mesh.size).all { scene.mesh.corners[it].isFinite() })
                val points = scene.mesh.size / MeshBuilder.CORNER
                assertTrue(motion.name, (0 until scene.mesh.count).all { scene.mesh.order[it] in 0 until points })
            }
        }
    }

    @Test
    fun closeUpDoesNotJumpWhenTheNearerSideChanges() {
        val scene = MotionScene()
        val exercises = listOf(
            "Squat", "Close Grip Bench Press", "Seated Dumbbell Shoulder Press",
            "Barbell Curl", "Horizontal Leg Press", "Side Plank",
        )
        for (name in exercises) {
            val motion = requireNotNull(catalog.find(name))
            val player = MotionPlayer(motion)
            fun center(turn: Int): Pair<Float, Float> {
                scene.set(MotionShot(player, motion.duration / 3, turn.toDouble(), motion.closeUp.height, 1.0, PALETTE))
                // OpenGL spans two units across the picture.
                return scene.view[12] / 2 to scene.view[13] / 2
            }
            var previous = center(-180)
            for (turn in -179..180) {
                val next = center(turn)
                val shift = hypot(next.first - previous.first, next.second - previous.second)
                assertTrue("$name moved ${shift * 100}% in one degree at $turn°", shift < .05f)
                previous = next
            }
        }
    }

    @Test
    fun sidePlankFloorFollowsTheFigureDuringZoomAndTilt() {
        val motion = requireNotNull(catalog.find("Side Plank"))
        val player = MotionPlayer(motion)
        val scene = MotionScene()
        for (zoom in listOf(0.0, .5, 1.0)) {
            for (height in listOf(motion.closeUp.height, 60.0)) {
                scene.set(MotionShot(player, motion.duration / 3, motion.closeUp.turn, height, zoom, PALETTE))
                // The origin of the rolled figure is rollHeight above the ground, in the same place in both views.
                val projected = scene.floorView[13] + scene.floorView[5] * motion.rollHeight
                assertEquals("Zoom $zoom at $height°", scene.view[13].toDouble(), projected, 1e-5)
            }
        }
    }

    @Test
    fun everyMainMuscleIsColoured() {
        val nets = FloatArray(Lifter.MUSCLE_COUNT * Lifter.NET)
        for (motion in catalog.motions) {
            val player = MotionPlayer(motion)
            player.muscles(player.lifter(0.0), 0.0, nets)
            for (muscle in motion.main) {
                val coloured = STRIPS.withIndex().any { (i, strip) ->
                    strip.muscle == muscle && listOf(i, i + STRIPS.size).any { nets[it * Lifter.NET + ROLE] == Lifter.MAIN.toFloat() }
                }
                assertTrue("${motion.name}: ${muscle.label}", coloured)
            }
        }
    }

    @Test
    fun musclesNeverJump() {
        // At 30 pictures a second no part of a muscle moves more than 12 cm between two pictures, even in a jerk.
        for (motion in catalog.motions) {
            val player = MotionPlayer(motion)
            fun nets(seconds: Double) = player.lifter(seconds).sides.flatMap { side -> STRIPS.indices.map(side::net) }
            val pictures = (motion.duration * 30).toInt()
            var before = nets(0.0)
            for (i in 1..pictures) {
                val after = nets(motion.duration * i / pictures)
                for ((a, b) in before zip after) {
                    val far = a.points.indices.maxOf { (a.points[it] - b.points[it]).length() }
                    assertTrue("${motion.name}, picture $i: $far m", far < .12)
                    assertEquals("${motion.name}, picture $i turns inside out", a.outside, b.outside)
                }
                before = after
            }
        }
    }

    @Test
    fun theLiftKeepsItsPathAndLength() {
        for (motion in catalog.motions) {
            val rhythm = MotionRhythm(motion)
            var last = rhythm.at(0.0)
            var way = 0.0
            for (i in 1..300) {
                val now = rhythm.at(motion.duration * i / 300)
                // The end of a round is the start of the next.
                val step = (now - last).let { it - motion.duration * Math.round(it / motion.duration) }
                // After a stop long arms and legs give a little, which takes the pose back by a moment.
                assertTrue("${motion.name} goes back in time by ${-step} s", step >= -.1)
                way += step
                last = now
            }
            assertEquals(motion.name, motion.duration, way, 1e-6)
        }
    }

    @Test
    fun trianglesAreKeptFromPictureToPicture() {
        val mesh = MeshBuilder()
        for (motion in catalog.motions) {
            val player = MotionPlayer(motion)
            for (i in 0 until 4) {
                val lifter = player.lifter(motion.duration * i / 4)
                mesh.clear()
                mesh.add(lifter)
                val once = MeshBuilder().apply { add(lifter) }
                assertEquals(motion.name, once.count, mesh.count)
                assertTrue(motion.name, (0 until once.count).all { once.order[it] == mesh.order[it] })
            }
        }
    }

    private companion object {
        /** Where a net says what colour the muscle has. */
        const val ROLE = Lifter.POINTS * Lifter.POINTS * 4
        val PALETTE = MotionPalette(Color.White, Color.Black, Color.Red, Color.Blue, dark = false)
    }
}
