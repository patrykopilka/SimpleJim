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
