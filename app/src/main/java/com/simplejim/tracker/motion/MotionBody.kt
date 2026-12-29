package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal const val DEGREES = PI / 180
private val RIGHTWARD = Vec(0.0, 0.0, 1.0)
private val UPWARD = Vec(0.0, 1.0, 0.0)

/** A place and a tilt that machine parts, hands or feet can follow. */
internal class Frame(val origin: Vec, val angle: Double) {
    val x = Vec(cos(angle), sin(angle), 0.0)
    val y = Vec(-sin(angle), cos(angle), 0.0)
    fun at(p: Vec) = origin.plus(x, p.x).plus(y, p.y).plus(RIGHTWARD, p.z)
}

/** Up and forward directions of the pelvis, chest or head, leaning [degrees] forward from upright. */
internal class Lean(degrees: Double) {
    val up = Vec(sin(degrees * DEGREES), cos(degrees * DEGREES), 0.0)
    val forward = Vec(up.y, -up.x, 0.0)
}

internal class Toes(val ball: Vec, val direction: Vec, val up: Vec)

/** The joints on one side. [side] is 1 for the right and -1 for the left. */
internal class BodySide(val side: Int) {
    lateinit var hip: Vec
    lateinit var knee: Vec
    lateinit var kneeFront: Vec
    lateinit var ankle: Vec
    lateinit var toeDirection: Vec
    var footUp: Vec? = null

    /** How far the foot is tilted up, in degrees. */
    var tilt = 0.0
    var toes: Toes? = null
    lateinit var shoulder: Vec
    lateinit var elbow: Vec
    lateinit var elbowFront: Vec
    lateinit var hand: Vec

    /** Where the hand would be with a straight wrist. */
    lateinit var straightHand: Vec

    /** Forearm direction through the hand. */
    lateinit var along: Vec

    /** The line through the fist. */
    lateinit var axis: Vec

    /** The way the fingers point, for a hand that is not gripping anything. */
    var palm: Vec? = null

    /** The way an open palm faces. */
    var palmFace = Vec(0.0, -1.0, 0.0)

    /** Whether the pose bends this wrist. */
    var bentWrist = false

    /** How far the leg or arm is from reaching its target. Anything above a few millimetres is a bad pose. */
    var miss = 0.0
}

/** Works out where the body and bar are for one pose. */
internal class Body(val motion: Motion, val pose: Pose) {
    val pelvis = Lean(pose[Joint.Pelvis])
    val chest = Lean(pose[Joint.Chest])
    val hip: Vec
    val shoulders: Vec
    val p = Frame(Vec(pose[Joint.PX], pose[Joint.PY], 0.0), pose[Joint.PA] * DEGREES)
    val m = Frame(Vec(pose[Joint.MX], pose[Joint.MY], 0.0), pose[Joint.MA] * DEGREES)
    var bar: Vec
        private set
    val sides: List<BodySide>

    init {
        val shoulderOffset = spine(BodySize.SPINE - .035 + pose[Joint.Shrug]).plus(chest.forward, pose[Joint.Protract])
        // A bar carried on the body: how far up the spine it sits and how far in front of it.
        val carried = motion.carry?.let { (up, front) ->
            spine(up).plus(if (up > LOW_SPINE) chest.forward else pelvis.forward, front)
        }
        val hipX = if (carried != null && pose.has(Joint.BarX)) pose[Joint.BarX] - carried.x else pose[Joint.HipX]
        hip = Vec(hipX, pose[Joint.HipY], 0.0)
        shoulders = hip + shoulderOffset
        bar = when {
            carried != null -> hip + carried
            motion.barHangs -> {
                val dx = pose[Joint.BarX] - shoulders.x
                val dz = motion.grip - BodySize.SHOULDER
                val arm = BodySize.UPPER + BodySize.FORE - .002
                Vec(pose[Joint.BarX], shoulders.y - sqrt(arm * arm - dx * dx - dz * dz), 0.0)
            }
            else -> Vec(pose[Joint.BarX], pose[Joint.BarY], 0.0)
        }
        sides = listOf(side(1), side(-1))
        // Both arms reach for the bar where the pose puts it. Only when both wrists have bent does the bar move, half
        // way between the two hands, and then both hands close round it.
        if (motion.barbell && sides.any { it.bentWrist }) {
            val middle = sides[0].hand.mix(sides[1].hand, .5)
            bar = Vec(middle.x, middle.y, 0.0)
            for (o in sides) o.hand = Vec(middle.x, middle.y, o.hand.z)
        }
    }

    private fun spine(up: Double): Vec =
        if (up <= LOW_SPINE) pelvis.up * up else (pelvis.up * LOW_SPINE).plus(chest.up, up - LOW_SPINE)

    /** The point [up] metres along the spine from the hips. */
    fun at(up: Double) = hip + spine(up)

    private fun moving(anchor: Anchor) = if (anchor == Anchor.P) p else m

    private fun onBody(offset: Vec) =
        at(offset.y).plus(if (offset.y > LOW_SPINE) chest.forward else pelvis.forward, offset.x).plus(RIGHTWARD, offset.z)

    private fun place(anchor: Anchor?, x: Double, y: Double, z: Double): Vec {
        val offset = Vec(x, y, z)
        return when (anchor) {
            Anchor.P, Anchor.M -> moving(anchor).at(offset)
            Anchor.Body -> onBody(offset)
            else -> offset
        }
    }

    /** Finds a point on the equipment. [flip] is -1 for the copy on the other side. */
    fun find(place: Place, flip: Int = 1): Vec {
        val offset = Vec(place.offset.x, place.offset.y, place.offset.z * flip)
        val side = side(place, flip)
        return when (place.anchor) {
            Anchor.World -> offset
            Anchor.P, Anchor.M -> moving(place.anchor).at(offset)
            Anchor.Bar -> bar + offset
            Anchor.Body -> onBody(offset)
            Anchor.Hand -> side.hand + offset
            Anchor.Elbow -> side.elbow + offset
            Anchor.Knee -> side.knee + offset
            Anchor.Ankle -> side.ankle + offset
            Anchor.Shoulder -> side.shoulder + offset
            Anchor.Hip -> side.hip + offset
            // Along the line through a fist: metres from its middle, towards the little finger. Then a share of the way to
            // the middle of frame p, for ropes that bend.
            Anchor.Grip -> side.hand.plus(side.axis, offset.x).let { if (offset.y == 0.0) it else it.mix(p.origin, offset.y) }
            // On the straight line from a fist to a fixed point: the ring of a handle that a cable pulls on.
            Anchor.Pull -> {
                val end = place.toward!!
                side.hand.plus((Vec(end.x, end.y, end.z * flip) - side.hand).unit(), offset.x)
            }
        }
    }

    fun side(place: Place, flip: Int) = sides[if (place.right == flip > 0) 0 else 1]

    private fun side(q: Int): BodySide {
        val o = BodySide(q)
        val feet = motion.feet
        fun get(joint: Joint) = pose.side(joint, q)
        fun get(joint: Joint, missing: Double) = pose.side(joint, q).let { if (it.isNaN()) missing else it }

        o.hip = hip + Vec(0.0, 0.0, q * BodySize.HIP)
        val out = get(Joint.Toe, motion.toe) * DEGREES
        val heel = get(Joint.Heel)
        val tilt = get(Joint.FootA).takeUnless(Double::isNaN) ?: feet.angle.takeUnless(Double::isNaN) ?: -heel
        val flat = Vec(cos(out), 0.0, q * sin(out))
        var direction = feet.direction ?: flat
        if (!tilt.isNaN()) {
            val a = tilt * DEGREES + if (feet.on != null) moving(feet.on).angle else 0.0
            o.tilt = tilt
            direction = Vec(cos(a) * cos(out), sin(a), q * cos(a) * sin(out))
            o.footUp = Vec(-sin(a) * cos(out), cos(a), -q * sin(a) * sin(out))
        }
        o.toeDirection = direction
        val x = get(Joint.FootX, feet.x)
        val y = get(Joint.FootY, feet.y)
        val z = q * get(Joint.FootZ, feet.z)
        o.ankle = when {
            feet.hang -> hip + Vec(x, y, z)
            // Up on the toes: the ball of the foot stays where it is.
            !heel.isNaN() -> Vec(x + .13 * cos(out), y, z + q * .13 * sin(out))
                .plus(direction, -.13).plus(o.footUp ?: UPWARD, .085)
            else -> place(feet.on, x, .085 + y, z)
        }
        val pole = when {
            !get(Joint.KneeX).isNaN() -> Vec(get(Joint.KneeX), get(Joint.KneeY, 0.0), q * get(Joint.KneeZ, 0.0))
            motion.knee != null -> Vec(motion.knee.x, motion.knee.y, q * motion.knee.z)
            else -> direction + Vec(0.0, 0.0, q * .12)
        }
        val leg = reach(o.hip, o.ankle, BodySize.THIGH, BodySize.SHIN, pole)
        o.knee = leg.middle
        o.kneeFront = leg.front

        // Toes stay flat while the ball of the foot is on the ground, and straighten as it lifts off.
        val lean = if (tilt.isNaN()) 0.0 else tilt
        if (lean < 0 && lean > -115 && feet.on == null && !feet.hang) {
            val ball = o.ankle.plus(direction, .13).plus(o.footUp ?: UPWARD, -.085)
            val down = (1.4 - abs(ball.y - motion.ground) / .04).coerceIn(0.0, 1.0)
            if (down > 0) {
                val a = lean * DEGREES * (1 - down)
                o.toes = Toes(ball, flat * cos(a) + UPWARD * sin(a), flat * -sin(a) + UPWARD * cos(a))
            }
        }

        o.shoulder = shoulders + Vec(0.0, 0.0, q * (BodySize.SHOULDER + get(Joint.Widen, 0.0)))
        o.hand = if (get(Joint.HandX).isNaN()) bar + Vec(0.0, 0.0, q * motion.grip)
            else place(motion.hands, get(Joint.HandX), get(Joint.HandY), q * get(Joint.HandZ))
        val arm = reach(
            o.shoulder, o.hand, BodySize.UPPER, BodySize.FORE,
            Vec(get(Joint.ElbowX), get(Joint.ElbowY), q * get(Joint.ElbowZ)),
        )
        o.elbow = arm.middle
        o.elbowFront = arm.front * -1.0
        o.miss = max(leg.miss, arm.miss)
        turnHand(o, ::get)
        return o
    }

    /** The way the hand is turned: the line through the fist, and any bend at the wrist. */
    private fun turnHand(o: BodySide, get: (Joint) -> Double) {
        val q = o.side
        val forearm = (o.hand - o.elbow).unit()
        val hold = motion.holdOf(q)
        val posed = !get(Joint.HoldX).isNaN()
        val want = when {
            posed -> Vec(get(Joint.HoldX), get(Joint.HoldY).orZero(), get(Joint.HoldZ).orZero())
            hold.grip == Grip.Under -> Vec(0.0, 0.0, -1.0)
            hold.grip == Grip.Neutral -> forearm cross RIGHTWARD
            else -> hold.way ?: RIGHTWARD
        }
        val turned = Vec(want.x, want.y, if (hold.grip == Grip.Neutral && !posed) want.z else q * want.z).unit()
        o.axis = if (abs(turned dot forearm) < .9) turned else (forearm cross Vec(.01, 0.0, q.toDouble())).unit()
        o.along = forearm
        o.straightHand = o.hand
        val bend = get(Joint.Wrist)
        if (!bend.isNaN()) {
            // In degrees towards the palm.
            val palmar = (o.axis cross forearm).unit() * -q.toDouble()
            o.along = forearm * cos(bend * DEGREES) + palmar * sin(bend * DEGREES)
            o.hand = o.elbow.mix(o.straightHand, .8).plus(o.along, .065)
            o.bentWrist = true
        }
        if (hold.grip == Grip.Flat) {
            val p = if (get(Joint.PalmX).isNaN()) motion.palmOf(q)
                else Vec(get(Joint.PalmX), get(Joint.PalmY), get(Joint.PalmZ))
            o.palm = Vec(p.x, p.y, q * p.z).unit()
            // What the open palm rests on: the floor below it, unless the exercise says otherwise.
            o.palmFace = if (motion.palmOnChest) chest.forward * -1.0 else motion.palmFace ?: o.palmFace
        }
    }

    private class Reach(val middle: Vec, val front: Vec, val miss: Double)

    private companion object {
        /** The spine bends here, between pelvis and chest. */
        const val LOW_SPINE = .2

        fun Double.orZero() = if (isNaN()) 0.0 else this

        /** Bends a two-bone arm or leg so it goes from [a] to [b], with the joint pointing towards [pole]. */
        fun reach(a: Vec, b: Vec, first: Double, second: Double, pole: Vec): Reach {
            val gap = b - a
            val length = gap.length()
            val axis = gap.unit()
            val m = min(length, first + second - 1e-4)
            val x = (first * first - second * second + m * m) / (2 * m)
            val h = sqrt(max(0.0, first * first - x * x))
            val front = pole.square(axis)
            return Reach(a.plus(axis, x).plus(front, h), front, length - m)
        }
    }
}

/** A piece of equipment, placed for one moment. */
internal sealed class Part(val color: GearColor, val held: Boolean, val ride: Boolean)
internal class Rod(val a: Vec, val b: Vec, val radius: Double, color: GearColor, held: Boolean, ride: Boolean) :
    Part(color, held, ride)
internal class Box(
    val center: Vec, val axes: List<Vec>, val size: Vec, val skin: Machine?, color: GearColor, held: Boolean, ride: Boolean,
) : Part(color, held, ride)
internal class Disc(val center: Vec, val axis: Vec, val radius: Double, val width: Double, color: GearColor, held: Boolean, ride: Boolean) :
    Part(color, held, ride)

internal fun Body.equipment(): List<Part> {
    val out = ArrayList<Part>()
    for (g in motion.gear) for (flip in if (g.both) BOTH else ONE) {
        if (g.rod != null) {
            out += Rod(find(g.rod.first, flip), find(g.rod.second, flip), g.radius, g.color ?: GearColor.Frame, g.held, g.ride)
        } else if (g.box != null) {
            val tilt = g.tilt * DEGREES + when (g.on) { Anchor.P -> p.angle; Anchor.M -> m.angle; else -> 0.0 }
            val yaw = g.yaw * DEGREES * flip
            val x = Vec(cos(tilt) * cos(yaw), sin(tilt), -sin(yaw) * cos(tilt))
            val z = Vec(sin(yaw), 0.0, cos(yaw))
            out += Box(find(g.box, flip), listOf(x, z cross x, z), g.size!!, g.skin, g.color ?: GearColor.Pad, g.held, g.ride)
        } else if (g.disc != null) {
            val axis = g.axisHand?.let { side(it, flip).axis } ?: Vec(g.axis.x, g.axis.y, g.axis.z * flip).unit()
            out += Disc(find(g.disc, flip).plus(axis, g.shift), axis, g.radius, g.width, g.color ?: GearColor.Plate, g.held, g.ride)
        }
    }
    val d = motion.dumbbell
    for (o in sides) if (if (o.side > 0) motion.dumbbellRight else motion.dumbbellLeft) {
        out += Rod(o.hand.plus(o.axis, -d.half), o.hand.plus(o.axis, d.half), .014, GearColor.Steel, held = true, ride = false)
        for (end in BOTH) {
            out += Disc(o.hand.plus(o.axis, end * (d.half + d.width / 2)), o.axis, d.radius, d.width, GearColor.Plate, held = false, ride = false)
        }
    }
    return out
}

private val BOTH = intArrayOf(1, -1)
private val ONE = intArrayOf(1)

/** The whole travel of the bar or handle, from its lowest to its highest point. */
internal fun Motion.barPath(): List<Vec> {
    val all = List(61) { i -> Body(this, sample(i / 60.0 * duration).first).let { body -> track?.let(body::find) ?: body.bar } }
    val high = all.indices.maxBy { all[it].y }
    val low = all.indices.minBy { all[it].y }
    return all.subList(min(high, low), max(high, low) + 1)
}
