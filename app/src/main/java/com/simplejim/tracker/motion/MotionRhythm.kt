package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// How fast the body travels, how it breathes and how a heavy bar bends.

/**
 * The rhythm of one exercise. The path of a lift never changes, only how fast the body travels along it. A trip runs from
 * one rest to the next, and its way is that of all joints together, the head and the bend of elbows and knees included,
 * so nothing whips round where the hand or the hips hardly move any more.
 *
 * A push takes up the load, slows through the hardest part a little before half way, then speeds up again. A pull is
 * quicker at first and squeezes at the end. Lowering is held back evenly and braked before the turn. A trip runs on into
 * the rest after it, so nothing stops dead. A trip in stages, such as a dip before the drive, keeps the timing of its
 * poses and only starts more softly. Lifts with more than two trips are left as they are.
 */
internal class MotionRhythm(private val motion: Motion) {
    private class Trip(val from: Double, val to: Double, val rest: Double) { val length get() = to - from }

    /** From when to when the load is lifted, and how long that and the rest before the next lift take. */
    private class Lift(val from: Double, val length: Double, val full: Double)

    private val length = motion.duration
    private val moments = Math.round(length * RATE).toInt()

    /** How far the body is ahead of the poses as they are written down, in seconds. */
    private val ahead = DoubleArray(moments)
    private val lift: Lift?

    /** How far the ends of a heavy bar hang down. */
    private val sag: DoubleArray?

    init {
        val rests = ArrayList<Pair<Double, Double>>()
        var t = 0.0
        for (step in motion.steps) {
            t += step.move
            if (step.hold != 0.0) rests += t to step.hold
            t += step.hold
        }
        lift = if (rests.size == 2) plan(rests) else null
        val load = motion.load
        sag = if (!motion.barbell || load.bend != 0.0 || load.plate < .15 || load.end < .8) null else spring()
    }

    private fun plan(rests: List<Pair<Double, Double>>): Lift {
        val trips = List(2) { i ->
            val (start, hold) = rests[i]
            val (end, rest) = rests[1 - i]
            Trip(start + hold, end + if (i == 1) length else 0.0, rest)
        }
        // The load is lifted on the trip that shortens the main muscles. Where they hardly change, on the quicker one.
        val (first, second) = trips.map { trip ->
            val side = Lifter(body(trip.from)).sides[0]
            STRIPS.indices.filter { STRIPS[it].muscle in motion.main && !STRIPS[it].deep }.sumOf { side.net(it).length }
        }
        val up = when {
            abs(first / second - 1) > .01 -> if (first > second) 0 else 1
            else -> if (trips[0].length < trips[1].length + 1e-6) 0 else 1
        }
        for ((i, trip) in trips.withIndex()) travel(trip, lifting = i == up)
        return Lift(trips[up].from, trips[up].length, length - rests[up].second)
    }

    private fun travel(trip: Trip, lifting: Boolean) {
        val pull = motion.main[0] in PULLS
        // How far all joints have gone together at each moment of the trip as it is written down, and how fast they go.
        val long = trip.length
        val n = ceil(long * 45).toInt()
        val h = long / n
        val bodies = List(n + 1) { body(trip.from + min(it * h, long - 1e-6)) }
        val places = bodies.map(::joints)
        val step = DoubleArray(n) { apart(places[it + 1], places[it]) / h }
        val speed = DoubleArray(n + 1) {
            when (it) {
                0 -> max(0.0, (3 * step[0] - step[1]) / 2)
                n -> max(0.0, (3 * step[n - 1] - step[n - 2]) / 2)
                else -> (step[it - 1] + step[it]) / 2
            }
        }
        val gone = DoubleArray(n + 1)
        fun add(i: Int) { gone[i] = gone[i - 1] + (speed[i - 1] + speed[i]) * h / 2 }
        for (i in 1..n) add(i)
        val dips = gone[n] > 1.5 * apart(places[0], places[n])
        val feet = motion.feet
        val staged = dips || !feet.hang && feet.on == null &&
            (0..1).any { abs(bodies[0].sides[it].ankle.x - bodies[n].sides[it].ankle.x) > .3 }
        // What it takes to go one second further on the written clock: longer in the first moments, so that straight knees
        // break softly.
        if (staged) for (i in 0..n) {
            speed[i] = 1 + 1.6 * exp(-(i * h / .08).pow(2))
            if (i > 0) add(i)
        }
        // The speeds it gets instead, over the trip and the first part of the rest after it.
        val tail = min(min(.5 * trip.rest, .2), if (dips) gone[n] - long else 1.0)
        val whole = long + tail
        val parts = ceil(whole * RATE).toInt() * 2
        val way = DoubleArray(parts + 1)
        for (j in 0 until parts) {
            val u = (j + .5) / parts
            way[j + 1] = way[j] + when { staged -> 1.0; !lifting -> lower(u); pull -> pull(u); else -> push(u) }
        }
        // Where the load hangs from or stands on long arms and legs, they give a little after the stop and come back.
        val give = if (!staged && pull != lifting) min(.04 * (trip.rest - tail).pow(2), .01) else 0.0
        var f = ceil(trip.from * moments / length).toInt()
        while (f * length / moments < trip.to + trip.rest) {
            val t = f * length / moments
            val x = (t - trip.from) / whole * parts
            if (x < parts || give > 0) {
                val j = x.toInt()
                val y = (t - trip.from - whole) / (trip.rest - tail)
                val s = if (x < parts) (way[j] + (way[j + 1] - way[j]) * (x - j)) / way[parts] * gone[n]
                    else gone[n] - give * y * y * (1 - y).pow(3) / .03456
                var a = 0
                var b = n
                while (b - a > 1) {
                    val m = (a + b) / 2
                    if (gone[m] > s) b = m else a = m
                }
                val r = s - gone[a]
                val v = speed[a]
                val q = (speed[a + 1] - v) / h
                val to = trip.from + a * h + if (r > 0) 2 * r / (v + sqrt(max(0.0, v * v + 2 * r * q))) else 0.0
                ahead[f % moments] = to - t
            } else ahead[f % moments] = 0.0
            f++
        }
    }

    /** Where every joint is, with the bend of elbows and knees, in metres. */
    private fun joints(body: Body): DoubleArray {
        val out = ArrayList<Double>(45)
        fun add(p: Vec) { out += p.x; out += p.y; out += p.z }
        val head = (body.pose[Joint.Chest] + body.pose[Joint.Head]) * DEGREES
        val neck = body.at(.49)
        out += neck.x + .22 * sin(head)
        out += neck.y + .22 * cos(head)
        add(body.hip)
        for (o in body.sides) {
            for (p in arrayOf(o.shoulder, o.elbow, o.hand, o.knee, o.ankle)) add(p)
            out += .15 * angle(o.shoulder, o.elbow, o.straightHand)
            out += .15 * angle(o.hip, o.knee, o.ankle)
        }
        return out.toDoubleArray()
    }

    private fun angle(a: Vec, b: Vec, c: Vec): Double {
        val x = b - a
        val y = c - b
        return acos(((x dot y) / (x.length() * y.length())).coerceIn(-1.0, 1.0))
    }

    private fun apart(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += (a[i] - b[i]).pow(2)
        return sqrt(sum)
    }

    private fun body(seconds: Double) = Body(motion, motion.sample(seconds).first)

    /** The moment of the poses that belongs to [seconds]. */
    fun at(seconds: Double): Double {
        val t = seconds + look(ahead, seconds / length * moments)
        return ((t % length) + length) % length
    }

    /**
     * How deep the chest is because of the breath: out as the hard part of the lift is over, in again until the load is
     * down, and held, braced, through the turn.
     */
    fun breath(seconds: Double): Double {
        if (lift == null) return .03 * (.5 + .5 * sin(seconds / length * 2 * PI))
        val x = (((seconds - lift.from) % length) + length) % length
        val out = 1.2 * lift.length
        return .03 * if (x < out) 1 - step((x - .5 * lift.length) / (.7 * lift.length)) else step((x - out) / (lift.full - out))
    }

    /**
     * How much the bar bends. The ends of a heavy one sag under the plates, lag behind when the hands speed up, and nod
     * after a stop.
     */
    fun whip(seconds: Double, body: Body): Double {
        val sag = sag ?: return 0.0
        val w = look(sag, seconds / length * sag.size)
        if (w <= 0) return w
        // Plates on the ground carry themselves. The bar bends up out of them first, and they follow when it is bent.
        val load = motion.load
        val hold = min(if (motion.grip == 0.0) .3 else motion.grip, .5)
        val z = load.at - hold
        val room = max(0.0, body.bar.y - load.plate) / (3 * (z * z + load.thick * (load.end + load.at - 2 * hold)))
        return if (room == 0.0) 0.0 else w * room / cbrt(w.pow(3) + room.pow(3))
    }

    /** Follows the spring that a bar is round the loop twice. */
    private fun spring(): DoubleArray {
        val n = Math.round(moments / 3.0).toInt()
        val h = length / n
        val high = DoubleArray(n) { body(at(it * h)).bar.y }
        fun high(i: Int) = high[Math.floorMod(i, n)]
        val out = DoubleArray(n)
        var x = .02
        var v = 0.0
        for (i in 0 until 2 * n) {
            val up = (high(i + 2) - 2 * high(i) + high(i - 2)) / (2 * h * 2 * h)
            repeat(6) {
                v += (NOD * NOD * (.02 * (1 + up / 9.8).coerceIn(-.4, 2.2) - x) - 2 * CALM * NOD * v) * h / 6
                x += v * h / 6
            }
            out[(i + 1) % n] = x
        }
        return out
    }

    private companion object {
        /** Moments a second. */
        const val RATE = 120

        /** How fast a bar swings, and how fast that dies out. */
        const val NOD = 21
        const val CALM = .22

        val PULLS = setOf(
            Muscle.Back, Muscle.Traps, Muscle.Biceps, Muscle.RearDelt, Muscle.Forearms, Muscle.Hams, Muscle.Core,
            Muscle.SideDelt, Muscle.Calves,
        )

        fun push(u: Double) = u.pow(1.4) * (1 - u).pow(1.4) * (1 - .35 * exp(-((u - .43) / .15).pow(2)))
        fun pull(u: Double) = u.pow(1.25) * (1 - u).pow(1.5)
        fun lower(u: Double) = step(u / .38) * step((1 - u) / .46)

        /** The number at place [x] of a loop. */
        fun look(loop: DoubleArray, x: Double): Double {
            val i = floor(x).toInt()
            val a = loop[Math.floorMod(i, loop.size)]
            return a + (loop[Math.floorMod(i + 1, loop.size)] - a) * (x - i)
        }
    }
}

/** One exercise in motion. Keep one for as long as the exercise is on screen. */
internal class MotionPlayer(val motion: Motion) {
    private val rhythm by lazy { MotionRhythm(motion) }

    /** Works out the rhythm and unpacks the machines. That takes a moment, so do it before the first picture and away from the main thread. */
    fun prepare() {
        rhythm.at(0.0)
        Lifter.REST_LENGTHS
        for (gear in motion.machines) gear.machine.part
        for (gear in motion.gear) gear.skin?.part
    }

    private fun body(seconds: Double) = Body(motion, motion.sample(rhythm.at(seconds)).first)

    /** The step that belongs to [seconds]. */
    fun step(seconds: Double) = motion.sample(rhythm.at(seconds)).second

    fun lifter(seconds: Double) = body(seconds).let { Lifter(it, rhythm.breath(seconds), rhythm.whip(seconds, it)) }

    fun muscles(lifter: Lifter, seconds: Double, into: FloatArray) = lifter.muscles(Lifter(body(seconds + .012)), into)
}
