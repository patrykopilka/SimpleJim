package com.simplejim.tracker.motion

import androidx.compose.ui.graphics.Color
import kotlin.math.cos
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
            c, mix(c, if (dark) night else Color.Black, if (dark) .74 else .58), mix(c, Color.White, if (dark) .5 else .45),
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
                Material.Floor -> listOf(m(.07), m(.34), m(.05))
            }
        }
        fun pack(n: Int) = shades.flatMap { listOf(it[n].red, it[n].green, it[n].blue) }.toFloatArray()
        tone = pack(0)
        deep = pack(1)
        high = pack(2)
    }

    private fun mix(a: Color, b: Color, t: Double) = MotionColors.mix(a, b, t)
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

    /** Shadows on the ground: x, z, size and strength. */
    val shadows = FloatArray(SHADOWS * 4)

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
        var x = motion.view.x
        var y = motion.view.y - motion.rollHeight * eye.up.y
        var across = motion.view.z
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
        if (roll == 0.0) view.copyInto(floorView) else look(floorView, eye.right, eye.up, eye.toViewer, 2 / across, x, motion.view.y)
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

    private fun shade(lifter: Lifter) {
        shadows.fill(0f)
        var put = 0
        fun add(x: Double, z: Double, size: Double, strength: Double) {
            shadows[put++] = x.toFloat()
            shadows[put++] = z.toFloat()
            shadows[put++] = size.toFloat()
            shadows[put++] = strength.toFloat()
        }
        val body = lifter.body
        for (o in body.sides) {
            val high = o.ankle.y - lifter.motion.rollHeight - .085
            val near = (1 - high / .5).coerceIn(0.0, 1.0)
            val foot = o.ankle.plus(o.toeDirection, .05)
            add(foot.x, foot.z, .11 + high * .3, .8 * near)
            add(o.ankle.x, o.ankle.z, .09 + high * .3, .6 * near)
        }
        add(body.hip.x, 0.0, .34, .4)
        add(body.shoulders.x, 0.0, .34, .3)
        if (lifter.motion.barbell) for (z in intArrayOf(1, -1)) {
            add(body.bar.x, z * .69, .12 + body.bar.y * .12, (.8 - body.bar.y * .45).coerceIn(.1, .8))
        }
    }

    companion object { const val SHADOWS = 16 }
}
