package com.simplejim.tracker.motion

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun readCatalog() =
    MotionCatalog.parse(File("src/main/assets/${MotionCatalog.ASSET}").readText(), File("src/main/assets/${Machine.ASSET}").readBytes())

class MotionCatalogTest {
    private val catalog = readCatalog()

    @Test
    fun everyExerciseIsReadOnce() {
        assertEquals(102, catalog.motions.size)
        assertEquals(102, catalog.motions.map { it.id }.toSet().size)
        for (motion in catalog.motions) assertEquals(motion.id, catalog.find(motion.name)?.id)
    }

    @Test
    fun findsNamesTheWayTheAppSavesThem() {
        assertNotNull(catalog.find("Shoulder Press"))
        assertEquals(catalog.find("Shoulder Press"), catalog.find("  overhead   PRESS "))
        assertNull(catalog.find("Something else"))
        assertNull(catalog.find(""))
    }

    @Test
    fun handsAndFeetReachTheirPlacesThroughEveryRep() {
        for (motion in catalog.motions) for (i in 0 until 60) {
            val body = Body(motion, motion.sample(motion.duration * i / 60).first)
            for (side in body.sides) {
                val joints = listOf(side.hip, side.knee, side.ankle, side.shoulder, side.elbow, side.hand)
                assertTrue("${motion.name} has a bad number", joints.all { (it.x + it.y + it.z).isFinite() })
                assertTrue("${motion.name} is ${side.miss} m short", side.miss < .02)
            }
        }
    }

    @Test
    fun aRepLoopsWithoutAJump() {
        for (motion in catalog.motions) {
            val start = Body(motion, motion.sample(0.0).first)
            val end = Body(motion, motion.sample(motion.duration - 1e-6).first)
            assertTrue(motion.name, (start.hip - end.hip).length() < .001)
            assertTrue(motion.name, (start.sides[0].hand - end.sides[0].hand).length() < .001)
        }
    }
}
