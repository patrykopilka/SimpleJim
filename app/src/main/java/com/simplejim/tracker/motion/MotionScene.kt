package com.simplejim.tracker.motion

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Three shades of every [Material]: normal, in shadow and in the light. Each list holds red, green and blue in turn. */
internal class MotionPalette(panel: Color, ink: Color, main: Color, support: Color, dark: Boolean) {
    val panel = floatArrayOf(panel.red, panel.green, panel.blue)
    val tone: FloatArray
    val deep: FloatArray
    val high: FloatArray

    init {
        fun m(t: Double) = mix(panel, ink, t)
        val night = mix(panel, Color.Black, if (dark) .45 else 0.0)
        fun muscle(c: Color) = listOf(
            c, mix(c, if (dark) night else Color.Black, if (dark) .67 else .5), mix(c, Color.White, if (dark) .5 else .45),
        )
        val shades = Material.entries.map {
            if (dark) when (it) {
                Material.Body -> listOf(m(.62), m(.13), m(.95))
                Material.Main -> muscle(main)
                Material.Support -> muscle(support)
                Material.Tendon -> listOf(m(.84), m(.3), m(1.0))
                Material.Base -> listOf(m(.5), m(.12), m(.86))
                Material.Pad -> listOf(m(.27), m(.09), m(.46))
                Material.Steel -> listOf(m(.52), m(.14), m(1.0))
                Material.Plate -> listOf(m(.2), m(.06), m(.42))
                Material.Rim -> listOf(m(.16), m(.045), m(.4))
                Material.Ring -> listOf(m(.32), m(.09), m(.56))
                Material.Frame -> listOf(m(.27), m(.08), m(.5))
                Material.Floor -> listOf(m(.075), night, m(.1))
            } else when (it) {
                Material.Body -> listOf(m(.2), m(.66), m(.03))
                Material.Main -> muscle(main)
                Material.Support -> muscle(support)
                Material.Tendon -> listOf(m(.09), m(.46), Color.White)
                Material.Base -> listOf(m(.3), m(.72), m(.1))
                Material.Pad -> listOf(m(.55), m(.86), m(.34))
                Material.Steel -> listOf(m(.36), m(.8), m(.04))
                Material.Plate -> listOf(m(.74), m(.95), m(.5))
                Material.Rim -> listOf(m(.82), m(1.0), m(.55))
                Material.Ring -> listOf(m(.58), m(.88), m(.34))
                Material.Frame -> listOf(m(.5), m(.84), m(.26))
                Material.Floor -> listOf(m(.07), m(.5), m(.05))
            }
        }
        fun pack(n: Int) = shades.flatMap { listOf(it[n].red, it[n].green, it[n].blue) }.toFloatArray()
        tone = pack(0)
        deep = pack(1)
        high = pack(2)
    }

    private fun mix(a: Color, b: Color, t: Double) = MotionColors.mix(a, b, t)
}

/** Where to look from: [turn] degrees round the lifter and [height] degrees above. */
internal class Eye(turn: Double, height: Double) {
    val toViewer = Vec(sin(turn * DEGREES) * cos(height * DEGREES), sin(height * DEGREES), cos(turn * DEGREES) * cos(height * DEGREES))
    val right = Vec(cos(turn * DEGREES), 0.0, -sin(turn * DEGREES))
    val up = toViewer cross right
}

/** What to draw: the moment, where from, and how far zoomed in on the main muscle, from 0 to 1. */
internal class MotionShot(
    val player: MotionPlayer, val seconds: Double, val turn: Double, val height: Double, val zoom: Double, val palette: MotionPalette,
)

/** One moment of an exercise as the numbers the graphics chip needs. It is filled again for every picture. */
internal class MotionScene {
    val nets = FloatArray(Lifter.MUSCLE_COUNT * Lifter.NET)
    val mesh = MeshBuilder()

    /** From metres to the picture, for the lifter and for the ground. Column by column, as OpenGL wants it. */
    val view = FloatArray(16)
    val floorView = FloatArray(16)

    /** Turns the way a surface faces towards the viewer. */
    val turn = FloatArray(9)
    var floor: Vec? = null
        private set

    /** How many metres fit in the picture. */
    var across = 1.0
        private set

    /** Shadows on the ground: x and z of both ends of each, and how far it reaches and how dark it is. */
    val shadowLines = FloatArray(SHADOWS * 4)
    val shadowSizes = FloatArray(SHADOWS * 2)
    private var shadows = 0

    fun set(shot: MotionShot) {
        val motion = shot.player.motion
        val lifter = shot.player.lifter(shot.seconds)
        shot.player.muscles(lifter, shot.seconds, nets)
        mesh.clear()
        mesh.add(lifter)

        val eye = Eye(shot.turn, shot.height)
        val roll = motion.rollDegrees * DEGREES
        fun rolled(p: Vec) =
            if (roll == 0.0) p else Vec(p.x, p.y * cos(roll) + p.z * sin(roll), p.z * cos(roll) - p.y * sin(roll))
        val right = rolled(eye.right)
        val up = rolled(eye.up)
        val toViewer = rolled(eye.toViewer)
        var (x, y) = motion.center(eye.right, eye.up)
        across = motion.view.z
        if (shot.zoom > 0) {
            // Follow the muscle on the nearer side, and ease across as the other one comes nearer. The easing starts beyond
            // the side the close-up opens from, so that the muscle is in the middle there.
            val (a, b) = mainMuscle(motion)
            val apart = (b - a).unit()
            val first = apart dot rolled(Eye(motion.closeUp.turn, motion.closeUp.height).toViewer)
            val middle = if (first < 0) max(0.0, first + .5) else min(0.0, first - .5)
            val target = a.mix(b, ease(((apart dot toViewer) - middle + .5).coerceIn(0.0, 1.0)))
            x += ((target dot right) - x) * shot.zoom
            y += ((target dot up) - y) * shot.zoom
            across += (min(across, motion.closeUp.size) - across) * shot.zoom
        }
        look(view, right, up, toViewer, 2 / across, x, y)
        // The ground stays level when a body is rolled on its side.
        if (roll == 0.0) view.copyInto(floorView) else {
            look(floorView, eye.right, eye.up, eye.toViewer, 2 / across, x, y + motion.rollHeight * eye.up.y)
        }
        for ((i, v) in listOf(right, up, toViewer).withIndex()) {
            turn[i] = v.x.toFloat()
            turn[i + 3] = v.y.toFloat()
            turn[i + 6] = v.z.toFloat()
        }
        floor = if (motion.floor == null && motion.feet.hang) null else motion.floor ?: Vec(0.0, .62, .98)
        if (floor != null) shade(lifter)
    }

    /** Where the middle of the main muscle is in this picture, on each side. */
    private fun mainMuscle(motion: Motion): List<Vec> = List(2) { side ->
        val parts = STRIPS.indices.filter { STRIPS[it].muscle == motion.main[0] && !STRIPS[it].deep }
        val middle = (Lifter.POINTS * Lifter.POINTS / 2) * 4
        var sum = Vec(0.0, 0.0, 0.0)
        for (i in parts) {
            val n = (side * STRIPS.size + i) * Lifter.NET + middle
            sum += Vec(nets[n].toDouble(), nets[n + 1].toDouble(), nets[n + 2].toDouble())
        }
        sum * (1.0 / parts.size)
    }

    private fun look(into: FloatArray, right: Vec, up: Vec, toViewer: Vec, k: Double, x: Double, y: Double) {
        fun column(n: Int, r: Double, u: Double, c: Double) {
            into[n] = (r * k).toFloat()
            into[n + 1] = (u * k).toFloat()
            into[n + 2] = (-c * .2).toFloat()
        }
        column(0, right.x, up.x, toViewer.x)
        column(4, right.y, up.y, toViewer.y)
        column(8, right.z, up.z, toViewer.z)
        into[12] = (-x * k).toFloat()
        into[13] = (-y * k).toFloat()
        into[15] = 1f
    }

    /**
     * Everything that is low throws a soft shadow along its length. The higher a thing is, the wider and paler its shadow,
     * until it is gone, so nothing pops up.
     */
    private fun shade(lifter: Lifter) {
        shadowLines.fill(0f)
        shadowSizes.fill(0f)
        shadows = 0
        val body = lifter.body
        val motion = lifter.motion
        val hip = onGround(motion, body.hip)
        val top = onGround(motion, body.shoulders)
        shadow(hip, top, 0.0, .32, .45 + .3 * part(1 - min(hip.y, top.y) / .5))
        if (motion.barbell) for (z in doubleArrayOf(1.0, -1.0)) {
            val load = motion.load
            val plate = body.bar + Vec(0.0, 0.0, z * (load.at + load.thick / 2))
            val half = Vec(load.plate * .4, 0.0, 0.0)
            shadow(plate - half, plate + half, plate.y - load.plate, .035 + load.thick, .85)
        }
        for (o in body.sides) {
            val ankle = onGround(motion, o.ankle)
            val toe = onGround(motion, o.ankle.plus(o.toeDirection, .14))
            val high = min(ankle.y - .085, toe.y - .02)
            shadow(ankle, toe, high, .06, .7)
            shadow(ankle, toe, high, .13, .45)
            for ((joint, size) in arrayOf(o.hand to .04, o.elbow to .05, o.knee to .06)) {
                val p = onGround(motion, joint)
                shadow(p, p, (p.y - size) * 1.7, size + .03, .6)
            }
        }
        if (motion.bench && motion.machines.isEmpty()) {
            shadow(Vec(-.8, 0.0, 0.0), Vec(.15, 0.0, 0.0), motion.benchTop - .075, .1, .9)
            for (x in doubleArrayOf(-.72, .2)) shadow(Vec(x, 0.0, -.2), Vec(x, 0.0, .2), 0.0, .045, .7)
        }
        for (placed in lifter.machines) {
            val axes = placed.axes
            fun at(x: Double, z: Double) = axes.origin.plus(axes.x, x).plus(axes.z, z)
            for (f in placed.machine.feet) shadow(at(f.x, f.z), at(f.toX, f.toZ), 0.0, f.reach * axes.x.length() + .02, .7)
        }
        for (part in lifter.gear) when (part) {
            is Rod -> {
                val low = if (part.a.y < part.b.y) part.a else part.b
                val high = if (low === part.a) part.b else part.a
                val end = low.mix(high, part(.3 / max(high.y - low.y, .01)))
                shadow(low, end, low.y - part.radius, part.radius * 1.2 + .02, .7)
            }
            is Disc -> {
                val lying = abs(part.axis.y)
                val end = Vec(-part.axis.z, 0.0, part.axis.x) * (part.radius * .5)
                shadow(
                    part.center - end, part.center + end,
                    part.center.y - part.radius * hypot(part.axis.x, part.axis.z) - part.width / 2 * lying,
                    max(part.radius * lying, part.width / 2) + .02, .7,
                )
            }
            is Box -> {
                // The longest side, seen from above, and the next.
                val halves = listOf(part.axes[0] * (part.size.x / 2), part.axes[1] * (part.size.y / 2), part.axes[2] * (part.size.z / 2))
                val (long, wide) = halves.sortedByDescending { hypot(it.x, it.z) }
                val across = hypot(wide.x, wide.z)
                val end = long * max(0.0, 1 - across / max(hypot(long.x, long.z), .01))
                shadow(part.center - end, part.center + end, part.center.y - halves.sumOf { abs(it.y) }, across * 1.1 + .015, .75)
            }
        }
    }

    /** Where a point is when a body that lies on its side has been rolled over. */
    private fun onGround(motion: Motion, p: Vec): Vec {
        val roll = motion.rollDegrees * DEGREES
        if (roll == 0.0) return p
        return Vec(p.x, p.y * cos(roll) - p.z * sin(roll) + motion.rollHeight, p.z * cos(roll) + p.y * sin(roll))
    }

    private fun shadow(from: Vec, to: Vec, high: Double, size: Double, strength: Double) {
        val y = max(high, 0.0)
        val dark = strength * part(1 - y / .6)
        if (shadows == SHADOWS || dark <= 0) return
        for ((i, v) in doubleArrayOf(from.x, from.z, to.x, to.z).withIndex()) shadowLines[shadows * 4 + i] = v.toFloat()
        shadowSizes[shadows * 2] = (size + y * .3).toFloat()
        shadowSizes[shadows * 2 + 1] = dark.toFloat()
        shadows++
    }

    companion object { const val SHADOWS = 28 }
}
