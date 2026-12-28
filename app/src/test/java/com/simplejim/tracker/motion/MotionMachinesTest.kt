package com.simplejim.tracker.motion

import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionMachinesTest {
    private val machines = Machine.parse(File("src/main/assets/${Machine.ASSET}").readBytes())
    private val catalog = readCatalog()

    @Test
    fun everyMachineCanBeDrawn() {
        assertTrue("${machines.size} machines", machines.size >= 60)
        for (machine in machines.values) {
            val part = machine.part
            val corners = part.data.size / ReadyPart.CORNER
            assertTrue(machine.name, part.data.all(Float::isFinite))
            assertTrue(machine.name, part.order.isNotEmpty() && part.order.size % 3 == 0 && part.order.all { it in 0 until corners })
            for (n in 0 until corners) {
                val i = n * ReadyPart.CORNER
                val (x, y, z) = List(3) { part.data[i + 3 + it].toDouble() }
                val length = sqrt(x * x + y * y + z * z)
                // A side without any size has no direction.
                assertTrue("${machine.name}: $length", length < 1e-6 || abs(length - 1) < 1e-4)
            }
        }
    }

    @Test
    fun cushionsKnowTheirPlace() {
        val skins = catalog.motions.flatMap { it.gear }.mapNotNull { it.skin }
        assertTrue(skins.isNotEmpty())
        for (skin in skins) assertNotNull(skin.name, skin.cushion)
    }

    @Test
    fun aStretchedModelKeepsItsLight() {
        val slope = Vec(1.0, 1.0, 0.0).unit()
        val part = ReadyPart(floatArrayOf(0f, 0f, 0f, slope.x.toFloat(), slope.y.toFloat(), 0f, 0f, 0f), intArrayOf(0, 0, 0))
        // Two times as long, and once more as its mirror picture. Along the surface runs the way (1, -1).
        for (z in listOf(1.0, -1.0)) {
            val mesh = MeshBuilder()
            mesh.model(part, Axes(Vec(0.0, 0.0, 0.0), Vec(2.0, 0.0, 0.0), Vec(0.0, 1.0, 0.0), Vec(0.0, 0.0, z)))
            val (x, y) = mesh.corners[3] to mesh.corners[4]
            assertEquals(0.0, x * 2.0 - y, 1e-6)
            assertTrue(x > 0 && y > 0)
        }
    }

    @Test
    fun everyMachineIsUsed() {
        val used = catalog.motions.flatMap { motion -> motion.machines.map { it.machine.name } + motion.gear.mapNotNull { it.skin?.name } }
        assertEquals(machines.keys, used.toSet())
    }

    @Test
    fun theLicencesOfTheMakersAreInTheApp() {
        val text = File("src/main/assets/licenses/gym-machines.txt").readText()
        for (words in listOf("devteamdrew", "Mustafa Cihat Aykaş", "Permission is hereby granted")) assertTrue(words, words in text)
    }
}
