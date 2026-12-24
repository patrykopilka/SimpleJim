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
            val pace = MotionPace(motion)
            assertEquals(motion.name, 0.0, pace.at(0.0), 1e-9)
            var last = 0.0
            for (i in 1 until 300) {
                val now = pace.at(motion.duration * i / 300)
                assertTrue("${motion.name} goes back in time", now >= last)
                last = now
            }
            assertEquals(motion.name, motion.duration, last, motion.duration * .02)
        }
    }

    private companion object {
        /** Where a net says what colour the muscle has. */
        const val ROLE = Lifter.POINTS * Lifter.POINTS * 4
        val PALETTE = MotionPalette(Color.White, Color.Black, Color.Red, Color.Blue, dark = false)
    }
}
