package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONObject

// Works out where every muscle of the 3D figure is. The muscles follow the pose, so they shorten, bulge, stretch and
// slide with the joints. There is no drawing here.

internal val SIDEWAYS = Vec(0.0, 0.0, 1.0)

internal fun ease(t: Double) = t * t * (3 - 2 * t)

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

    @Synchronized
    fun at(t: Double): Girth = known.getOrPut(t) {
        var i = 0
        while (i < rows.size - 2 && rows[i + 1][0] < t) i++
        val u = ((t - rows[i][0]) / (rows[i + 1][0] - rows[i][0])).coerceIn(0.0, 1.0)
        fun value(n: Int): Double {
            fun row(j: Int) = rows[j.coerceIn(0, rows.size - 1)].getOrElse(n) { 0.0 }
            return curve(row(i - 1), row(i), row(i + 1), row(i + 2), u)
        }
        Girth(value(1), value(2), value(3), value(4))
    }
}

private fun row(vararg n: Double) = n

private val ARM = Shape(
    row(-.14, .036, .04, 0.0, -.008), row(-.06, .046, .049, 0.0, -.004), row(.06, .049, .05, 0.0, 0.0),
    row(.2, .045, .047, 0.0, .002), row(.36, .04, .043, 0.0, .002), row(.55, .038, .042, 0.0, .001),
    row(.75, .037, .04, 0.0, 0.0), row(.9, .038, .037, 0.0, 0.0), row(1.0, .037, .035, 0.0, 0.0),
)

internal val BodyPart.shape: Shape get() = SHAPES[ordinal]

private val SHAPES = BodyPart.entries.map { part ->
    when (part) {
        BodyPart.Trunk -> Shape(
            row(-.075, .0004, .0004, -.006), row(-.074, .022, .02, -.006), row(-.07, .044, .037, -.007),
            row(-.06, .07, .055, -.008), row(-.03, .124, .085, -.012), row(.03, .157, .1, -.014), row(.09, .15, .095, -.01),
            row(.16, .131, .086, 0.0), row(.22, .129, .088, .005), row(.29, .144, .099, .008), row(.36, .163, .11, .008),
            row(.42, .168, .104, .002), row(.46, .15, .086, -.008), row(.495, .096, .058, -.016), row(.522, .05, .044, -.014),
            row(.538, .002, .002, -.014),
        )
        BodyPart.Neck -> Shape(
            row(-.1, .062, .06, 0.0), row(.3, .053, .054, 0.0), row(.7, .05, .053, 0.0), row(1.1, .048, .053, 0.0),
        )
        BodyPart.Thigh -> Shape(
            row(-.05, .062, .066, 0.0, 0.0), row(.05, .078, .084, 0.0, 0.0), row(.2, .08, .086, .002, .003),
            row(.4, .072, .079, .006, .005), row(.6, .061, .066, .007, .002), row(.78, .053, .054, .006, -.002),
            row(.9, .049, .05, .006, -.002), row(1.0, .046, .049, .006, 0.0),
        )
        BodyPart.Shin -> Shape(
            row(0.0, .046, .048, .005, 0.0), row(.09, .045, .047, .001, 0.0), row(.2, .047, .05, -.006, .001),
            row(.33, .046, .049, -.01, 0.0), row(.5, .04, .043, -.009, 0.0), row(.7, .031, .034, -.004, 0.0),
            row(.88, .027, .032, -.002, 0.0), row(1.0, .031, .036, 0.0, 0.0),
        )
        BodyPart.ArmTop, BodyPart.Arm -> ARM
        BodyPart.Forearm -> Shape(
            row(0.0, .037, .035, 0.0, 0.0), row(.12, .039, .035, 0.0, .002), row(.28, .038, .034, 0.0, .003),
            row(.5, .033, .029, 0.0, .002), row(.75, .027, .022, 0.0, 0.0), row(1.0, .026, .019, 0.0, 0.0),
        )
        BodyPart.Elbow -> Shape(
            row(0.0, .037, .035, 0.0, 0.0), row(.5, .037, .037, -.002, 0.0), row(1.0, .037, .035, 0.0, 0.0),
        )
        BodyPart.Knee -> Shape(*Array(13) { i ->
            val h = (i - 6) * .008
            sqrt(.0026 - h * h).let { row(h, it, it, .004, 0.0) }
        })
        BodyPart.Heel -> Shape(row(0.0, .03, .05, 0.0, 0.0), row(.03, .03, .066, 0.0, 0.0), row(.06, .03, .072, 0.0, 0.0))
        BodyPart.Blade, BodyPart.BladeTip -> Shape(*listOf(0.0, .008, .016, .024, .032, .038, .043, .047, .049).map { h ->
            sqrt(.0025 - h * h).let { row(h, it, it, 0.0, 0.0) }
        }.toTypedArray())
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
    private val shrug = body.pose[Joint.Shrug]
    val headUp: Vec
    val headFront: Vec
    val headCenter: Vec
    private val nape: Vec
    private val neckStart: Vec
    val sides: List<LifterSide>

    init {
        val lean = Lean(body.pose[Joint.Head] + body.pose[Joint.Chest])
        headUp = lean.up
        headFront = lean.forward
        headCenter = body.at(.49).plus(body.chest.forward, -.012).plus(headUp, .175).plus(headFront, .018)
        nape = headCenter.plus(headUp, -.05).plus(headFront, -.016)
        neckStart = body.at(.475).plus(body.chest.forward, -.012)
        sides = body.sides.map { LifterSide(this, it) }
    }

    fun trunk(q: Double, out: Vec): Section {
        val w = ((q - .3) / .12).coerceIn(0.0, 1.0)
        val rise = shrug * .75 * ease(w) * ((.535 - q) / .05).coerceIn(0.0, 1.0)
        val front = body.pelvis.forward.mix(body.chest.forward, ease(((q - .1) / .2).coerceIn(0.0, 1.0))).unit()
        val depth = 1 + breath * ease(((q - .16) / .14).coerceIn(0.0, 1.0)) * ((.5 - q) / .08).coerceIn(0.0, 1.0)
        return Section(body.at(q).plus(body.chest.up, rise), front, out, depth)
    }

    fun neck(t: Double, out: Vec) =
        Section(neckStart.mix(nape, t), body.chest.forward.mix(headFront, t.coerceIn(0.0, 1.0)).unit(), out)

    /**
     * Fills [into] with [NET] numbers for each muscle: a net of 5 by 5 points, then what the muscle looks like. [soon]
     * is the same lifter a moment later, which tells whether a muscle is shortening.
     */
    fun muscles(soon: Lifter, into: FloatArray) {
        var put = 0
        for ((s, side) in sides.withIndex()) for ((i, strip) in STRIPS.withIndex()) {
            val net = side.net(i)
            val role = role(strip, side.joints.side)
            // One that is working also hardens a little, most while it shortens.
            val next = if (role == MAIN || role == SUPPORT) soon.sides[s].net(i).length else net.length
            val pull = ((net.length - next) / REST_LENGTHS[i] / .012).coerceIn(-1.0, 1.0)
            val work = when (role) { MAIN -> .75 + .25 * pull; SUPPORT -> .4 + .15 * pull; else -> 0.0 }
            for (p in net.points) {
                into[put++] = p.x.toFloat()
                into[put++] = p.y.toFloat()
                into[put++] = p.z.toFloat()
                put++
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
    val chest get() = lifter.body.chest
    val pelvis get() = lifter.body.pelvis
    val hips get() = lifter.body.hip
    val breast = lifter.trunk(.4, sideways)
    val wrist = joints.elbow.mix(joints.straightHand, if (joints.palm != null) .86 else .8)
    val hand = handWay()
    val arm: Bone
    val forearm: Bone
    private val armTop: Bone
    val thigh = Bone(joints.hip, joints.knee, joints.kneeFront, joints.side)
    val shin = Bone(joints.knee, joints.ankle, joints.kneeFront, joints.side)

    /** How far the knee is bent: 0 up to 45 degrees, 1 from 90 on. */
    val kneeBend = ease(((.7 - (thigh.axis dot shin.axis)) / .7).coerceIn(0.0, 1.0))
    private val elbowBend: Double
    private val armFold: Fold
    private val forearmFold: Fold

    init {
        val upper = (joints.elbow - joints.shoulder).unit()
        val fore = (joints.straightHand - joints.elbow).unit()
        val armFront = bend(joints.elbow, joints.straightHand, upper)
        arm = Bone(joints.shoulder, joints.elbow, armFront, joints.side)

        // The upper arm bone turns with the elbow: further down the arm the shoulder's muscles follow that turn part of the way.
        armTop = Bone(joints.shoulder, joints.elbow, shoulderFront(upper, chest), joints.side)
        val to = armFront.square(armTop.axis).unit()
        val d = (atan2(to dot armTop.out, to dot armTop.front) / DEGREES + 485) % 360 - 125
        val roll = .62 * DEGREES * d / (1 + (d / 120).pow(4)).pow(.25) *
            ease(((d + 125) / 40).coerceIn(0.0, 1.0)) * ease(((235 - d) / 40).coerceIn(0.0, 1.0))
        armTop.turning { roll * ease((it / .42).coerceIn(0.0, 1.0)) }

        // The forearm turns with the hand, more and more towards the wrist: palm forward is angle 0 there, thumb 90.
        forearm = Bone(joints.elbow, wrist, bend(joints.elbow, joints.shoulder, fore), joints.side)
        var turn = atan2(-(hand.thumb dot forearm.front), hand.thumb dot forearm.out)
        if (turn > 1.6) turn -= 2 * PI
        turn = turn.coerceIn(-3.4, 1.2)
        forearm.turning { turn * ease(((it - .06) / .9).coerceIn(0.0, 1.0)) }

        elbowBend = acos((arm.axis dot forearm.axis).coerceIn(-1.0, 1.0))
        // Flesh on either side of a bent elbow stops at the plane that halves the bend.
        val half = (arm.axis + forearm.axis).unit()
        armFold = Fold(joints.elbow, half * -1.0)
        forearmFold = Fold(joints.elbow, half)
    }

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
        val back = ease(((lift / DEGREES - 60) / 100).coerceIn(0.0, 1.0))
        val a = -swing + back * (2 * swing - PI)
        return (chest.forward * (cos(a) * cos(lift) * cos(swing) - sin(a) * sin(swing)))
            .plus(chest.up, cos(a) * sin(lift))
            .plus(sideways, cos(a) * cos(lift) * sin(swing) + sin(a) * cos(swing))
    }

    // The shoulder blade turns up and in as the arm goes above the shoulder, so its rim always lies beside the arm. That
    // also takes its tip, where the traps end, in towards the neck.
    private val rise = arm.axis dot chest.up
    private val blade = chest.up.plus(arm.axis, -1.2 * ease((rise + 1) / 2)).plus(sideways, -.6 * ease(rise.coerceIn(0.0, 1.0))).unit()
    private val bladeFront = chest.forward.square(blade)
    private val bladeOut = (bladeFront cross blade) * joints.side.toDouble()
    private val tipIn = -.042 * ease(((rise + .5) / 1.3).coerceIn(0.0, 1.0))

    // The kneecap hangs on the shin by its tendon, so it stays nearer the shin than the thigh as the knee bends.
    private val kneeFront = joints.kneeFront.let { it.square(shin.axis) * .6 + it }.unit()
    private val kneeSide = (shin.axis cross kneeFront).unit()
    private val kneeUp = kneeSide cross kneeFront
    private val footUp = joints.footUp
        ?: (if (lifter.motion.feet.direction != null) (joints.knee - joints.ankle).unit() else Vec(0.0, 1.0, 0.0))
            .square(joints.toeDirection)
    private val footOut = (joints.toeDirection cross footUp).unit() * joints.side.toDouble()

    fun section(part: BodyPart, t: Double): Section = when (part) {
        BodyPart.Trunk -> lifter.trunk(t, sideways)
        BodyPart.Neck -> lifter.neck(t, sideways)
        BodyPart.ArmTop -> armTop.at(t)
        BodyPart.Arm -> arm.at(t)
        BodyPart.Elbow -> {
            val center = joints.elbow.plus(if (t < .5) arm.axis else forearm.axis, (t - .5) * .03)
            Section(center, (arm.front * cos(elbowBend * t)).plus(arm.axis, -sin(elbowBend * t)), arm.out)
        }
        BodyPart.Forearm -> forearm.at(t)
        BodyPart.Thigh -> thigh.at(t)
        BodyPart.Shin -> shin.at(t)
        BodyPart.Knee -> Section(joints.knee.plus(kneeUp, t), kneeFront, kneeSide * joints.side.toDouble())
        BodyPart.Heel -> Section(joints.ankle.plus(footUp, -t), joints.toeDirection, footOut)
        BodyPart.Blade -> Section(joints.shoulder.plus(blade, t), bladeFront, bladeOut)
        BodyPart.BladeTip -> Section(joints.shoulder.plus(chest.up, t).plus(sideways, tipIn), chest.forward, sideways)
    }

    fun limb(part: BodyPart) = when (part) {
        BodyPart.Arm -> arm
        BodyPart.Forearm -> forearm
        BodyPart.Thigh -> thigh
        else -> error("$part is not a limb")
    }

    /** What a part of the arm presses against in the bend of the elbow. */
    fun fold(part: BodyPart) = when (part) { BodyPart.Arm -> armFold; BodyPart.Forearm -> forearmFold; else -> null }

    /** The way out of the upper arm at an angle round it, as the shoulder sees it. */
    fun armWay(degrees: Double) = (armTop.front * cos(degrees * DEGREES)).plus(armTop.out, sin(degrees * DEGREES))

    fun net(muscle: Int) = Net(STRIPS[muscle], this, Lifter.REST_LENGTHS[muscle], Lifter.REST_FACING[muscle])

    fun skin(p: SkinPoint) = skin(p.part, p.along, p.angle, p.lift)

    fun skin(part: BodyPart, along: Double, angle: Double, lift: Double): Vec {
        val section = section(part, along)
        val girth = part.shape.at(along)
        return section.at(
            girth.outward + sin(angle) * (girth.wide + lift),
            girth.forward + cos(angle) * (girth.deep * section.depth + lift),
        )
    }

    fun joint(anchor: Anchor) = when (anchor) {
        Anchor.Hip -> joints.hip
        Anchor.Knee -> joints.knee
        else -> joints.shoulder
    }
}

/**
 * How fast the body travels. The path of a lift never changes. Lifting starts with a push, slows through the hardest
 * part a little before half way, then speeds up again. Lowering is held back evenly and braked before the turn.
 */
internal class MotionPace(private val motion: Motion) {
    private class Trip(val from: Double, val to: Double, val pace: DoubleArray)

    private val trips: List<Trip>

    init {
        val ends = ArrayList<Pair<Double, Double>>()
        var t = 0.0
        var from = 0.0
        for (step in motion.steps) {
            t += step.move
            if (step.hold > .1) {
                ends += from to t
                from = t + step.hold
            }
            t += step.hold
        }
        // An exercise with two trips between rests is lifted on the shorter one and lowered on the longer one.
        trips = if (ends.size == 2 && abs(from - motion.duration) < 1e-6) {
            val lift = if (ends[0].second - ends[0].first < ends[1].second - ends[1].first) 0 else 1
            ends.mapIndexed { i, (a, b) -> Trip(a, b, if (i == lift) LIFT else LOWER) }
        } else emptyList()
    }

    fun at(seconds: Double): Double {
        val length = motion.duration
        val t = ((seconds % length) + length) % length
        val trip = trips.find { t > it.from && t < it.to } ?: return min(t, length - 1e-6)
        val x = (t - trip.from) / (trip.to - trip.from) * PARTS
        val i = min(PARTS - 1, x.toInt())
        return trip.from + (trip.to - trip.from) * (trip.pace[i] + (trip.pace[i + 1] - trip.pace[i]) * (x - i))
    }

    private companion object {
        const val PARTS = 200
        val LIFT = table { u -> (u * (1 - u)).pow(1.15) * (1 - .42 * exp(-((u - .43) / .15).pow(2))) }
        val LOWER = table { u -> min(1.0, u / .3).pow(1.2) * min(1.0, (1 - u) / .38).pow(1.4) }

        /** Turns a speed into a place in time. The poses are already eased, so that is taken out again. */
        fun table(speed: (Double) -> Double): DoubleArray {
            val sum = DoubleArray(PARTS + 1)
            for (i in 0 until PARTS) sum[i + 1] = sum[i] + speed((i + .5) / PARTS)
            return DoubleArray(PARTS + 1) {
                val s = sum[it] / sum[PARTS]
                var a = 0.0
                var b = 1.0
                repeat(30) {
                    val m = (a + b) / 2
                    if (ease(m) < s) a = m else b = m
                }
                (a + b) / 2
            }
        }
    }
}

/** Where to look from: [turn] degrees round the lifter and [height] degrees above. */
internal class Eye(turn: Double, height: Double) {
    val toViewer = Vec(sin(turn * DEGREES) * cos(height * DEGREES), sin(height * DEGREES), cos(turn * DEGREES) * cos(height * DEGREES))
    val right = Vec(cos(turn * DEGREES), 0.0, -sin(turn * DEGREES))
    val up = toViewer cross right
}

/** One exercise in motion. Keep one for as long as the exercise is on screen. */
internal class MotionPlayer(val motion: Motion) {
    private val pace = MotionPace(motion)

    private fun body(seconds: Double) = Body(motion, motion.sample(pace.at(seconds)).first)

    /** The step that belongs to [seconds]. */
    fun step(seconds: Double) = motion.sample(pace.at(seconds)).second

    fun lifter(seconds: Double) = Lifter(
        body(seconds),
        // Breathe in on the way down, and hold through the hard part.
        breath = .03 * (.5 + .5 * sin(seconds / motion.duration * 2 * PI)), whip = whip(seconds),
    )

    fun muscles(lifter: Lifter, seconds: Double, into: FloatArray) =
        lifter.muscles(Lifter(body(seconds + motion.duration * .004)), into)

    /** A heavy bar bends: its ends lag behind when it speeds up, and sag a little under the plates. */
    private fun whip(seconds: Double): Double {
        val load = motion.load
        if (!motion.barbell || load.bend != 0.0 || load.plate < .15 || load.end < .8) return 0.0
        val h = .07
        val push = (body(seconds + h).bar.y - 2 * body(seconds).bar.y + body(seconds - h).bar.y) / (h * h)
        return ((9.8 + push) / 9.8).coerceIn(-.4, 2.2) * .02
    }
}
