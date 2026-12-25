package com.simplejim.tracker.motion

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Adds the foot on [side]. Beyond the ball it goes with the toes. */
internal fun MeshBuilder.foot(side: LifterSide) {
    val o = side.joints
    val toes = o.toes?.let { Axes(it.ball.plus(it.up, .085).plus(it.direction, -.13), side.footOut, it.up, it.direction) }
    model(FOOT, Axes(o.ankle, side.footOut, side.footUp, o.toeDirection), toes)
}

/**
 * One cross-section of the foot: metres in front of the ankle, half its width, its top and bottom, how far its middle lies
 * outwards, how far its top lies inwards, and how square its underside is.
 */
private class Sole(
    val along: Double, val wide: Double, val top: Double, val bottom: Double, val out: Double, val lean: Double, val square: Double,
) {
    fun mix(o: Sole, t: Double): Sole {
        fun mix(a: Double, b: Double) = a + (b - a) * t
        return Sole(
            mix(along, o.along), mix(wide, o.wide), mix(top, o.top), mix(bottom, o.bottom), mix(out, o.out), mix(lean, o.lean),
            mix(square, o.square),
        )
    }

    /** The point of the skin at an angle, given as its cosine and sine. 0 is on top and 90 degrees on the outside. */
    fun at(c: Double, s: Double): Vec {
        val low = max(0.0, -c)
        // The arch is on the inside. The outer edge has the bump of the last long bone, the inner one the ball of the big toe.
        val arch = if (s < 0) .0165 * exp(-((along - .042) / .034).pow(2)) * low * min(1.0, -s * 1.6) else 0.0
        val bump = if (s > 0) .0028 * exp(-((along - .034) / .012).pow(2)) * s * (.4 + .6 * low)
            else .0024 * exp(-((along - .121) / .016).pow(2)) * -s
        return Vec(
            out - lean * max(0.0, c) + (wide + bump) * sign(s) * abs(s).pow(.82),
            (top + bottom) / 2 + (top - bottom) / 2 * sign(c) * abs(c).pow(if (c < 0) square else 1.0) + arch, along,
        )
    }
}

private val SOLES = arrayOf(
    Sole(-.0727, .0002, -.0583, -.0587, 0.0, 0.0, .8), Sole(-.0725, .004, -.0544, -.0626, 0.0, 0.0, .8),
    Sole(-.0712, .011, -.047, -.0695, 0.0, 0.0, .8), Sole(-.067, .02, -.031, -.0775, 0.0, 0.0, .7),
    Sole(-.0585, .0265, -.0135, -.0825, 0.0, 0.0, .62), Sole(-.046, .0308, .0025, -.0846, 0.0, 0.0, .58),
    Sole(-.028, .0332, .0145, -.085, 0.0, 0.0, .56), Sole(-.008, .0342, .0235, -.0846, .0005, .001, .56),
    Sole(.014, .035, .0215, -.0835, .002, .003, .56), Sole(.036, .0368, .007, -.082, .0035, .006, .56),
    Sole(.058, .039, -.011, -.0818, .0042, .0085, .55), Sole(.08, .042, -.0275, -.0828, .0042, .0095, .53),
    Sole(.1, .0452, -.0405, -.0842, .0035, .0085, .5), Sole(.118, .047, -.05, -.085, .0018, .006, .5),
    Sole(.134, .0462, -.0575, -.085, .0005, .003, .52), Sole(.148, .0425, -.0635, -.0846, 0.0, 0.0, .58),
    Sole(.158, .034, -.0685, -.0838, 0.0, 0.0, .7), Sole(.163, .02, -.073, -.0815, 0.0, 0.0, .9),
    Sole(.1645, .001, -.0765, -.0785, 0.0, 0.0, 1.0),
)

/** A toe: how far outwards its root and its tip lie, half its width, and where it ends. */
private class Toe(val root: Double, val tip: Double, val wide: Double, val end: Double)

private val TOES = arrayOf(
    Toe(-.0295, -.0325, .0132, .186), Toe(-.0088, -.0105, .0088, .189), Toe(.0088, .0085, .0082, .181),
    Toe(.0243, .0245, .0077, .171), Toe(.038, .0375, .0073, .158),
)
private const val GROUND = -.085
private val OUTWARD = Vec(1.0, 0.0, 0.0)

/** The right foot, seen from the ankle joint: x outwards, y up and z towards the toes. */
private val FOOT by lazy {
    ReadyPart.of({ step((it.z - .103) / .045) }) {
        val sole = skin(26)
        for (s in SOLES) sole.ring(s::at)
        sole.addTo(this, Material.Body)
        for ((i, toe) in TOES.withIndex()) toe(toe, i)
    }
}

private fun MeshBuilder.toe(toe: Toe, number: Int) {
    val big = number == 0
    val w = toe.wide
    val from = if (big) .122 else .128 - .006 * number
    fun stop(u: Double, y: Double, wide: Double, thick: Double) =
        Stop(Vec(toe.root + (toe.tip - toe.root) * u, y, from + (toe.end - from) * u), w * wide, w * thick)
    // It rises to its knuckle and comes down on its pad.
    val end = if (big) stop(1.0, GROUND + w * .84, .9, .8) else stop(1.0, GROUND + w * .93, .96, .9)
    if (big) {
        limb(OUTWARD, stop(0.0, -.069, .9, .95), stop(.35, -.0705, .96, .93), stop(.62, -.0725, .9, .86), stop(.86, GROUND + w * .88, 1.02, .88), end)
    } else {
        limb(OUTWARD, stop(0.0, -.069, .85, .95), stop(.38, -.0665, 1.0, 1.02), stop(.68, -.0712, .92, .92), stop(.88, GROUND + w * .97, 1.04, .97), end)
    }
    val slope = Vec(0.0, if (big) -.16 else -.5, 1.0).unit()
    nail(end, OUTWARD, slope, (slope cross OUTWARD).unit(), if (big) .009 else .0056)
    // The tendon that lifts it, under the skin from the strap of the ankle on.
    val way = if (big) BIG_TENDON else listOf(
        .001 + .0015 * number to .032, -.0095 + .0062 * number to .062, -.011 + .0105 * number to .09,
        toe.root * .9 to .11, toe.root * .96 to .124,
    )
    val cord = way.mapIndexed { i, (x, along) ->
        Stop(Vec(x, instep(x, along) + TENDON_RISE[i], along), if (big) .0026 else .0021, .0017)
    }
    limb(OUTWARD, *cord.toTypedArray(), around = 8, thin = true)
}

private val BIG_TENDON = listOf(-.007 to .03, -.0135 to .06, -.0205 to .09, -.0252 to .114, -.028 to .131)
private val TENDON_RISE = doubleArrayOf(-.0015, .0002, .0002, .0002, -.0024)

/** How high the top of the foot is at a place [x] outwards and [along] it. */
private fun instep(x: Double, along: Double): Double {
    var i = 0
    while (i < SOLES.size - 2 && SOLES[i + 1].along < along) i++
    val here = SOLES[i].mix(SOLES[i + 1], (along - SOLES[i].along) / (SOLES[i + 1].along - SOLES[i].along))
    var high = -1.0
    for (j in 0 until 40) {
        val a = (j / 39.0 - .5) * 3
        val p = here.at(cos(a), sin(a))
        val q = here.at(cos(a + .08), sin(a + .08))
        if ((p.x - x) * (q.x - x) <= 0) high = max(high, p.y)
    }
    return high
}
