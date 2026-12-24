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

// Hands, fingers and nails. Everything is in metres.

private fun square(x: Double) = x * x

/** Collects the points of a closed skin, ring after ring. */
internal class RingPoints(rings: Int, private val around: Int) {
    val points = DoubleArray(rings * around * 3)
    val circle = MeshBuilder.circle(around)
    private var size = 0
    val rings get() = size / around / 3

    fun add(p: Vec) {
        points[size++] = p.x
        points[size++] = p.y
        points[size++] = p.z
    }

    inline fun ring(at: (cos: Double, sin: Double) -> Vec) {
        for (j in 0 until around) add(at(circle[j * 2], circle[j * 2 + 1]))
    }

    fun addTo(mesh: MeshBuilder, material: Material) = mesh.rings(points, rings, around, material)
}

/** A place along a finger, with half its width and half its thickness there. */
private class Stop(val at: Vec, val wide: Double, val thick: Double)

/** One cross-section of the palm: where it is, half its width and thickness, and how high it lies. */
private class Slice(val along: Double, val wide: Double, val thick: Double, val high: Double, val lean: Double = 0.0)

private class FingerRoot(val across: Double, val wide: Double, val tip: Double, val up: Double)

/** One smooth skin along a curved line with a round end. [side] is the way its width points. */
private fun MeshBuilder.limb(side: Vec, vararg stops: Stop, around: Int = 12) {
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
    val out = RingPoints(last * 3 + 1 + ROUND_END.size, around)
    var way = side
    fun ring(p: Vec, wide: Double, thick: Double) {
        val x = side.square(way)
        val y = way cross x
        out.ring { c, s -> p.plus(x, s * wide).plus(y, c * thick) }
    }
    var end = stops[last]
    for (k in 0..last * 3) {
        val x = k / 3.0
        end = spot(x)
        way = (spot(min(last.toDouble(), x + .05)).at - spot(max(0.0, x - .05)).at).unit()
        ring(end.at, end.wide, end.thick)
    }
    for (k in ROUND_END) ring(end.at.plus(way, end.thick * k), end.wide * sqrt(1 - k * k), end.thick * sqrt(1 - k * k))
    out.addTo(this, Material.Body)
}

private val ROUND_END = doubleArrayOf(.3, .6, .82, .95, .999)

/** A finger nail on a finger tip at [o]. [x] is across, [y] towards the tip and [z] out of the back of the finger. */
private fun MeshBuilder.nail(o: Vec, x: Vec, y: Vec, z: Vec, wide: Double, thick: Double, long: Double) {
    val out = RingPoints(NAIL.size, 12)
    for ((k, up) in NAIL) out.ring { c, s ->
        val u = s * k * .74
        val v = c * k
        o.plus(x, u * wide).plus(y, v * long).plus(z, thick * sqrt(1 - u * u) + up - if (v > 0) .0012 * v * v else 0.0)
    }
    out.addTo(this, Material.Tendon)
}

private val NAIL = arrayOf(doubleArrayOf(.02, .0007), doubleArrayOf(.5, .0007), doubleArrayOf(.88, .0006), doubleArrayOf(1.0, -.0009))

/** How high the back of the hand is at a place along it and across it. */
private fun surface(slices: Array<Slice>, x: Double, z: Double): Double {
    var i = 0
    while (i < slices.size - 2 && slices[i + 1].along < x) i++
    val a = slices[i]
    val b = slices[i + 1]
    val u = (x - a.along) / (b.along - a.along)
    fun mix(p: Double, q: Double) = p + (q - p) * u
    return mix(a.high, b.high) + mix(a.thick, b.thick) * (1 - min(1.0, abs(z) / mix(a.wide, b.wide)).pow(2.35)).pow(.425)
}

/** Adds the hand on [side]. A fist closes round a grip [grip] metres thick. */
internal fun MeshBuilder.hand(side: LifterSide, grip: Double) {
    val o = side.joints
    val way = side.hand
    val wrist = side.section(BodyPart.Forearm, .97)
    val under = wrist.front * -1.0
    val palm = RingPoints(12, 28)
    fun ring(c: Vec, y: Vec, wide: Double, thick: Double, x: Vec = way.thumb, soft: Double = .85) = palm.ring { e, q ->
        c.plus(x, wide * sign(q) * abs(q).pow(soft)).plus(y, thick * sign(e) * abs(e).pow(soft))
    }
    ring(wrist.center, under, .0262, .0188, wrist.out, 1.0)
    ring(side.wrist, under, .0266, .019, wrist.out, 1.0)
    if (o.palm != null) openHand(o, way, under, wrist.out, palm, ::ring) else fist(o, side.wrist, way, grip, palm, ::ring)
}

private fun MeshBuilder.openHand(
    o: BodySide, way: HandWay, under: Vec, wristOut: Vec, palm: RingPoints, ring: (Vec, Vec, Double, Double, Vec, Double) -> Unit,
) {
    /** The point [x] metres towards the fingers, [z] away from the thumb and [y] into what the hand rests on. */
    fun at(x: Double, z: Double, y: Double = 0.0) = o.hand.plus(way.along, x).plus(way.thumb, -z).plus(way.back, -y)
    val straight = (o.along dot way.along).coerceIn(0.0, 1.0)
    for (k in doubleArrayOf(.15, .4, .65, .9)) {
        val m = under.mix(way.back, k).unit()
        val thick = .0205 - .004 * k
        val middle = at(.016 - .034 * straight * (1 - k), 0.0, -.024).plus(m, -thick)
        ring(middle, m, .029 + .005 * k, thick, wristOut.mix(way.thumb, k).unit(), .85)
    }
    for (s in PALM) ring(at(s.along, 0.0, .0115 - s.high), way.back, s.wide, s.thick, way.thumb, .85)
    palm.addTo(this, Material.Body)
    for ((z, middle, end, r) in OPEN_FINGERS) {
        limb(
            way.thumb, Stop(at(.048, z), r, r), Stop(at(.062, z * 1.02, -.002), r * 1.04, r * 1.04),
            Stop(at((.062 + middle) / 2, z * 1.05, -.002), r * .95, r * .92), Stop(at(middle, z * 1.08), r, r * .96),
            Stop(at(end, z * 1.1, .0025), r * .88, r * .78),
        )
        nail(at(end + .001, z * 1.1, .0022), way.thumb, way.along, way.back, r * .88, r * .78, .0062)
        // The tendon on the back of the hand.
        fun cord(x: Double, k: Double, up: Double) = Stop(at(x, z * k, .0115 - surface(PALM, x, z * k) - up), .0026, .0017)
        limb(way.thumb, cord(.028, .8, -.0012), cord(.036, .87, 0.0), cord(.046, .95, .0004), cord(.058, 1.0, .0004), around = 8)
    }
    limb(
        way.thumb, Stop(at(-.01, -.018, -.004), .014, .014), Stop(at(.01, -.032, -.003), .0145, .0145),
        Stop(at(.03, -.047, -.002), .0115, .0112), Stop(at(.045, -.0515, -.0005), .0102, .0098), Stop(at(.058, -.054, .002), .0094, .0084),
    )
    nail(at(.059, -.054, .002), way.thumb, way.along, way.back, .0094, .0084, .0068)
    // The ball of the thumb.
    limb(
        way.thumb, Stop(at(-.004, -.02, -.001), .013, .0115), Stop(at(.014, -.032, -.0015), .014, .011),
        Stop(at(.034, -.038, -.0005), .0115, .009), Stop(at(.05, -.0385, .001), .007, .0065),
    )
}

private fun MeshBuilder.fist(
    o: BodySide, wrist: Vec, way: HandWay, grip: Double, palm: RingPoints, ring: (Vec, Vec, Double, Double, Vec, Double) -> Unit,
) {
    val axis = o.axis
    val sideways = wrist - o.hand.plus(way.along, -.065)

    /** The way out of the grip at angle [a] from the palm. */
    fun out(a: Double) = (way.along * -cos(a)).plus(way.back, sin(a))
    fun on(a: Double, r: Double, z: Double) = o.hand.plus(out(a), r).plus(axis, z)

    /** A point on the hand itself: [x] along the forearm, [y] up from it and [z] along the grip. */
    fun sit(x: Double, y: Double, z: Double) = o.hand.plus(way.along, x).plus(sideways, square((-x / .065).coerceIn(0.0, 1.1)))
        .plus(way.back, y + (grip - .014) * ((x + .05) / .04).coerceIn(0.0, 1.0)).plus(axis, z)
    for (s in FIST) ring(sit(s.along, s.high, 0.0), way.back.plus(way.along, -s.lean).unit(), s.wide, s.thick, way.thumb, .85)
    palm.addTo(this, Material.Body)
    // The thicker the grip, the less far the fingers reach round it.
    val curl = .0237 / (grip + .0097)
    fun reach(a: Double) = 1.72 + (a - 1.72) * curl
    for (f in FINGERS) {
        val z = f.across
        val w = f.wide
        val h = w * .93
        val r = grip + h
        val e = reach(f.tip)
        limb(
            axis, Stop(sit(-.02, .0165 + f.up * .5, z * .94), w * .9, h * .9), Stop(sit(-.005, .0275 + f.up, z * .98), w * 1.02, h * 1.04),
            Stop(on(1.9, r + .0085 + f.up, z), w * 1.04, h * 1.04), Stop(on(reach(2.35), r + .005, z), w * .97, h * .94),
            Stop(on(reach(2.8), r + .0055, z), w * 1.03, h * 1.02), Stop(on(reach(3.2), r + .001, z), w * .96, h * .93),
            Stop(on(reach(3.6), r + .0012, z), w * .97, h * .95), Stop(on(e, r, z), w * .87, h * .84),
        )
        nail(on(e, r, z), axis, (on(e + .05, r, z) - on(e, r, z)).unit(), out(e), w * .87, h * .84, .0058)
        // The tendon on the back of the hand.
        fun cord(x: Double, k: Double, up: Double) = Stop(sit(x, surface(FIST, x, z * k) + up - .0004, z * k), .0026, .0017)
        limb(axis, cord(-.048, .5, -.0012), cord(-.038, .64, .0002), cord(-.025, .8, .0004), cord(-.012, .92, -.0006), around = 8)
    }
    val tip = on(-2.45, grip + .0215, -.043)
    val before = on(-2.05, grip + .015, -.0445)
    limb(
        axis, Stop(sit(-.066, .003, -.008), .011, .01), Stop(sit(-.054, -.001, -.0165), .0148, .0138),
        Stop(sit(-.041, -.008, -.026), .017, .0155), Stop(sit(-.024, -.0195, -.0375), .0125, .0118),
        Stop(on(-1.2, grip + .0125, -.0435), .0098, .0094), Stop(on(-1.62, grip + .0112, -.045), .0102, .0095),
        Stop(before, .0098, .0088), Stop(tip, .0088, .0078),
    )
    val y = (tip - before).unit()
    val x = axis.square(y)
    val up = y cross x
    nail(tip, x, y, if ((up dot out(-2.45)) < 0) up * -1.0 else up, .0088, .0078, .0066)
    // The ball of the thumb, and the fold between thumb and first finger.
    limb(
        axis, Stop(sit(-.058, .005, -.012), .012, .011), Stop(sit(-.043, .0035, -.025), .0145, .0115),
        Stop(sit(-.027, .0055, -.0345), .0125, .0095), Stop(sit(-.013, .0135, -.037), .008, .007),
    )
    limb(
        axis, Stop(sit(-.062, .002, .012), .012, .0115), Stop(sit(-.045, .0002, .0195), .0145, .0125),
        Stop(sit(-.028, .0082, .0235), .015, .0112), Stop(sit(-.012, .0165, .0255), .011, .008),
    )
}

private val PALM = arrayOf(
    Slice(.024, .0375, .0155, .0155), Slice(.036, .0395, .0144, .0144), Slice(.05, .0412, .0128, .0128),
    Slice(.061, .038, .0103, .0113), Slice(.069, .031, .0066, .0106), Slice(.073, .02, .001, .0085),
)
private val FIST = arrayOf(
    Slice(-.05, .0345, .0195, .0055, .12), Slice(-.036, .038, .0175, .0125, .32), Slice(-.021, .0408, .0155, .02, .42),
    Slice(-.007, .0422, .0138, .0262, .36), Slice(.003, .0405, .0112, .0292, .2), Slice(.009, .036, .006, .0288, .1),
)
private val FINGERS = arrayOf(
    FingerRoot(-.0305, .0101, 4.2, .001), FingerRoot(-.0095, .0105, 4.45, .0025),
    FingerRoot(.0113, .0101, 4.4, .0012), FingerRoot(.0312, .0091, 4.15, -.001),
)

/** Across, where the middle joint and the tip are, and the thickness. */
private val OPEN_FINGERS = arrayOf(
    doubleArrayOf(-.028, .097, .118, .0098), doubleArrayOf(-.0095, .103, .13, .0102),
    doubleArrayOf(.0095, .1, .124, .0098), doubleArrayOf(.0275, .09, .108, .0086),
)
