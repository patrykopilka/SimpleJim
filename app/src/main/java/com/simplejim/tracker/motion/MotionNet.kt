package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Where one muscle is, and how it slides over the joints and gives way to the rest of the body. Nothing may sink into a
// limb, so points that would are pushed out again.

private const val N = Lifter.POINTS
private fun part(x: Double) = x.coerceIn(0.0, 1.0)
private fun step(x: Double) = ease(part(x))
private operator fun Vec.unaryMinus() = this * -1.0
private fun near(t: Double, steps: Int) = Math.round(t * steps) / steps.toDouble()

/** How far the belly of a muscle stands out at each point of its net. */
private val BELLY = Array(N) { i ->
    DoubleArray(N) { j -> (sin(PI * i / 4) + 1e-9).pow(.72) * sqrt(1 - (j / 2.0 - 1).pow(2)) }
}

/** The most a muscle stands out, in metres. It keeps its volume: shorter than its [rest] length means thicker. */
internal fun Strip.thickness(length: Double, rest: Double?, work: Double): Double {
    val ratio = if (rest == null) 1.0 else (length / rest).coerceIn(.55, 1.6)
    return min(length * .15, height * ratio.pow(-1.1).coerceIn(.72, 1.55) * (1 + .1 * work))
}

/** Keeps a point on its own side of the plane through [Fold.at], with [room] left for what lies on top. */
internal fun Fold.press(p: Vec, room: Double): Vec {
    val x = ((p - at) dot away) - room
    val soft = .005
    return when {
        x > soft -> p
        x < -soft -> p.plus(away, -x)
        else -> p.plus(away, (x + soft) * (x + soft) / (4 * soft) - x)
    }
}

/**
 * Where one muscle is: [Lifter.POINTS] rows of as many points. [rest] is its length with the arms hanging, and
 * [facing] which way its outside faced then. Without them they are worked out from this pose.
 */
internal class Net(private val strip: Strip, private val side: LifterSide, private val rest: Double? = null, facing: Int? = null) {
    val points: Array<Vec>
    val length: Double

    /** 1 when the net's own outward direction points away from the bone, or -1. A strip never turns over. */
    val outside: Int

    private val arm = side.arm
    private val chest = side.chest

    init {
        val rows = strip.rows.mapTo(ArrayList(N), ::spread)
        strip.round?.let { rows.add(rows.size - 1, roundJoint(it, rows[rows.size - 2], rows.last())) }
        points = strip.string?.let { strings(it, rows.first(), rows.last()) } ?: smooth(rows)
        if (strip.slide > 0) {
            // The end of the thigh muscles goes down over the bent knee instead of cutting through the bone.
            val down = strip.slide * side.kneeBend
            if (down > 0) change(N - 2) { it.plus(side.thigh.axis, down) }
        }
        for (ball in strip.balls) {
            val c = side.joint(ball.joint)
            for (i in 0 until N) {
                val r = ball.size - when (i) { 0 -> strip.tuck; N - 1 -> strip.dive; else -> 0.0 }
                change(i) { p ->
                    val far = (p - c).length()
                    if (far < r) c.plus(p - c, r / far) else p
                }
            }
        }
        val middle = strip.rows[rows.size / 2].first
        val bone = side.section(middle.part, middle.along).center
        if (strip.taut) repeat(2) { pullStraight(bone) }
        strip.round?.let { round -> side.armWay(round.degrees).let { way -> change(2) { clear(it, way, round.ball) } } }
        if (strip.above > 0) for (i in 2 until N) change(i) { clear(it, chest.up, strip.above) }
        if (strip.ribs > 0) for (i in 1 until N) change(i) { overRibs(it, strip.ribs) }
        if (strip.fan > 0) fan()
        strip.over?.let(::overArm)
        for (limb in strip.yields) giveWay(limb)
        foldKnee()
        foldElbow()
        if (strip.pressed) underForearm()
        strip.fold?.let(::foldHip)
        length = measure()
        outside = if (facing != null) facing * side.joints.side else {
            val away = if (strip.up) chest.up.plus(chest.forward, -.5) else at(2, 2) - bone
            if ((((at(3, 2) - at(1, 2)) cross (at(2, 3) - at(2, 1))) dot away) < 0) -1 else 1
        }
    }

    fun at(i: Int, j: Int) = points[i * N + j]

    private inline fun change(i: Int, to: (Vec) -> Vec) {
        for (n in i * N until i * N + N) points[n] = to(points[n])
    }

    private fun measure(): Double {
        var sum = 0.0
        for (i in 1 until N) sum += (at(i, 2) - at(i - 1, 2)).length()
        return sum
    }

    /** The points of one row, from edge to edge. */
    private fun spread(row: Pair<SkinPoint, SkinPoint>): Array<Vec> {
        val (a, b) = row
        if (a.part != b.part) {
            val from = side.skin(a)
            val to = side.skin(b)
            return Array(N) { from.mix(to, it / (N - 1.0)) }
        }
        return Array(N) {
            val x = it / (N - 1.0)
            side.skin(a.part, a.along + (b.along - a.along) * x, a.angle + (b.angle - a.angle) * x, a.lift + (b.lift - a.lift) * x)
        }
    }

    private fun smooth(rows: List<Array<Vec>>): Array<Vec> {
        val last = rows.size - 1
        return Array(N * N) { n ->
            val j = n % N
            if (last == N - 1) return@Array rows[n / N][j]
            val x = n / N / (N - 1.0) * last
            val k = min(last - 1, x.toInt())
            curve(rows[max(0, k - 1)][j], rows[k][j], rows[k + 1][j], rows[min(last, k + 2)][j], x - k)
        }
    }

    /**
     * Keeps a point [r] metres away from the middle of the shoulder joint and from the bone below it, and [more] than
     * that further down. The deeper it lies, the more it goes out on the side of [way], so that it cannot swing round.
     */
    private fun clear(p: Vec, way: Vec, r: Double, more: Double = 0.0): Vec {
        val t = ((p - arm.start) dot arm.axis).coerceIn(0.0, arm.length * .6)
        val b = arm.start.plus(arm.axis, t)
        val far = r + more * step(t / .05)
        val z = (p - b).length()
        return if (z < far) b.plus((p - b).plus(way, .04 * (1 - z / far)).unit(), far) else p
    }

    /** Keeps a point [high] metres above the plain trunk, between the belly and the collarbones. */
    private fun overRibs(p: Vec, high: Double): Vec {
        val y = .4 + ((p - side.breast.center) dot chest.up)
        val w = step((.535 - y) / .03)
        if (y < .15 || w == 0.0) return p
        val t = near(y, 200)
        val section = side.section(BodyPart.Trunk, t)
        val girth = BodyPart.Trunk.shape.at(t)
        val d = p - section.center
        val x = d dot section.out
        val z = (d dot section.front) - girth.forward
        val k = hypot(x / (girth.wide + high), z / (girth.deep * section.depth + high))
        return if (k < 1 && k > .1) p.plus(section.out, x * (1 / k - 1) * w).plus(section.front, z * (1 / k - 1) * w) else p
    }

    /** One more row where the way comes nearest to the shoulder joint, so the strip goes round the arm to its hold. */
    private fun roundJoint(round: RoundJoint, from: Array<Vec>, to: Array<Vec>): Array<Vec> {
        val way = side.armWay(round.degrees)
        return Array(N) { j ->
            val d = to[j] - from[j]
            clear(from[j].plus(d, (((arm.start - from[j]) dot d) / (d dot d)).coerceIn(.3, .7)), way, round.ball)
        }
    }

    /** Fibres pulled tight from their hold on the trunk to their hold on the arm, round the joint and the bone. */
    private fun strings(s: Strings, from: Array<Vec>, to: Array<Vec>): Array<Vec> {
        val c = arm.start
        val r = s.ball
        fun more(j: Int) = s.liftFirst + (s.liftLast - s.liftFirst) * j / 4
        val columns = Array(N) { j ->
            val a = from[j]
            val b = to[j]
            val p = (a - c).unit()
            val q = (b - c).unit()
            val way = side.armWay(s.first + (s.last - s.first) * j / 4)
            val n = way.plus(p + q, s.short).unit()
            val middle = clear(c.plus(n, r), way, r, more(j))
            arrayOf(
                clear(a, p, .054), clear(a.mix(middle, .5), (p + n).unit(), r + .004, more(j)), middle,
                clear(middle.mix(b, .5), (q + n).unit(), r, more(j)), b,
            )
        }
        return Array(N * N) { n ->
            val i = n / N
            val j = n % N
            val wider = s.wider[i]
            if (wider == 0.0) return@Array columns[j][i]
            val across = (columns[N - 1][i] - columns[0][i]).unit()
            val p = overRibs(columns[j][i].plus(across, (j / 2.0 - 1) * wider), .004)
            clear(p, (p - c).unit(), if (i == 1) r + .004 else r, more(j))
        }
    }

    /** Lifts a broad muscle out of the hollow between two parts, towards the line between its neighbours. */
    private fun pullStraight(bone: Vec) {
        val old = points.copyOf()
        for (n in N until N * (N - 1)) {
            val p = old[n]
            val out = (p - bone).unit()
            val up = max(0.0, (old[n - N].mix(old[n + N], .5) - p) dot out)
            points[n] = p.plus(out, up * up / (up + .004))
        }
    }

    /** As the arm goes up, the chest fans out towards it, but never into the ribs. */
    private fun fan() {
        val w = strip.fan * step(1 + (arm.axis dot chest.up))
        if (w < .01) return
        repeat(2) {
            val old = points.copyOf()
            for (n in N until N * (N - 1)) {
                points[n] = overRibs(old[n].mix(old[n - N].mix(old[n + N], .5), w), if (n / N < 3) .002 else 0.0)
            }
        }
    }

    /**
     * The chest runs over the top of the upper arm, outside the biceps. Its rows are spread evenly along the way, so
     * that none of it cuts the corner through the arm. This comes in as the arm points forwards.
     */
    private fun overArm(over: OverArm) {
        val breast = side.breast
        val w = step(((arm.axis dot breast.front) - .05) / .75)
        val up = (side.section(BodyPart.Trunk, .45).center - side.section(BodyPart.Trunk, .35).center).unit()
        val way = up.plus(breast.out, -.7).plus(breast.front, .4).square(arm.axis)
        val sum = DoubleArray(N)
        repeat(2) {
            for (j in 0 until N) {
                val p = Array(N) { at(it, j) }
                for (i in 1 until N) sum[i] = sum[i - 1] + (p[i] - p[i - 1]).length()
                for (i in 1 until N) {
                    var q = p[i]
                    if (i > 1 && i < N - 1) {
                        val s = sum[i] + (sum[1] + (sum[4] - sum[1]) * (i - 1) / 3 - sum[i]) * w
                        var e = 0
                        while (e < 3 && sum[e + 1] < s) e++
                        q = curve(p[max(0, e - 1)], p[e], p[e + 1], p[min(N - 1, e + 2)], (s - sum[e]) / (sum[e + 1] - sum[e]))
                    }
                    val c = arm.start.plus(arm.axis, ((q - arm.start) dot arm.axis).coerceIn(0.0, over.down * arm.length * w))
                    val d = q - c
                    val z = d.length()
                    val r = .054 + (over.ball - .054) * w - if (i < N - 1) 0.0 else .006
                    points[i * N + j] = if (z < r) c.plus(d.plus(way, (r - z) * .65).unit(), r) else q
                }
            }
        }
    }

    /** What would sink into a limb is pushed out to its surface. This fades out near the joints, so nothing kinks. */
    private fun giveWay(limb: BodyPart) {
        val bone = side.limb(limb)
        for (n in points.indices) {
            val d = points[n] - bone.start
            val t = (d dot bone.axis) / bone.length
            if (t <= .02 || t >= 1) continue
            val section = bone.turnedAt(t)
            val girth = limb.shape.at(near(t, 50))
            val x = (d dot section.out) - girth.outward
            val y = (d dot section.front) - girth.forward
            val k = hypot(x / girth.wide, y / girth.deep)
            if (k >= 1 || k < 1e-3) continue
            val g = (1 / k - 1) * step((t - .02) / .16) * step((1 - t) / .1)
            points[n] = points[n].plus(section.out, x * g).plus(section.front, y * g)
        }
    }

    /** Behind a bent knee thigh and calf press flat: neither goes past the plane half way between them. */
    private fun foldKnee() {
        val sign = when (strip.own) { BodyPart.Thigh -> 1.0; BodyPart.Shin -> -1.0; else -> return }
        val w = side.kneeBend
        if (w == 0.0) return
        val to = (side.thigh.axis + side.shin.axis).unit() * sign
        val back = (side.shin.axis - side.thigh.axis).unit()
        for (i in 0 until N) {
            if (strip.rowAt(i).first.part != strip.own) continue
            for (j in 0 until N) {
                val p = at(i, j)
                val d = p - side.joints.knee
                val deep = (d dot to) + strip.height * sin(PI * i / (N - 1)) * sin(PI * j / (N - 1))
                if (deep > 0) points[i * N + j] = p.plus(to, -deep * w * step((d dot back) / .03))
            }
        }
    }

    /** The same on the inside of a bent elbow. */
    private fun foldElbow() {
        var high = 0.0
        for (i in 0 until N) {
            val start = strip.rowAt(i).first
            val fold = side.fold(start.part) ?: continue
            if (high == 0.0) high = strip.thickness(measure(), rest, .75)
            val c = side.section(start.part, start.along).center
            for (j in 0 until N) {
                val p = at(i, j)
                points[i * N + j] = fold.press(p, .0005 + high * BELLY[i][j] * part(-((p - c).unit() dot fold.away)))
            }
        }
    }

    /** A forearm that rests on the shoulder, as with a bar held in front, presses the muscle flat against the bone. */
    private fun underForearm() {
        val fore = side.forearm
        for (n in N until N * (N - 1)) {
            val p = points[n]
            val b = arm.start.plus(arm.axis, ((p - arm.start) dot arm.axis).coerceIn(0.0, arm.length))
            val out = (p - b).unit()
            val d = p.plus(out, strip.height * BELLY[n / N][n % N]) - fore.start
            val t = (d dot fore.axis) / fore.length
            if (t <= .02 || t >= 1.1) continue
            val section = fore.turnedAt(min(t, 1.0))
            val girth = BodyPart.Forearm.shape.at(near(part(t), 50))
            val k = hypot(
                ((d dot section.out) - girth.outward) / (girth.wide + .01), ((d dot section.front) - girth.forward) / (girth.deep + .01),
            )
            if (k >= 1) continue
            val deep = (1 - k) * (girth.deep + .01) * 2 * step((1.1 - t) / .1)
            points[n] = p.plus(out, -min(deep, max(0.0, (p - b).length() - .032)))
        }
    }

    /**
     * A muscle that crosses the front of the hip lies in the fold between belly and thigh: whatever sinks into either is
     * pushed out until it rests on both. In a deep squat there is no room left, and it goes under instead of crumpling.
     */
    private fun foldHip(fold: HipFold) {
        val thigh = side.thigh
        val pelvis = side.pelvis
        val bend = atan2(thigh.axis dot pelvis.forward, -(thigh.axis dot pelvis.up)) / DEGREES
        val sink = step((bend - fold.from) / 25)
        fun under(p: Vec) = sink * step((fold.down - part(((p - thigh.start) dot thigh.axis) / thigh.length)) / .25)
        val leg = thigh.at(0.0)
        val belly = side.section(BodyPart.Trunk, 0.0)
        for (turn in 0 until 5) {
            val onLeg = turn % 2 == 0
            val from = if (onLeg) thigh.start else side.hips
            val axis = if (onLeg) thigh.axis else pelvis.up
            val section = if (onLeg) leg else belly
            val shape = (if (onLeg) BodyPart.Thigh else BodyPart.Trunk).shape
            val first = if (onLeg) -.07 else -.1
            val soft = if (onLeg) .04 else .05
            for (n in points.indices) {
                val i = n / N / 4.0
                val high = .001 + fold.above * sin(i * PI) - .013 * i.pow(4)
                val p = points[n]
                val d = p - from
                val t = (d dot axis) / if (onLeg) thigh.length else 1.0
                if (t <= first) continue
                val girth = shape.at(near(t.coerceIn(first, 1.0), 50))
                val x = (d dot section.out) - girth.outward
                val y = (d dot section.front) - girth.forward
                val k = hypot(x / (girth.wide + high), y / (girth.deep + high))
                if (k >= 1 || k < 1e-3) continue
                val g = (1 / k - 1) * step(k / .5) * (1 - under(p)) * step((t - first) / soft) *
                    if (onLeg) 1.0 else step((.25 - t) / .05)
                points[n] = p.plus(section.out, x * g).plus(section.front, y * g)
            }
        }
        if (sink > 0) for (n in points.indices) {
            val p = points[n]
            val t = ((p - thigh.start) dot thigh.axis).coerceIn(0.0, thigh.length)
            points[n] = p.mix(thigh.start.plus(thigh.axis, t), .6 * under(p))
        }
    }
}
