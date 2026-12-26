package com.simplejim.tracker.motion

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

// Hands, fingers and nails. Everything is in metres. Palm and back are one skin from the wrist to the knuckles. The
// fingers are made once for each thickness of handle and then moved along with the hand.

private fun square(x: Double) = x * x

/** A place along a finger, with half its width and half its thickness there. */
internal class Stop(val at: Vec, val wide: Double, val thick: Double)

/** One smooth skin along a curved line with a round end. [side] is the way its width points. */
internal fun MeshBuilder.limb(
    side: Vec, vararg stops: Stop, around: Int = 12, steps: Int = 3, material: Material = Material.Body, thin: Boolean = false,
) {
    val last = stops.size - 1
    fun spot(x: Double): Stop {
        val i = min(last - 1, floor(x).toInt())
        val u = x - i
        val a = stops[max(0, i - 1)]
        val b = stops[i]
        val c = stops[i + 1]
        val d = stops[min(last, i + 2)]
        return Stop(
            curve(a.at, b.at, c.at, d.at, u), curve(a.wide, b.wide, c.wide, d.wide, u),
            curve(a.thick, b.thick, c.thick, d.thick, u),
        )
    }
    val out = skin(around)
    var way = side
    fun ring(p: Vec, wide: Double, thick: Double) {
        val x = side.square(way)
        val y = way cross x
        out.ring { c, s -> p.plus(x, s * wide).plus(y, c * thick) }
    }
    var end = stops[last]
    for (k in 0..last * steps) {
        val x = k / steps.toDouble()
        end = spot(x)
        way = (spot(min(last.toDouble(), x + .05)).at - spot(max(0.0, x - .05)).at).unit()
        ring(end.at, end.wide, end.thick)
    }
    for (k in ROUND_END) ring(end.at.plus(way, end.thick * k), end.wide * sqrt(1 - k * k), end.thick * sqrt(1 - k * k))
    out.addTo(this, material, thin)
}

private val ROUND_END = doubleArrayOf(.3, .6, .82, .95, .999)

/**
 * A nail: a small shell on the back of the last joint of a finger and a little way over its round end. [end] is the last
 * stop of the finger, [x] goes across, [y] towards the tip and [z] out of the back. [curl] is how fast the finger curves
 * away under it.
 */
internal fun MeshBuilder.nail(end: Stop, x: Vec, y: Vec, z: Vec, long: Double, curl: Double = 0.0) {
    val out = skin(12)
    for ((k, up) in NAIL) out.ring { c, s ->
        val v = (c * k - .3) * long
        val narrow = if (v > 0) sqrt(1 - min(.9, v / end.thick).pow(2)) else 1.0
        val u = s * k * .76
        end.at.plus(x, u * end.wide * narrow).plus(y, v)
            .plus(z, narrow * end.thick * sqrt(1 - u * u) + up - if (v < 0) curl * v * v else 0.0)
    }
    out.addTo(this, Material.Tendon)
}

private val NAIL = arrayOf(doubleArrayOf(.02, .0013), doubleArrayOf(.5, .0013), doubleArrayOf(.93, .0011), doubleArrayOf(1.0, -.0011))

/** One cross-section of the palm: where it is, half its width and thickness, and how high it lies. */
private class Slice(val along: Double, val wide: Double, val thick: Double, val high: Double, val lean: Double = 0.0)

/** How high the back of the hand is at a place along it and across it, so that the tendons can lie on it. */
private fun surface(slices: Array<Slice>, x: Double, z: Double): Double {
    var i = 0
    while (i < slices.size - 2 && slices[i + 1].along < x) i++
    val a = slices[i]
    val b = slices[i + 1]
    val u = (x - a.along) / (b.along - a.along)
    fun mix(p: Double, q: Double) = p + (q - p) * u
    return mix(a.high, b.high) + mix(a.thick, b.thick) * (1 - min(1.0, abs(z) / mix(a.wide, b.wide)).pow(2.35)).pow(.425)
}

private val PALM = arrayOf(
    Slice(.024, .0375, .0155, .0155), Slice(.036, .0395, .0144, .0144), Slice(.05, .0412, .0128, .0128),
    Slice(.061, .038, .0103, .0113), Slice(.069, .031, .0066, .0106), Slice(.073, .02, .001, .0085),
)

/** The skin of a fist round a bar. */
private val FIST = arrayOf(
    Slice(-.05, .0345, .0195, .0055, .12), Slice(-.036, .038, .0175, .0122, .32), Slice(-.021, .0406, .0155, .0195, .4),
    Slice(-.009, .0415, .0138, .0236, .36), Slice(.001, .0395, .0118, .0242, .2), Slice(.008, .034, .0085, .0225, .1),
)

/** How much further out the back of a fist lies at [x] because of a [grip] thicker than a bar. */
private fun swell(grip: Double, x: Double) = (grip - .014) * part((x + .05) / .04)

/** How far a place on a fist goes with the forearm: more and more towards the wrist. */
private fun toWrist(x: Double) = square(part(-x / .065))

/** Adds the hand on [side]. A fist closes round a grip [grip] metres thick. */
internal fun MeshBuilder.hand(side: LifterSide, grip: Double) {
    val o = side.joints
    val way = side.hand
    val end = side.section(BodyPart.Forearm, .97)
    val under = end.front * -1.0
    val palm = skin(28)

    /** One ring: its middle, the way out of the back of the hand, and half its width and thickness. */
    fun ring(middle: Vec, out: Vec, wide: Double, thick: Double, x: Vec = way.thumb, soft: Double = .85) = palm.ring { c, s ->
        middle.plus(x, wide * sign(s) * abs(s).pow(soft)).plus(out, thick * sign(c) * abs(c).pow(soft))
    }
    ring(end.center, under, .0262, .0188, end.out, 1.0)
    ring(side.wrist, under, .0266, .019, end.out, 1.0)
    if (o.palm != null) {
        val down = way.back * -1.0
        // A hand turned sideways at the wrist takes its wrist end that way.
        val aside = -.026 * (o.along dot way.thumb)
        fun at(x: Double, y: Double, z: Double = 0.0) = o.hand.plus(way.along, x).plus(down, y).plus(way.thumb, z)
        val straight = part(o.along dot way.along)
        // The wrist bends round a crease on the back of the hand, so the heel of the hand comes out round.
        for (k in doubleArrayOf(.15, .4, .65, .9)) {
            val m = under.mix(way.back, k).unit()
            val thick = .0205 - .004 * k
            val middle = at(.016 - .034 * straight * (1 - k), -.024, aside * (1 - k).pow(1.5)).plus(m, -thick)
            ring(middle, m, .029 + .005 * k, thick, end.out.mix(way.thumb, k).unit())
        }
        for (s in PALM) ring(at(s.along, .0115 - s.high), way.back, s.wide, s.thick)
        palm.addTo(this, Material.Body)
        val away = way.thumb * -1.0
        model(OPEN_HAND, Axes(o.hand, way.along, down, away), Axes(at(0.0, 0.0, aside), way.along, down, away))
        return
    }
    // The fist goes with the handle, and its wrist end with the forearm.
    val thick = Math.round(grip * 1e4) / 1e4
    val fist = Axes(o.hand, way.along, way.back, o.axis)
    val wrist = Axes(side.wrist.plus(side.forearm.axis, .065), side.forearm.axis, under, end.out * -1.0)
    for (s in FIST) {
        val a = fist.mix(wrist, toWrist(s.along))
        val middle = a.origin.plus(a.x, s.along).plus(a.y, s.high + swell(thick, s.along))
        ring(middle, a.y.plus(a.x, -s.lean).unit(), s.wide, s.thick, a.z.unit() * -1.0)
    }
    palm.addTo(this, Material.Body)
    model(fingers(thick), fist, wrist)
}

private val ACROSS = Vec(0.0, 0.0, 1.0)

/** Across the hand, half the width, where or how far round the handle the tip reaches, and how far the knuckle stands out. */
private class Finger(val across: Double, val wide: Double, val tip: Double, val up: Double = 0.0)

private val OPEN_FINGERS = arrayOf(
    Finger(-.028, .0098, .118), Finger(-.0095, .0102, .13), Finger(.0095, .0098, .124), Finger(.0275, .0086, .108),
)
private val FINGERS = arrayOf(
    Finger(-.0305, .0101, 4.72, .001), Finger(-.0095, .0105, 5.0, .0025),
    Finger(.0113, .0101, 4.94, .0012), Finger(.0312, .0091, 4.6, -.001),
)

/** The fingers of an open hand: x along them, y out of the palm and z towards the little finger. */
private val OPEN_HAND by lazy {
    ReadyPart.of({ square(part((.024 - it.x) / .05)) }) {
        val side = ACROSS * -1.0
        fun stop(x: Double, z: Double, y: Double, wide: Double, thick: Double) = Stop(Vec(x, y, z), wide, thick)
        for (f in OPEN_FINGERS) {
            // It bends a little: up to the middle joint, down to the tip.
            val r = f.wide
            val l = f.tip - .062
            fun joint(x: Double, y: Double, wide: Double, thick: Double) =
                stop(x, f.across * (1 + max(0.0, x - .05) * 1.3), y, r * wide, r * thick)
            val tip = joint(f.tip, .0026, .88, .76)
            limb(
                side, joint(.046, .0005, .95, .88), joint(.061, -.0026, 1.06, 1.02), joint(.062 + .27 * l, -.004, .95, .9),
                joint(.062 + .5 * l, -.0044, 1.04, .98), joint(.062 + .72 * l, -.0024, .95, .87),
                joint(.062 + .86 * l, -.0004, .98, .85), tip, around = 14,
            )
            nail(tip, side, Vec(1.0, .16, 0.0).unit(), Vec(.16, -1.0, 0.0).unit(), .0074)
            // The tendon on the back of the hand.
            fun cord(x: Double, k: Double, up: Double) =
                stop(x, f.across * k, .0115 - surface(PALM, x, f.across * k) - up, .0026, .0017)
            limb(side, cord(.028, .8, -.0012), cord(.036, .87, 0.0), cord(.046, .95, .0004), cord(.058, 1.0, .0002), around = 8, thin = true)
        }
        val thumb = stop(.0605, -.0555, .0022, .009, .0078)
        limb(
            side, stop(-.008, -.014, -.0035, .003, .003), stop(-.003, -.021, -.003, .0115, .011),
            stop(.01, -.032, -.0028, .0145, .014), stop(.03, -.0465, -.0022, .0112, .011),
            stop(.0385, -.0505, -.002, .0106, .0102), stop(.047, -.053, -.001, .0098, .0092),
            stop(.0535, -.0545, .0005, .01, .0088), thumb, around = 14,
        )
        nail(thumb, side, Vec(1.0, 0.0, -.12).unit(), Vec(0.0, -1.0, 0.0), .0078)
        // The ball of the thumb with the web to the first finger, and the heel of the hand.
        limb(
            side, stop(-.004, -.012, -.001, .003, .002), stop(.002, -.018, .0016, .013, .0088),
            stop(.008, -.0245, .0022, .0165, .0098), stop(.022, -.0315, .0018, .0135, .0092),
            stop(.037, -.0365, .0005, .0105, .008), stop(.05, -.0385, .001, .007, .0062), around = 14,
        )
        limb(
            side, stop(-.004, .012, -.001, .003, .002), stop(.002, .0165, .0016, .0125, .0088),
            stop(.008, .0225, .0022, .0145, .0098), stop(.024, .0275, .0018, .0128, .0092),
            stop(.044, .0305, .0005, .0085, .0075), around = 14,
        )
    }
}

private val FISTS = HashMap<Double, ReadyPart>()

/**
 * The fingers and the thumb of a fist closed round a handle: x along the hand, with 0 in the middle of the handle, y out of
 * its back and z towards the little finger.
 */
private fun fingers(grip: Double) = synchronized(FISTS) {
    FISTS.getOrPut(grip) { ReadyPart.of({ toWrist(it.x) }) { closedFingers(grip) } }
}

private fun MeshBuilder.closedFingers(grip: Double) {
    /** The way out of the handle at angle [a], which goes from the wrist side over the back of the hand. */
    fun out(a: Double) = Vec(-cos(a), sin(a), 0.0)
    fun on(a: Double, r: Double, z: Double) = Vec(-cos(a) * r, sin(a) * r, z)

    /** A point on the hand itself. */
    fun sit(x: Double, y: Double, z: Double) = Vec(x, y + swell(grip, x), z)

    // The thicker the handle, the less far the fingers reach round it.
    val curl = .0237 / (grip + .0097)
    fun reach(a: Double) = 1.72 + (a - 1.72) * curl
    val back = Array(FIST.size) { FIST[it].run { Slice(along, wide, thick, high + swell(grip, along)) } }
    for (f in FINGERS) {
        val z = f.across
        val w = f.wide
        val h = w * .93
        val r = grip + h
        val e = reach(f.tip)
        val k = (f.tip - 3.2) / 5
        val tip = Stop(on(e, r - .0012, z), w * .87, h * .84)
        limb(
            ACROSS, Stop(sit(-.02, .0135, z * .94), w * .9, h * .85), Stop(sit(-.0045, .0282 + f.up, z * .98), w * 1.04, h * 1.08),
            Stop(on(1.95, r + .005 + f.up * .7, z), w * 1.03, h * 1.03), Stop(on(reach(2.45), r + .0008, z), w * .98, h * .95),
            Stop(on(reach(2.9), r + .0018, z), w * 1.04, h * 1.03), Stop(on(reach(3.2 + k), r - .0008, z), w * .97, h * .94),
            Stop(on(reach(3.2 + 2.6 * k), r - .0002, z), w * .99, h * .97), Stop(on(reach(f.tip - k), r - .001, z), w * .96, h * .93),
            tip, around = 14,
        )
        if (grip > .01) nail(tip, ACROSS, Vec(sin(e), cos(e), 0.0), out(e), .0066, .5 / r)
        // The tendon on the back of the hand.
        fun cord(x: Double, k: Double, up: Double) = Stop(Vec(x, surface(back, x, z * k) + up - .0004, z * k), .0026, .0017)
        limb(
            ACROSS, cord(-.048, .5, -.0012), cord(-.038, .64, .0002), cord(-.025, .8, .0004), cord(-.012, .92, -.0006),
            around = 8, thin = true,
        )
    }
    // An empty fist has no hole in it.
    val empty = grip < .01
    if (empty) pill(Vec(0.0, .001, -.03), Vec(0.0, .001, .031), grip + .0035, grip + .0035, Material.Body)
    // The thumb goes round the other side of the handle until its tip lies on the first two fingers.
    fun turn(a: Double) = -.7 + (a + .7) * curl.pow(.7)
    val before = Stop(if (empty) on(-1.98, .0335, -.0335) else on(turn(-1.88), grip + .0238, -.039), .0098, .0088)
    val tip = Stop(if (empty) on(-2.22, .0346, -.013) else on(turn(-2.2), grip + .0275, -.0295), .0088, .0078)
    limb(
        ACROSS, Stop(sit(-.074, .005, -.004), .012, .009), Stop(sit(-.055, .0012, -.0155), .0158, .0145),
        Stop(sit(-.041, -.006, -.026), .0165, .0152), Stop(sit(-.024, -.0175, -.0372), .0122, .0118),
        Stop(on(turn(-1.12), grip + .0118, -.0445), .0102, .0098), Stop(on(turn(-1.5), grip + .0155, -.0445), .0101, .0095), before, tip,
    )
    val y = (tip.at - before.at).unit()
    val x = ACROSS.square(y)
    val up = y cross x
    nail(tip, x, y, if ((up dot out(turn(-2.2))) < 0) up * -1.0 else up, .0076)
    // The web between the thumb and the first finger, the ball of the thumb, and the heel of the hand.
    limb(
        ACROSS, Stop(sit(-.058, .005, -.012), .012, .011), Stop(sit(-.043, .0035, -.025), .0145, .0115),
        Stop(sit(-.027, .0055, -.0345), .0125, .0095), Stop(sit(-.013, .0135, -.037), .008, .007),
    )
    limb(
        ACROSS, Stop(sit(-.078, .004, .001), .013, .008), Stop(sit(-.054, .0018, -.009), .0195, .0135),
        Stop(sit(-.037, .0005, -.0185), .0195, .013), Stop(sit(-.022, .0035, -.027), .0135, .009), around = 16,
    )
    limb(
        ACROSS, Stop(sit(-.08, .003, .004), .013, .007), Stop(sit(-.052, .0022, .0175), .0155, .0128),
        Stop(sit(-.032, .0055, .0235), .0158, .0122), Stop(sit(-.015, .0145, .0258), .0125, .0088), around = 16,
    )
}
