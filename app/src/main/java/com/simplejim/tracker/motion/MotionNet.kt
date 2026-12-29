package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

// Where one muscle is, and how it slides over the joints and gives way to the rest of the body. Nothing may sink into a
// limb, so points that would are pushed out again.

private const val N = Lifter.POINTS
private operator fun Vec.unaryMinus() = this * -1.0

/** How far the belly of a muscle stands out at each point of its net. */
private val BELLY = Array(N) { i ->
    DoubleArray(N) { j -> (sin(PI * i / 4) + 1e-9).pow(.72) * sqrt(1 - (j / 2.0 - 1).pow(2)) }
}

/** The most a muscle stands out, in metres. It keeps its volume: shorter than its [rest] length means thicker. */
internal fun Strip.thickness(length: Double, rest: Double?, work: Double): Double {
    val ratio = if (rest == null) 1.0 else (length / rest).coerceIn(.55, 1.6)
    val swollen = if (swell == 0.0) ratio.pow(-1.1).coerceIn(.72, 1.55) else ratio.pow(-swell).coerceIn(.72, swell)
    return min(length * .15, height * swollen * (1 + .2 * work - .075 * sign(work)))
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

    /** How far up and how far forward the arm points, from -1 to 1. */
    private val raised = arm.axis dot chest.up
    private val forward = arm.axis dot chest.forward

    init {
        val rows = strip.rows.mapTo(ArrayList(N), ::spread)
        val round = strip.round
        val ways = if (round == null) emptyList() else List(N) { side.armWay(round.first + (round.last - round.first) * it / 4) }
        if (round != null) rows.add(rows.size - 1, roundJoint(round.ball, ways, rows[rows.size - 2], rows.last()))
        if (strip.bent.isNotEmpty()) bend(rows)
        points = strip.string?.let { strings(it, rows.first(), rows.last()) } ?: smooth(rows)
        if (strip.high.isNotEmpty()) raise()
        if (strip.even > 0) for (j in 0 until N) setColumn(j, even(column(j), 0, strip.even))
        if (strip.slide > 0) {
            // The end of the thigh muscles goes down over the bent knee instead of cutting through the bone.
            val down = strip.slide * side.kneeBend
            if (down > 0) change(N - 2) { it.plus(side.thigh.axis, down) }
        }
        for (ball in strip.balls) overJoint(ball)
        val middle = strip.rows[rows.size / 2].first
        val bone = side.section(middle.part, middle.along).center
        if (strip.taut) repeat(2) { pullStraight(bone) }
        if (round != null) for (i in 2..3) for (j in 0 until N) points[i * N + j] = clear(at(i, j), ways[j], round.ball)
        if (strip.above > 0) stayAbove()
        if (strip.ribs > 0) for (i in 1 until N) change(i) { overRibs(it, strip.ribs) }
        strip.fan?.let(::fan)
        strip.over?.let(::overArm)
        for (limb in strip.yields) giveWay(limb)
        foldKnee()
        if (!strip.crook) foldElbow()
        if (strip.pressed) {
            if (side.body.motion.barbell) underBar()
            underForearm()
        }
        strip.fold?.let(::foldHip)
        length = pullFoot()
        outside = if (facing != null) facing * side.joints.side else {
            val away = if (strip.up) chest.up.plus(chest.forward, -.5) else at(2, 2) - bone
            if ((((at(3, 2) - at(1, 2)) cross (at(2, 3) - at(2, 1))) dot away) < 0) -1 else 1
        }
    }

    fun at(i: Int, j: Int) = points[i * N + j]

    private inline fun change(i: Int, to: (Vec) -> Vec) {
        for (n in i * N until i * N + N) points[n] = to(points[n])
    }

    private fun column(j: Int) = Array(N) { at(it, j) }

    private fun setColumn(j: Int, column: Array<Vec>) {
        for (i in 0 until N) points[i * N + j] = column[i]
    }

    private fun measure(): Double {
        var sum = 0.0
        for (i in 1 until N) sum += (at(i, 2) - at(i - 1, 2)).length()
        return sum
    }

    /** The points of one row, from edge to edge. */
    private fun spread(row: SkinRow): Array<Vec> {
        val spots = row.spots ?: return straight(row)
        return Array(N) { side.place(spots[it]) }
    }

    private fun straight(row: SkinRow): Array<Vec> {
        val from = side.skin(row.first)
        val to = side.skin(row.last)
        return Array(N) { from.mix(to, it / (N - 1.0)) }
    }

    /** Moves some of the rows to their other places as the ankle, the hip or the elbow bends. */
    private fun bend(rows: ArrayList<Array<Vec>>) {
        val part = strip.bent[0].to.first.part
        val w = when (part) { BodyPart.Shin -> side.tiptoe; BodyPart.Trunk -> side.hipBend; else -> side.elbowFold }
        if (w == 0.0) return
        for (bent in strip.bent) {
            val to = if (part == BodyPart.Shin || part == BodyPart.Trunk) spread(bent.to) else straight(bent.to)
            val from = rows[bent.row]
            rows[bent.row] = Array(N) { from[it].mix(to[it], w) }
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

    /** Spreads the points of one fibre evenly along its way, from point [from] on. [part] is how much of that is done. */
    private fun even(p: Array<Vec>, from: Int, part: Double): Array<Vec> {
        if (part == 0.0) return p
        val sum = DoubleArray(N)
        for (i in 1 until N) sum[i] = sum[i - 1] + (p[i] - p[i - 1]).length()
        val out = p.copyOf()
        val step = (sum[N - 1] - sum[from]) / (N - 1 - from)
        var e = 0
        for (i in from + 1 until N - 1) {
            val s = sum[i] + (sum[from] + step * (i - from) - sum[i]) * part
            while (e < 3 && sum[e + 1] < s) e++
            out[i] = curve(p[max(0, e - 1)], p[e], p[e + 1], p[min(N - 1, e + 2)], (s - sum[e]) / (sum[e + 1] - sum[e]))
        }
        return out
    }

    /** Slides over the joint instead of cutting through it. */
    private fun overJoint(ball: Ball) {
        var center = side.joint(ball.joint)
        var size = ball.size
        val seat = strip.seat
        if (seat != null && side.hipBend > 0) {
            val w = side.hipBend
            center = center.plus(side.pelvis.forward, -seat.back * w * w).plus(side.pelvis.up, -seat.down * w * w)
            size -= w * seat.smaller
        }
        for (i in 0 until N) {
            val r = size - when (i) { 0 -> strip.tuck; N - 1 -> strip.dive; else -> 0.0 }
            change(i) { p ->
                val far = (p - center).length()
                if (far < r) center.plus(p - center, r / far) else p
            }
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
        val w = step((.535 - y) / .03) * step((y - .12) / .06)
        if (w == 0.0) return p
        val section = side.section(BodyPart.Trunk, y)
        val girth = BodyPart.Trunk.shape.near(y, fine = true)
        val d = p - section.center
        val x = d dot section.out
        val z = (d dot section.front) - girth.forward
        val k = hypot(x / (girth.wide + high), z / (girth.deep * section.depth + high))
        return if (k < 1 && k > .1) p.plus(section.out, x * (1 / k - 1) * w).plus(section.front, z * (1 / k - 1) * w) else p
    }

    /** One more row where the way comes nearest to the shoulder joint, so the strip goes round the arm to its hold. */
    private fun roundJoint(ball: Double, ways: List<Vec>, from: Array<Vec>, to: Array<Vec>) = Array(N) { j ->
        val d = to[j] - from[j]
        clear(from[j].plus(d, (((arm.start - from[j]) dot d) / (d dot d)).coerceIn(.3, .7)), ways[j], ball)
    }

    /** Fibres pulled tight from their hold on the trunk to their hold on the arm, round the joint and the bone. */
    private fun strings(hanging: Strings, from: Array<Vec>, to: Array<Vec>): Array<Vec> {
        val lift = if (strip.raise == null) 0.0 else step(raised)
        val s = if (lift > 0) hanging.plus(strip.raise!!, lift) else hanging
        val outward = if (strip.raise == null) 1.8 else 1.2 * (1 - lift)
        val fore = strip.fore * step(forward)
        val c = arm.start
        val r = s.ball
        fun more(j: Int) = s.liftFirst + (s.liftLast - s.liftFirst) * j / 4
        val columns = Array(N) { j ->
            val a = from[j]
            val b = to[j]
            val p = (a - c).unit()
            val q = (b - c).unit()
            val way = side.armWay(s.first + (s.last - s.first) * j / 4, strip.follow)
            val n = way.plus(p + q, s.short).unit()
            val middle = clear(c.plus(n, r).mix(a.mix(b, .5), max(s.cut, fore * (1 - j / 4.0))), way, r, more(j))
            even(
                arrayOf(
                    clear(a, p, .054 * BALL), clear(a.mix(middle, .5), (p + n).unit(), r + .004 * BALL, more(j)), middle,
                    clear(middle.mix(b, .5), (q + n).plus((b - c).square(arm.axis), outward).unit(), r, more(j)), b,
                ),
                0, .6 + .4 * lift,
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

    /**
     * Takes the three rows between the two ends to their places for an arm straight up as the arm goes there from level.
     * That comes later the more the arm points forward, so that they stay flat under a bar that rests on the shoulder.
     */
    private fun raise() {
        val w = step(raised - .3 * max(0.0, forward).pow(2))
        if (w == 0.0) return
        for ((i, row) in strip.high.withIndex()) {
            val to = spread(row)
            for (j in 0 until N) points[(i + 1) * N + j] = at(i + 1, j).mix(to[j], w)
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

    /** The end of the traps stays on top of the joint and the arm, and the row before it follows it half of the way. */
    private fun stayAbove() {
        val r = strip.above - .02 * step(raised + .2)
        for (j in 0 until N) {
            val end = at(N - 1, j)
            val to = clear(end, chest.up, r)
            points[2 * N + j] = clear(at(2, j), chest.up, strip.above)
            points[3 * N + j] = clear(at(3, j).plus(to - end, .5), chest.up, strip.above)
            points[4 * N + j] = to
        }
    }

    /** As the arm goes up or back, the muscle fans out towards it, but never into the ribs. */
    private fun fan(fan: Fan) {
        val w = fan.high * step(1 + raised) + fan.back * step(-1.2 * forward)
        val on = step(w / .3)
        if (on == 0.0) return
        repeat(2) {
            val old = points.copyOf()
            for (n in N until N * (N - 1)) {
                val to = overRibs(old[n].mix(old[n - N].mix(old[n + N], .5), w), if (n / N < 3) .004 else 0.0)
                points[n] = old[n].mix(to, on)
            }
        }
    }

    /**
     * The chest runs over the top of the upper arm, outside the biceps. Its rows are spread evenly along the way, so
     * that none of it cuts the corner through the arm. This comes in as the arm points forwards. The push leans up and
     * inwards, more the deeper a point lies, so that no point can swing round the bone.
     */
    private fun overArm(over: OverArm) {
        val breast = side.breast
        val w = step((arm.axis dot breast.front) + .1)
        val nearer = DoubleArray(N) { over.first * (1 - it / 4.0).pow(3) + over.last * (it / 4.0).pow(3) }
        val up = (side.section(BodyPart.Trunk, .45).center - side.section(BodyPart.Trunk, .35).center).unit()
        val way = up.plus(breast.out, -.7).plus(breast.front, .4)
        val to = way.plus(arm.axis, -(way dot arm.axis)).let { it * (1 / max(it.length(), .5)) }
        repeat(2) {
            for (j in 0 until N) {
                val p = even(column(j), 1, w)
                for (i in 1 until N) {
                    val q = p[i]
                    val c = arm.start.plus(arm.axis, ((q - arm.start) dot arm.axis).coerceIn(0.0, over.down * arm.length * w))
                    val d = q - c
                    val z = d.length()
                    val r = .054 * BALL + (over.ball - .054 * BALL) * w - (if (i < N - 1) 0.0 else .006) -
                        nearer[j] * w * if (i < N - 1) 1.0 else .3
                    points[i * N + j] = if (z < r) c.plus(d.plus(to, (r - z) * .65).unit(), r) else q
                }
            }
        }
        // On its way to the arm it stays out of the hollow beside the ribs, so that its lower edge runs in one sweep.
        if (w > 0) for (j in 0 until N) {
            val p = at(2, j)
            val d = at(1, j).mix(at(3, j), .5) - p
            val out = max(0.0, d dot breast.front)
            points[2 * N + j] = p.plus(d, w * out / (out + .02))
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
            val girth = limb.shape.near(t)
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

    /** The middle of the upper arm bone next to [p]. */
    private fun besideArm(p: Vec) = arm.start.plus(arm.axis, ((p - arm.start) dot arm.axis).coerceIn(0.0, arm.length))

    /** A barbell that lies on the shoulder, as in the rack of a clean, presses the muscle flat against the bone. */
    private fun underBar() {
        val bar = side.body.bar
        val high = strip.thickness(measure(), rest, .75)
        for (n in N until N * (N - 1)) {
            val p = points[n]
            val b = besideArm(p)
            val out = (p - b).unit()
            val q = p.plus(out, high * BELLY[n / N][n % N])
            val x = q.x - bar.x
            val y = q.y - bar.y
            val k = out.x * out.x + out.y * out.y
            val c = .0145 * .0145 - x * x - y * y
            if (c <= 0 || k < .1) continue
            val e = min(0.0, x * out.x + y * out.y)
            val deep = min((e + sqrt(e * e + k * c)) / k, max(0.0, (p - b).length() - .032))
            points[n] = p.plus(out, -deep * step((k - .1) / .4))
        }
    }

    /** A forearm that rests on the shoulder, as with a bar held in front, does the same. */
    private fun underForearm() {
        val fore = side.forearm
        for (n in N until N * (N - 1)) {
            val p = points[n]
            val b = besideArm(p)
            val out = (p - b).unit()
            val d = p.plus(out, strip.height * BELLY[n / N][n % N]) - fore.start
            val t = (d dot fore.axis) / fore.length
            if (t <= .02 || t >= 1.1) continue
            val section = fore.turnedAt(min(t, 1.0))
            val girth = BodyPart.Forearm.shape.near(part(t))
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
        val hips = side.body.hip
        val sink = step((side.hipAngle() - fold.from) / 25)
        fun under(p: Vec) = sink * step((fold.down - part(((p - thigh.start) dot thigh.axis) / thigh.length)) / .25)
        val leg = thigh.at(0.0)
        val belly = side.section(BodyPart.Trunk, 0.0)
        for (turn in 0 until 5) {
            val onLeg = turn % 2 == 0
            val from = if (onLeg) thigh.start else hips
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
                val girth = shape.near(t.coerceIn(first, 1.0))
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

    /**
     * The length of the muscle. Those of the lower leg pull on the foot, beyond their strips: as the toes point down, the
     * belly of the calf gets shorter and moves up towards the knee, and the muscles of the shin get longer.
     */
    private fun pullFoot(): Double {
        val calf = strip.muscle == Muscle.Calves
        if (!calf && strip.muscle != Muscle.Shins) return measure()
        // 0 with the sole at a right angle to the shin.
        val down = side.shin.axis dot side.joints.toeDirection
        if (calf && down > 0) for (i in 2..3) change(i) { it.plus(side.shin.axis, -.008 * i * down * down / (down + .1)) }
        return measure() + (if (calf) -.045 else .035) * down
    }
}
