package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONObject

// Works out where every muscle of the 3D figure is. The muscles follow the pose, so they shorten, bulge, stretch and
// slide with the joints. There is no drawing here.

internal val SIDEWAYS = Vec(0.0, 0.0, 1.0)

internal fun ease(t: Double) = t * t * (3 - 2 * t)
internal fun part(x: Double) = x.coerceIn(0.0, 1.0)

/** From 0 to 1 and no further, starting and ending softly. */
internal fun step(x: Double) = ease(part(x))

/** A smooth curve through four numbers, from [b] at 0 to [c] at 1. */
internal fun curve(a: Double, b: Double, c: Double, d: Double, t: Double): Double {
    val s = t * t
    val q = s * t
    return (a * (-t + 2 * s - q) + b * (2 - 5 * s + 3 * q) + c * (t + 4 * s - 3 * q) + d * (q - s)) / 2
}

/** The same through four points. */
internal fun curve(a: Vec, b: Vec, c: Vec, d: Vec, t: Double) =
    Vec(curve(a.x, b.x, c.x, d.x, t), curve(a.y, b.y, c.y, d.y, t), curve(a.z, b.z, c.z, d.z, t))

/** The size of a body part at one place: half its width and depth, and how far it is shifted forward and outward. */
internal class Girth(val wide: Double, val deep: Double, val forward: Double, val outward: Double)

/** Rows of place, half width, half depth, shift forward and shift outward. The muscles lie on top of these shapes. */
internal class Shape(private vararg val rows: DoubleArray) {
    val first get() = rows[0][0]
    private val known = HashMap<Double, Girth>()

    private val fifty = arrayOfNulls<Girth>(KEPT)
    private val twoHundred = arrayOfNulls<Girth>(KEPT)

    @Synchronized
    fun at(t: Double): Girth = known.getOrPut(t) { work(t) }

    /**
     * Nearly the same, between two places that are kept, 50 or, when [fine], 200 of them to one length. The surface has
     * no steps for a point that slides along it.
     */
    fun near(t: Double, fine: Boolean = false): Girth {
        val x = t * if (fine) 200 else 50
        val i = floor(x).toInt()
        val u = x - i
        val a = kept(i, fine)
        val b = kept(i + 1, fine)
        fun mix(p: Double, q: Double) = p + (q - p) * u
        return Girth(mix(a.wide, b.wide), mix(a.deep, b.deep), mix(a.forward, b.forward), mix(a.outward, b.outward))
    }

    private fun kept(i: Int, fine: Boolean): Girth {
        val all = if (fine) twoHundred else fifty
        return all[i + BEFORE] ?: work(i / if (fine) 200.0 else 50.0).also { all[i + BEFORE] = it }
    }

    private fun work(t: Double): Girth {
        var i = 0
        while (i < rows.size - 2 && rows[i + 1][0] < t) i++
        val u = ((t - rows[i][0]) / (rows[i + 1][0] - rows[i][0])).coerceIn(0.0, 1.0)
        fun value(n: Int): Double {
            fun row(j: Int) = rows[j.coerceIn(0, rows.size - 1)].getOrElse(n) { 0.0 }
            return curve(row(i - 1), row(i), row(i + 1), row(i + 2), u)
        }
        return Girth(value(1), value(2), value(3), value(4))
    }

    private companion object {
        /** Places kept, and how many of them lie before 0. */
        const val KEPT = 160
        const val BEFORE = 20
    }
}

private fun row(vararg n: Double) = n

/** Everything that keeps its distance round the shoulder joint is this much bigger on the fuller body. */
internal const val BALL = 1.18

/**
 * The rows of a plain body part, made fuller. [growth] holds places with how much wider and deeper the part is there. A
 * share of what comes on goes forwards or outwards, so that the back of the trunk and the inside of the thigh stay in place.
 */
private fun fuller(growth: List<DoubleArray>, vararg rows: DoubleArray, forward: Double = 0.0, outward: Double = 0.0) =
    Shape(*rows.map { r ->
        var i = 0
        while (i < growth.size - 2 && growth[i + 1][0] < r[0]) i++
        val a = growth[i]
        val b = growth[i + 1]
        val u = part((r[0] - a[0]) / (b[0] - a[0]))
        val wide = r[1] * (a[1] + (b[1] - a[1]) * u)
        val deep = r[2] * (a[2] + (b[2] - a[2]) * u)
        row(r[0], wide, deep, r[3] + (deep - r[2]) * forward, r.getOrElse(4) { 0.0 } + (wide - r[1]) * outward)
    }.toTypedArray())

private val ARM = fuller(
    listOf(row(-.14, 1.18, 1.18), row(.2, 1.19, 1.19), row(.55, 1.19, 1.19), row(.8, 1.08, 1.08), row(.95, 1.0, 1.0)),
    row(-.14, .036, .04, 0.0, -.008), row(-.06, .046, .049, 0.0, -.004), row(.06, .049, .05, 0.0, 0.0),
    row(.2, .045, .047, 0.0, .002), row(.36, .04, .043, 0.0, .002), row(.55, .038, .042, 0.0, .001),
    row(.75, .037, .04, 0.0, 0.0), row(.9, .038, .037, 0.0, 0.0), row(1.0, .037, .035, 0.0, 0.0),
)

internal val BodyPart.shape: Shape get() = SHAPES[ordinal]

private val SHAPES = BodyPart.entries.map { part ->
    when (part) {
        BodyPart.Trunk -> fuller(
            listOf(
                row(-.08, 1.0, 1.01), row(.03, 1.01, 1.02), row(.12, 1.0, 1.0), row(.2, 1.01, 1.0), row(.3, 1.1, 1.03),
                row(.38, 1.14, 1.055), row(.46, 1.14, 1.06), row(.54, 1.08, 1.05),
            ),
            row(-.075, .0004, .0004, -.006), row(-.074, .022, .02, -.006), row(-.07, .044, .037, -.007),
            row(-.06, .07, .055, -.008), row(-.03, .124, .085, -.012), row(.03, .157, .1, -.014), row(.09, .15, .095, -.01),
            row(.16, .131, .086, 0.0), row(.22, .129, .088, .005), row(.29, .144, .099, .008), row(.36, .163, .11, .008),
            row(.42, .168, .104, .002), row(.46, .15, .086, -.008), row(.495, .096, .058, -.016), row(.522, .05, .044, -.014),
            row(.538, .002, .002, -.014), forward = 1.0,
        )
        BodyPart.Neck -> fuller(
            listOf(row(-.1, 1.16, 1.12), row(.6, 1.11, 1.08), row(1.1, 1.0, 1.0)),
            row(-.1, .062, .06, 0.0), row(.3, .053, .054, 0.0), row(.7, .05, .053, 0.0), row(1.1, .048, .053, 0.0),
        )
        BodyPart.Thigh -> fuller(
            listOf(
                row(-.05, 1.02, 1.03), row(.2, 1.06, 1.05), row(.5, 1.1, 1.07), row(.78, 1.06, 1.04), row(.92, 1.02, 1.01),
                row(1.0, 1.0, 1.0),
            ),
            row(-.05, .062, .066, 0.0, 0.0), row(.05, .078, .084, 0.0, 0.0), row(.2, .08, .086, .002, .003),
            row(.4, .072, .079, .006, .005), row(.6, .061, .066, .007, .002), row(.78, .053, .054, .006, -.002),
            row(.9, .049, .05, .006, -.002), row(1.0, .046, .049, .006, 0.0), outward = 1.0,
        )
        BodyPart.Shin -> fuller(
            listOf(
                row(0.0, 1.0, 1.0), row(.1, 1.02, 1.02), row(.25, 1.12, 1.12), row(.5, 1.09, 1.09), row(.75, 1.02, 1.02),
                row(.9, 1.0, 1.0),
            ),
            row(0.0, .046, .048, .005, 0.0), row(.09, .045, .047, .001, 0.0), row(.2, .047, .05, -.006, .001),
            row(.33, .046, .049, -.01, 0.0), row(.5, .04, .043, -.009, 0.0), row(.7, .031, .034, -.004, 0.0),
            row(.88, .027, .032, -.002, 0.0), row(1.0, .031, .036, 0.0, 0.0),
        )
        BodyPart.ArmTop, BodyPart.Arm -> ARM
        BodyPart.Forearm, BodyPart.Ulna -> fuller(
            listOf(row(0.0, 1.0, 1.0), row(.12, 1.1, 1.1), row(.3, 1.16, 1.18), row(.55, 1.1, 1.14), row(.85, 1.0, 1.0)),
            row(0.0, .037, .035, 0.0, 0.0), row(.12, .039, .035, 0.0, .002), row(.28, .038, .034, 0.0, .003),
            row(.5, .033, .029, 0.0, .002), row(.75, .027, .022, 0.0, 0.0), row(1.0, .026, .019, 0.0, 0.0),
        )
        BodyPart.Elbow -> Shape(
            row(0.0, .037, .035, 0.0, 0.0), row(.5, .037, .037, -.002, 0.0), row(1.0, .037, .035, 0.0, 0.0),
        )
        BodyPart.ElbowPoint -> Shape(row(0.0, .037, .037, 0.0, 0.0), row(1.0, .037, .037, 0.0, 0.0))
        BodyPart.Knee -> Shape(*Array(13) { i ->
            val h = (i - 6) * .008
            sqrt(.0026 - h * h).let { row(h, it, it, .004, 0.0) }
        })
        BodyPart.Heel -> Shape(row(0.0, .03, .05, 0.0, 0.0), row(.03, .03, .066, 0.0, 0.0), row(.06, .03, .072, 0.0, 0.0))
        BodyPart.Blade, BodyPart.BladeTip -> Shape(*listOf(0.0, .008, .016, .024, .032, .038, .043, .047, .049).map { h ->
            (sqrt(.0025 - h * h) * BALL).let { row(h * BALL, it, it, 0.0, 0.0) }
        }.toTypedArray())
    }
}

/** A [SkinPoint] with everything worked out that does not depend on the pose. */
internal class SkinSpot(val part: BodyPart, val along: Double, angle: Double, val lift: Double) {
    val girth = part.shape.at(along)
    val sin = sin(angle)
    val cos = cos(angle)
}

/**
 * One row of a muscle, from one edge to the other. A third point says where its middle lies, so that the row runs in a
 * curve. A row of five points gives every place itself, each on its own part of the body.
 */
internal class SkinRow(private vararg val points: SkinPoint) {
    val first get() = points[0]
    val last get() = points[1]

    /** Where the points of the net lie, or null when they lie on a straight line from one part to another. */
    val spots: List<SkinSpot>? = when {
        points.size > 3 -> points.map { SkinSpot(it.part, it.along, it.angle, it.lift) }
        first.part != last.part -> null
        else -> List(Lifter.POINTS) {
            val x = it / (Lifter.POINTS - 1.0)
            fun on(value: (SkinPoint) -> Double): Double {
                val a = value(first)
                val b = value(last)
                return a + (b - a) * x + if (points.size < 3) 0.0 else 4 * x * (1 - x) * (value(points[2]) - (a + b) / 2)
            }
            SkinSpot(first.part, on(SkinPoint::along), on(SkinPoint::angle), on(SkinPoint::lift))
        }
    }
}

/** A cross-section of a body part: its middle, the way out to the side and to the front, and how deep the chest is. */
internal class Section(val center: Vec, val front: Vec, val out: Vec, val depth: Double = 1.0) {
    fun at(x: Double, y: Double) = Vec(
        center.x + out.x * x + front.x * y, center.y + out.y * x + front.y * y, center.z + out.z * x + front.z * y,
    )
}

/** A straight part of a limb, from the joint at [start] to [end]. */
internal class Bone(val start: Vec, val end: Vec, toFront: Vec, side: Int) {
    val axis = (end - start).unit()
    val length = (end - start).length()
    val front = toFront.square(axis)
    val out = (axis cross front) * side.toDouble()

    /** How far it is turned round its own axis at a place along it. */
    private var turn: ((Double) -> Double)? = null

    fun turning(by: (Double) -> Double) = apply { turn = by }

    fun at(t: Double): Section = turnedAt(t).let { Section(start.mix(end, t), it.front, it.out) }

    /** Which way it faces at [t], measured from its start. */
    fun turnedAt(t: Double): Section {
        val a = turn?.invoke(t) ?: return Section(start, front, out)
        val c = cos(a)
        val s = sin(a)
        return Section(start, (front * c).plus(out, s), (out * c).plus(front, -s))
    }
}

/** The plane two parts of a bent limb press against, through [at]. They stay on the side that [away] points to. */
internal class Fold(val at: Vec, val away: Vec)

/** Which way a hand is turned: out of its back, towards the thumb, and the way the fingers or the forearm point. */
internal class HandWay(val along: Vec, val back: Vec, val thumb: Vec)

/** The lifter at one moment, with everything the muscles hang on. */
internal class Lifter(val body: Body, val breath: Double = 0.0, val whip: Double = 0.0) {
    val motion get() = body.motion
    val gear by lazy(LazyThreadSafetyMode.NONE) { body.equipment() }
    val machines by lazy(LazyThreadSafetyMode.NONE) { body.machines() }
    private val shrug = body.pose[Joint.Shrug]
    val headUp: Vec
    val headFront: Vec
    val headCenter: Vec
    private val nape: Vec
    private val neckStart: Vec
    val sides: List<LifterSide>

    /** Which way the spine turns where it bends between pelvis and chest. */
    private val turn = body.chest.up - body.pelvis.up

    init {
        val lean = Lean(body.pose[Joint.Head] + body.pose[Joint.Chest])
        headUp = lean.up
        headFront = lean.forward
        headCenter = body.at(.49).plus(body.chest.forward, -.012).plus(headUp, .175).plus(headFront, .018)
        nape = headCenter.plus(headUp, -.05).plus(headFront, -.016)
        neckStart = body.at(.475).plus(body.chest.forward, -.012)
        sides = body.sides.map { LifterSide(this, it) }
    }

    /** Whether both sides do the same, so that the left one is a mirror picture of the right one. */
    val twins by lazy(LazyThreadSafetyMode.NONE) {
        val (a, b) = body.sides
        fun same(p: Vec?, q: Vec?) = if (p == null || q == null) p == q
            else abs(p.x - q.x) + abs(p.y - q.y) + abs(p.z + q.z) < 1e-6
        abs(a.tilt - b.tilt) < 1e-6 && same(a.hip, b.hip) && same(a.knee, b.knee) && same(a.ankle, b.ankle) &&
            same(a.toeDirection, b.toeDirection) && same(a.kneeFront, b.kneeFront) && same(a.shoulder, b.shoulder) &&
            same(a.elbow, b.elbow) && same(a.hand, b.hand) && same(a.straightHand, b.straightHand) && same(a.axis, b.axis) &&
            same(a.along, b.along) && same(a.elbowFront, b.elbowFront) && same(a.palm, b.palm) && same(a.palmFace, b.palmFace)
    }

    fun trunk(q: Double, out: Vec): Section {
        val rise = shrug * .75 * step((q - .3) / .12)
        // The spine bends in a curve from .1 to .3, not in one corner.
        val bend = (.1 - abs(q - .2)).coerceAtLeast(0.0)
        val front = body.pelvis.forward.mix(body.chest.forward, step((q - .1) / .2)).unit()
        val depth = 1 + breath * step((q - .16) / .14) * part((.5 - q) / .08)
        return Section(body.at(q).plus(body.chest.up, rise).plus(turn, 2.5 * bend * bend), front, out, depth)
    }

    /** Lifted shoulders take the root of the neck with them, less and less towards the head. */
    fun neck(t: Double, out: Vec) = Section(
        neckStart.mix(nape, t).plus(body.chest.up, shrug * .75 * part(1.5 - 1.5 * t)),
        body.chest.forward.mix(headFront, part(t)).unit(), out,
    )

    /**
     * Fills [into] with [NET] numbers for each muscle: a net of 5 by 5 points, then what the muscle looks like. The
     * fourth number of a point is how long the muscle is next to its resting length. [soon] is the same lifter a moment
     * later, which tells whether a muscle is shortening.
     */
    fun muscles(soon: Lifter, into: FloatArray) {
        var put = 0
        for ((s, side) in sides.withIndex()) {
            if (s == 1 && twins && motion.coloredSide == 0) return mirror(into)
            for ((i, strip) in STRIPS.withIndex()) {
                val net = side.net(i)
                val role = role(strip, side.joints.side)
                // One that is working also hardens, most while it shortens and least while it gives way.
                val next = if (role == MAIN || role == SUPPORT) soon.sides[s].net(i).length else net.length
                val quick = (net.length - next) / REST_LENGTHS[i] / .004
                val pull = quick / sqrt(1 + quick * quick)
                val work = when (role) { MAIN -> .75 + .25 * pull; SUPPORT -> .4 + .15 * pull; else -> 0.0 }
                val stretch = (net.length / REST_LENGTHS[i]).toFloat()
                for (p in net.points) {
                    into[put++] = p.x.toFloat()
                    into[put++] = p.y.toFloat()
                    into[put++] = p.z.toFloat()
                    into[put++] = stretch
                }
                into[put++] = role.toFloat()
                into[put++] = (strip.fibres * net.outside).toFloat()
                into[put++] = strip.thickness(net.length, REST_LENGTHS[i], work).toFloat()
                into[put++] = strip.pen.toFloat()
                into[put++] = strip.start.toFloat()
                into[put++] = strip.end.toFloat()
                into[put++] = work.toFloat()
                // A number of its own, so that no two muscles have the same fibres.
                into[put++] = (i * 7.31 + if (strip.box) 1000 else 0).toFloat()
            }
        }
    }

    /** Copies the right side to the left. What lies on the other side of a strip is then its outside. */
    private fun mirror(into: FloatArray) {
        val half = STRIPS.size * NET
        into.copyInto(into, half, 0, half)
        for (muscle in half until half * 2 step NET) {
            for (i in 0 until POINTS * POINTS) into[muscle + i * 4 + 2] *= -1f
            into[muscle + POINTS * POINTS * 4 + 1] *= -1f
        }
    }

    private fun role(strip: Strip, side: Int) = when {
        strip.tendon -> TENDON
        strip.muscle == null -> BODY
        motion.coloredSide != 0 && motion.coloredSide != side && strip.muscle != Muscle.Core -> BODY
        strip.muscle in motion.main -> MAIN
        strip.muscle in motion.support -> SUPPORT
        else -> BODY
    }

    companion object {
        /** Points across and along each net. */
        const val POINTS = 5

        /** Places in the texture for one muscle, of four numbers each. */
        const val WIDE = POINTS * POINTS + 2
        const val NET = WIDE * 4

        const val BODY = 0
        const val MAIN = 1
        const val SUPPORT = 2
        const val TENDON = 3

        val MUSCLE_COUNT = STRIPS.size * 2

        /** The muscles when standing with the arms hanging. */
        private val REST: List<Net> by lazy {
            val rest = Motion(JSONObject(
                """{"id":"rest","name":"Rest","cam":[0,0],"view":[0,0,2],"main":[],"support":[],"props":[],"toe":10,
                "feet":{"x":-0.05,"z":0.13},"steps":[{"move":1,"hold":1,"label":"","pose":{"hipX":-0.02,"hipY":0.945,
                "pelvis":2,"chest":0,"head":0,"handX":0.03,"handY":0.82,"handZ":0.27,"elbowX":-1,"elbowY":0,
                "elbowZ":0.35}}]}""",
            ))
            val side = Lifter(Body(rest, rest.sample(0.0).first)).sides[0]
            STRIPS.map { Net(it, side) }
        }
        val REST_LENGTHS by lazy { DoubleArray(STRIPS.size) { REST[it].length } }
        val REST_FACING by lazy { IntArray(STRIPS.size) { REST[it].outside } }
    }
}

/** The bones on one side of the lifter. */
internal class LifterSide(private val lifter: Lifter, val joints: BodySide) {
    private val sideways = SIDEWAYS * joints.side.toDouble()
    val body get() = lifter.body
    val chest get() = lifter.body.chest
    val pelvis get() = lifter.body.pelvis
    val breast = lifter.trunk(.4, sideways)
    val wrist = joints.elbow.mix(joints.straightHand, if (joints.palm != null) .86 else .8)
    val hand = handWay()
    val arm: Bone
    val forearm: Bone

    /** The forearm without the turn that the hand gives it. */
    private val ulna: Bone
    private val armTop: Bone
    val thigh = Bone(joints.hip, joints.knee, joints.kneeFront, joints.side)
    val shin = Bone(joints.knee, joints.ankle, joints.kneeFront, joints.side)

    /** How far the knee is bent: 0 up to 45 degrees, 1 from 90 on. */
    val kneeBend = step((.7 - (thigh.axis dot shin.axis)) / .7)

    /** How far the thigh is lifted towards the belly: 0 up to 20 degrees, 1 from 120 on. */
    val hipBend = step((hipAngle() - 20) / 100)

    /** How far the foot points down: 0 with the shin leaning well over it, .3 standing, 1 high on the toes. */
    val tiptoe = step(((shin.axis dot joints.toeDirection) + .5) / 1.1)

    /** How far the elbow is bent: 0 up to 40 degrees, 1 from 145 on. */
    val elbowFold: Double
    private val elbowBend: Double
    private val armFold: Fold
    private val forearmFold: Fold

    /** How far up the arm points: 1 straight up, -1 straight down. */
    private val rise: Double

    init {
        val upper = (joints.elbow - joints.shoulder).unit()
        val fore = (joints.straightHand - joints.elbow).unit()
        val armFront = bend(joints.elbow, joints.straightHand, upper)
        arm = Bone(joints.shoulder, joints.elbow, armFront, joints.side)
        rise = arm.axis dot chest.up

        // The upper arm bone turns with the elbow: further down the arm the shoulder's muscles follow that turn part of the way.
        armTop = Bone(joints.shoulder, joints.elbow, shoulderFront(upper, chest), joints.side)
        val to = armFront.square(armTop.axis).unit()
        val d = (atan2(to dot armTop.out, to dot armTop.front) / DEGREES + 485) % 360 - 125
        val low = 1 - step(rise * 1.5)
        val roll = (.62 + .15 * low) * DEGREES * d / (1 + (d / (145 + 40 * low)).pow(4)).pow(.25) *
            step((d + 125) / 40) * step((235 - d) / 40)
        armTop.turning { roll * step(it / .42) }

        // The forearm turns with the hand, more and more towards the wrist: palm forward is angle 0 there, thumb 90.
        ulna = Bone(joints.elbow, wrist, bend(joints.elbow, joints.shoulder, fore), joints.side)
        var turn = atan2(-(hand.thumb dot ulna.front), hand.thumb dot ulna.out)
        if (turn > 1.6) turn -= 2 * PI
        turn = turn.coerceIn(-3.4, 1.2)
        forearm = Bone(joints.elbow, wrist, ulna.front, joints.side)
        forearm.turning {
            val x = part((it - .03) / .95)
            turn * x * (.55 + x * (1.35 - .9 * x))
        }

        elbowBend = acos((arm.axis dot forearm.axis).coerceIn(-1.0, 1.0))
        elbowFold = step((elbowBend / DEGREES - 40) / 105)
        // Flesh on either side of a bent elbow stops at the plane that halves the bend.
        val half = (arm.axis + forearm.axis).unit()
        armFold = Fold(joints.elbow, half * -1.0)
        forearmFold = Fold(joints.elbow, half)
    }

    /** The bend of the hip in degrees. */
    fun hipAngle() = atan2(thigh.axis dot pelvis.forward, -(thigh.axis dot pelvis.up)) / DEGREES

    private fun handWay(): HandWay {
        val fingers = joints.palm
        if (fingers != null) {
            val down = joints.palmFace.square(fingers)
            return HandWay(fingers, down * -1.0, (fingers cross down).unit() * joints.side.toDouble())
        }
        val along = joints.along.square(joints.axis)
        return HandWay(along, (joints.axis cross along) * joints.side.toDouble(), joints.axis * -1.0)
    }

    /** The bend of the elbow says which side is the front of the arm. A straight arm leaves that to the pose. */
    private fun bend(from: Vec, to: Vec, axis: Vec): Vec {
        val d = (to - from).unit()
        val p = d.plus(axis, -(d dot axis))
        return if (p.length() > .12) p else joints.elbowFront
    }

    /**
     * Which way the front of the shoulder faces for any arm direction. It swings along with the arm, and turns back
     * out as the arm goes overhead, as a real upper arm does, so there is no pose where it can snap round.
     */
    private fun shoulderFront(axis: Vec, chest: Lean): Vec {
        val swing = atan2(axis.z * joints.side, axis dot chest.forward)
        val lift = acos((-(axis dot chest.up)).coerceIn(-1.0, 1.0))
        val back = step((lift / DEGREES - 60) / 100)
        val a = -swing + back * (2 * swing - PI)
        return (chest.forward * (cos(a) * cos(lift) * cos(swing) - sin(a) * sin(swing)))
            .plus(chest.up, cos(a) * sin(lift))
            .plus(sideways, cos(a) * cos(lift) * sin(swing) + sin(a) * cos(swing))
    }

    // The shoulder blade turns up and in as the arm goes above the shoulder, so its rim always lies beside the arm. That
    // also takes its tip, where the traps end, in towards the neck.
    private val blade = chest.up.plus(arm.axis, -1.2 * ease((rise + 1) / 2).pow(3)).plus(sideways, -.6 * step(rise)).unit()
    private val bladeFront = chest.forward.square(blade)
    private val bladeOut = (bladeFront cross blade) * joints.side.toDouble()
    private val tipIn = .046 * BALL * blade.z * joints.side
    private val tipLow = 1 - .5 * step(rise + .2)

    // The kneecap hangs on the shin by its tendon, so it stays nearer the shin than the thigh as the knee bends.
    private val kneeFront = joints.kneeFront.let { it.square(shin.axis) * .6 + it }.unit()
    private val kneeSide = (shin.axis cross kneeFront).unit()
    private val kneeUp = kneeSide cross kneeFront

    /** Which way the top of the foot faces, and its outside. */
    val footUp = joints.footUp
        ?: (if (lifter.motion.feet.direction != null) (joints.knee - joints.ankle).unit() else Vec(0.0, 1.0, 0.0))
            .square(joints.toeDirection)
    val footOut = (joints.toeDirection cross footUp).unit() * joints.side.toDouble()

    fun section(part: BodyPart, t: Double): Section = when (part) {
        BodyPart.Trunk -> lifter.trunk(t, sideways)
        BodyPart.Neck -> lifter.neck(t, sideways)
        BodyPart.ArmTop -> armTop.at(t)
        BodyPart.Arm -> arm.at(t)
        BodyPart.Elbow -> {
            val center = joints.elbow.plus(if (t < .5) arm.axis else forearm.axis, (t - .5) * .03)
            Section(center, (arm.front * cos(elbowBend * t)).plus(arm.axis, -sin(elbowBend * t)), arm.out)
        }
        BodyPart.ElbowPoint -> {
            // Down the back of the upper arm first, then round the elbow. The point of the elbow turns with the forearm.
            val g = (.9 * elbowBend + .8) * t - .72
            val a = g.coerceAtLeast(0.0)
            Section(
                joints.elbow.plus(arm.axis, g.coerceAtMost(0.0) * .037),
                (arm.front * cos(a)).plus(arm.axis, -sin(a)), arm.out, .945 + .08 * step(elbowBend / 1.7),
            )
        }
        BodyPart.Forearm -> forearm.at(t)
        BodyPart.Ulna -> ulna.at(t)
        BodyPart.Thigh -> thigh.at(t)
        BodyPart.Shin -> shin.at(t)
        BodyPart.Knee -> Section(joints.knee.plus(kneeUp, t), kneeFront, kneeSide * joints.side.toDouble())
        BodyPart.Heel -> Section(joints.ankle.plus(footUp, -t), joints.toeDirection, footOut)
        BodyPart.Blade -> Section(joints.shoulder.plus(blade, t), bladeFront, bladeOut)
        BodyPart.BladeTip -> Section(joints.shoulder.plus(chest.up, t * tipLow).plus(sideways, tipIn), chest.forward, sideways)
    }

    fun limb(part: BodyPart) = when (part) {
        BodyPart.Arm -> arm
        BodyPart.Forearm -> forearm
        BodyPart.Thigh -> thigh
        else -> error("$part is not a limb")
    }

    /** What a part of the arm presses against in the bend of the elbow. */
    fun fold(part: BodyPart) = when (part) { BodyPart.Arm -> armFold; BodyPart.Forearm -> forearmFold; else -> null }

    /** The way out of the upper arm at an angle round it, as the shoulder sees it, [t] along the arm. */
    fun armWay(degrees: Double, t: Double = 0.0): Vec {
        val section = armTop.turnedAt(t)
        return (section.front * cos(degrees * DEGREES)).plus(section.out, sin(degrees * DEGREES))
    }

    fun net(muscle: Int) = Net(STRIPS[muscle], this, Lifter.REST_LENGTHS[muscle], Lifter.REST_FACING[muscle])

    fun skin(p: SkinPoint) = on(section(p.part, p.along), p.part.shape.at(p.along), sin(p.angle), cos(p.angle), p.lift)

    // The points of a row often lie at the same place along a part, so the last section is kept.
    private var lastPart: BodyPart? = null
    private var lastAlong = 0.0
    private lateinit var lastSection: Section

    fun place(spot: SkinSpot): Vec {
        if (spot.part != lastPart || spot.along != lastAlong) {
            lastSection = section(spot.part, spot.along)
            lastPart = spot.part
            lastAlong = spot.along
        }
        return on(lastSection, spot.girth, spot.sin, spot.cos, spot.lift)
    }

    private fun on(section: Section, girth: Girth, sin: Double, cos: Double, lift: Double) =
        section.at(girth.outward + sin * (girth.wide + lift), girth.forward + cos * (girth.deep * section.depth + lift))

    fun joint(anchor: Anchor) = when (anchor) {
        Anchor.Hip -> joints.hip
        Anchor.Knee -> joints.knee
        else -> joints.shoulder
    }
}
