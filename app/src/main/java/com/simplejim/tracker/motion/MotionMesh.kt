package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** What a triangle is made of. The order is the order of the colours in [MotionPalette] and of [Lifter.BODY] and on. */
internal enum class Material { Body, Main, Support, Tendon, Base, Pad, Steel, Plate, Rim, Ring, Frame, Floor }

/** Collects triangles. Each corner is a point, the way its surface faces, and a [Material]. */
internal class MeshBuilder {
    var corners = FloatArray(60_000)
        private set
    var order = IntArray(60_000)
        private set

    /** Numbers used in [corners], and places used in [order]. */
    var size = 0
        private set
    var count = 0
        private set

    fun clear() {
        size = 0
        count = 0
    }

    private fun need(points: Int, places: Int) {
        if (size + points * CORNER > corners.size) corners = corners.copyOf(max(corners.size * 2, size + points * CORNER))
        if (count + places > order.size) order = order.copyOf(max(order.size * 2, count + places))
    }

    private fun put(x: Double, y: Double, z: Double, nx: Double, ny: Double, nz: Double, material: Material) {
        corners[size] = x.toFloat()
        corners[size + 1] = y.toFloat()
        corners[size + 2] = z.toFloat()
        corners[size + 3] = nx.toFloat()
        corners[size + 4] = ny.toFloat()
        corners[size + 5] = nz.toFloat()
        corners[size + 6] = material.ordinal.toFloat()
        size += CORNER
    }

    private fun corner(p: Vec, n: Vec, material: Material) {
        need(1, 1)
        order[count++] = size / CORNER
        put(p.x, p.y, p.z, n.x, n.y, n.z, material)
    }

    /** Joins [rows] rings of [around] points each, already written from corner [first] on, into a closed skin. */
    private fun join(first: Int, rows: Int, around: Int) {
        for (i in 0 until rows - 1) for (j in 0 until around) {
            val next = if (j + 1 == around) 0 else j + 1
            val p = first + i * around
            val q = p + around
            order[count] = p + j
            order[count + 1] = q + j
            order[count + 2] = q + next
            order[count + 3] = p + j
            order[count + 4] = q + next
            order[count + 5] = p + next
            count += 6
        }
    }

    /** Rings of points with smooth normals. [g] holds x, y and z of every point. */
    fun rings(g: DoubleArray, rows: Int, around: Int, material: Material) {
        need(rows * around, rows * around * 6)
        val first = size / CORNER
        for (i in 0 until rows) {
            val up = min(rows - 1, i + 1) * around
            val down = max(0, i - 1) * around
            val me = i * around
            var mx = 0.0
            var my = 0.0
            var mz = 0.0
            for (j in 0 until around) {
                val q = (me + j) * 3
                mx += g[q]
                my += g[q + 1]
                mz += g[q + 2]
            }
            mx /= around
            my /= around
            mz /= around
            for (j in 0 until around) {
                val p = (up + j) * 3
                val q = (down + j) * 3
                val e = (me + if (j + 1 == around) 0 else j + 1) * 3
                val h = (me + if (j == 0) around - 1 else j - 1) * 3
                val o = (me + j) * 3
                val ux = g[p] - g[q]
                val uy = g[p + 1] - g[q + 1]
                val uz = g[p + 2] - g[q + 2]
                val wx = g[e] - g[h]
                val wy = g[e + 1] - g[h + 1]
                val wz = g[e + 2] - g[h + 2]
                val x = uy * wz - uz * wy
                val y = uz * wx - ux * wz
                val z = ux * wy - uy * wx
                var l = sqrt(x * x + y * y + z * z)
                if (l == 0.0) l = 1.0
                if (x * (g[o] - mx) + y * (g[o + 1] - my) + z * (g[o + 2] - mz) < 0) l = -l
                put(g[o], g[o + 1], g[o + 2], x / l, y / l, z / l, material)
            }
        }
        join(first, rows, around)
    }

    /** A ready-made shape with its own normals, moved to [at] and turned as a whole. */
    fun stamp(shape: ReadyShape, at: Vec, x: Vec, y: Vec, z: Vec, material: Material) {
        need(shape.rows * shape.around, shape.rows * shape.around * 6)
        val first = size / CORNER
        val g = shape.data
        for (i in g.indices step 6) {
            val a = g[i].toDouble()
            val b = g[i + 1].toDouble()
            val c = g[i + 2].toDouble()
            val d = g[i + 3].toDouble()
            val e = g[i + 4].toDouble()
            val f = g[i + 5].toDouble()
            put(
                at.x + a * x.x + b * y.x + c * z.x, at.y + a * x.y + b * y.y + c * z.y, at.z + a * x.z + b * y.z + c * z.z,
                d * x.x + e * y.x + f * z.x, d * x.y + e * y.y + f * z.y, d * x.z + e * y.z + f * z.z, material,
            )
        }
        join(first, shape.rows, shape.around)
    }

    /** A rod with round ends, which can have different sizes. */
    fun pill(a: Vec, b: Vec, ra: Double, rb: Double, material: Material, around: Int = 12, cap: Int = 4) {
        val d = b - a
        val length = d.length()
        val axis = if (length > 1e-6) d * (1 / length) else Vec(0.0, 1.0, 0.0)
        val x = across(axis)
        val y = axis cross x
        val circle = circle(around)
        val rows = cap * 2 + 2
        need(rows * around, rows * around * 6)
        val first = size / CORNER
        for (i in 0 until rows) {
            val end = i > cap
            val e = (if (end) rows - 1 - i else i) / cap.toDouble() * PI / 2
            val r = max(.01, sin(e))
            val w = if (end) cos(e) else -cos(e)
            val big = if (end) rb else ra
            val p = if (end) b else a
            for (j in 0 until around) {
                val c = circle[j * 2] * r
                val s = circle[j * 2 + 1] * r
                val nx = x.x * c + y.x * s + axis.x * w
                val ny = x.y * c + y.y * s + axis.y * w
                val nz = x.z * c + y.z * s + axis.z * w
                put(p.x + nx * big, p.y + ny * big, p.z + nz * big, nx, ny, nz, material)
            }
        }
        join(first, rows, around)
    }

    fun tube(points: List<Vec>, r: Double, material: Material, around: Int = 10) {
        for (i in 1 until points.size) pill(points[i - 1], points[i], r, r, material, around, 2)
    }

    /** One step of a turned shape: how far along the axis, how far from it, and what the surface up to here is made of. */
    class Edge(val along: Double, val radius: Double, val material: Material)

    /** A shape made on a lathe, with sharp edges. */
    fun turned(center: Vec, axis: Vec, edges: List<Edge>, around: Int = 40) {
        val x = across(axis)
        val y = axis cross x
        val circle = circle(around)
        for (q in 1 until edges.size) {
            val a = edges[q - 1]
            val b = edges[q]
            var l = hypot(b.along - a.along, b.radius - a.radius)
            if (l == 0.0) l = 1.0
            val nr = (b.along - a.along) / l
            val na = -(b.radius - a.radius) / l
            need(around * 2, around * 12)
            val first = size / CORNER
            for (edge in arrayOf(a, b)) for (i in 0 until around) {
                val c = circle[i * 2]
                val s = circle[i * 2 + 1]
                val ox = x.x * c + y.x * s
                val oy = x.y * c + y.y * s
                val oz = x.z * c + y.z * s
                put(
                    center.x + axis.x * edge.along + ox * edge.radius, center.y + axis.y * edge.along + oy * edge.radius,
                    center.z + axis.z * edge.along + oz * edge.radius,
                    ox * nr + axis.x * na, oy * nr + axis.y * na, oz * nr + axis.z * na, b.material,
                )
            }
            join(first, 2, around)
        }
    }

    /** A box with cut edges and corners. */
    fun box(center: Vec, axes: List<Vec>, size: Vec, material: Material, cut: Double = min(.018, min(size.x, min(size.y, size.z)) * .3)) {
        val half = doubleArrayOf(size.x / 2, size.y / 2, size.z / 2)
        fun at(p: DoubleArray) = center.plus(axes[0], p[0]).plus(axes[1], p[1]).plus(axes[2], p[2])
        for (a in 0 until 3) for (f in SIGNS) {
            val b = (a + 1) % 3
            val d = (a + 2) % 3
            fun point(x: Double, y: Double, deep: Double): Vec {
                val p = DoubleArray(3)
                p[a] = f * (half[a] - deep)
                p[b] = x
                p[d] = y
                return at(p)
            }
            val wide = half[b] - cut
            val high = half[d] - cut
            val n = axes[a] * f
            val face = arrayOf(point(-wide, -high, 0.0), point(wide, -high, 0.0), point(wide, high, 0.0), point(-wide, high, 0.0))
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) corner(face[i], n, material)
            for (g in SIGNS) {
                val side = axes[b] * g
                val p1 = point(g * wide, -high, 0.0)
                val p2 = point(g * wide, high, 0.0)
                val q1 = point(g * (wide + cut), -high, cut)
                val q2 = point(g * (wide + cut), high, cut)
                corner(p1, n, material)
                corner(q1, side, material)
                corner(q2, side, material)
                corner(p1, n, material)
                corner(q2, side, material)
                corner(p2, n, material)
            }
            for (x in SIGNS) for (y in SIGNS) {
                corner(point(x * wide, y * high, 0.0), n, material)
                corner(point(x * wide + x * cut, y * high, cut), axes[b] * x, material)
                corner(point(x * wide, y * high + y * cut, cut), axes[d] * y, material)
            }
        }
    }

    companion object {
        /** Numbers for each corner. */
        const val CORNER = 7
        private val SIGNS = doubleArrayOf(1.0, -1.0)
        private val circles = arrayOfNulls<DoubleArray>(64)

        /** The cosine and sine of [around] steps round a circle. */
        fun circle(around: Int): DoubleArray = circles[around] ?: DoubleArray(around * 2) {
            val a = it / 2 / around.toDouble() * 2 * PI
            if (it % 2 == 0) cos(a) else sin(a)
        }.also { circles[around] = it }

        /** Some direction at right angles to [axis]. */
        private fun across(axis: Vec) = (if (abs(axis.y) > .9) Vec(1.0, 0.0, 0.0) else Vec(0.0, 1.0, 0.0)).square(axis)
    }
}

/** A shape written down once, as x, y, z and normal of each corner. */
internal class ReadyShape(val data: FloatArray, val rows: Int, val around: Int)

/** The head: an egg pushed and pulled into a face. x is out to the side, y up and z forward. */
private val HEAD: ReadyShape by lazy {
    val outline = Shape(
        doubleArrayOf(-.121, .008, .008, .05), doubleArrayOf(-.116, .024, .02, .048), doubleArrayOf(-.1, .038, .036, .04),
        doubleArrayOf(-.078, .048, .055, .025), doubleArrayOf(-.05, .055, .07, .012), doubleArrayOf(-.02, .061, .079, .005),
        doubleArrayOf(.01, .066, .087, .001), doubleArrayOf(.04, .069, .092, -.004), doubleArrayOf(.066, .068, .09, -.007),
        doubleArrayOf(.088, .06, .079, -.009), doubleArrayOf(.104, .046, .06, -.01), doubleArrayOf(.114, .028, .037, -.01),
        doubleArrayOf(.118, .0004, .0004, -.01),
    )
    val around = 56
    val rows = 53
    val g = DoubleArray(rows * around * 3)
    var put = 0
    for (i in 0 until rows) {
        val y = -.121 + .239 * (.5 - .5 * cos(i / (rows - 1.0) * PI))
        val girth = outline.at(y)
        for (j in 0 until around) {
            // More points towards the front, where the face is.
            val q = (j / around.toDouble() * 2 + 1) % 2 - 1
            val a = 180 * sign(q) * (.45 * abs(q) + .55 * q * q)
            val b = abs(a)
            fun bump(height: Double, up: Double, angle: Double, tall: Double, wide: Double) =
                height * exp(-((y - up) / tall).pow(2) - ((b - angle) / wide).pow(2))
            // Brow, eye sockets, closed lids with their crease, cheekbones.
            val upper = bump(.006, .036, 20.0, .009, 20.0) + bump(-.0095, .014, 25.0, .014, 13.0) +
                bump(.0065, .011, 25.0, .0085, 10.0) + bump(-.0022, .0075, 25.0, .0016, 11.0) +
                bump(.005, -.014, 44.0, .014, 15.0) + bump(-.0025, -.048, 46.0, .02, 14.0)
            // Nose with its wings, lips, the fold under them, chin and jaw.
            val lower = bump(.02, -.021, 0.0, .01, 6.5) + bump(.012, -.002, 0.0, .018, 5.0) +
                bump(.006, -.025, 9.0, .0055, 4.0) + bump(.0045, -.054, 0.0, .006, 19.0) +
                bump(-.0035, -.0535, 0.0, .0017, 20.0) + bump(.0025, -.049, 0.0, .003, 13.0) +
                bump(.003, -.0585, 0.0, .0035, 12.0) + bump(-.003, -.071, 0.0, .005, 16.0) +
                bump(.006, -.092, 0.0, .013, 20.0) + bump(.004, -.085, 62.0, .012, 18.0)
            g[put++] = sin(a * DEGREES) * (girth.wide + upper + lower)
            g[put++] = y
            g[put++] = cos(a * DEGREES) * (girth.deep + upper + lower) + girth.forward
        }
    }
    val mesh = MeshBuilder().apply { rings(g, rows, around, Material.Body) }
    ReadyShape(
        FloatArray(rows * around * 6) { mesh.corners[it / 6 * MeshBuilder.CORNER + it % 6] }, rows, around,
    )
}

/** Adds everything but the muscles: the body under them, head, hands, feet and equipment. */
internal fun MeshBuilder.add(lifter: Lifter) = LifterMesh(this, lifter).build()

private class LifterMesh(private val mesh: MeshBuilder, private val lifter: Lifter) {
    private val body = lifter.body
    private val motion = lifter.motion

    fun build() {
        trunk()
        head()
        for (side in lifter.sides) limbs(side)
        equipment()
    }

    private fun loft(side: LifterSide, part: BodyPart, from: Double, to: Double, rows: Int, around: Int) {
        val circle = MeshBuilder.circle(around)
        // The top of the arm bone is a dome.
        val dome = if (part == BodyPart.Arm) DOME.size else 0
        val g = DoubleArray((rows + 1 + dome) * around * 3)
        var put = dome * around * 3
        for (i in 0..rows) {
            val t = from + (to - from) * i / rows
            val girth = part.shape.at(t)
            val section = side.section(part, t)
            for (j in 0 until around) {
                val p = section.at(
                    girth.outward + circle[j * 2 + 1] * girth.wide,
                    girth.forward + circle[j * 2] * girth.deep * section.depth,
                )
                g[put++] = p.x
                g[put++] = p.y
                g[put++] = p.z
            }
        }
        if (dome > 0) {
            val base = dome * around * 3
            val c = side.section(part, 0.0).center
            val axis = (side.section(part, 1.0).center - c).unit()
            put = 0
            for (k in DOME) for (j in 0 until around) {
                val high = .042 * sqrt(1 - k * k)
                g[put] = c.x + (g[base + j * 3] - c.x) * k - axis.x * high
                g[put + 1] = c.y + (g[base + j * 3 + 1] - c.y) * k - axis.y * high
                g[put + 2] = c.z + (g[base + j * 3 + 2] - c.z) * k - axis.z * high
                put += 3
            }
        }
        mesh.rings(g, rows + 1 + dome, around, Material.Base)
    }

    private fun trunk() {
        loft(lifter.sides[0], BodyPart.Trunk, -.09, .548, 30, 28)
        loft(lifter.sides[0], BodyPart.Neck, -.1, 1.1, 8, 24)
    }

    private fun head() {
        mesh.stamp(HEAD, lifter.headCenter, SIDEWAYS, lifter.headUp, lifter.headFront, Material.Body)
        for (z in SIGNS) {
            // Ear: a small shell with a rim.
            fun at(up: Double, front: Double, out: Double) =
                lifter.headCenter.plus(lifter.headUp, up).plus(lifter.headFront, front).plus(SIDEWAYS, z * out)
            mesh.tube(
                listOf(
                    at(-.03, -.002, .062), at(-.018, -.016, .069), at(.002, -.024, .074), at(.02, -.02, .076),
                    at(.027, -.008, .074), at(.02, .003, .07), at(.006, .004, .067),
                ),
                .0042, Material.Body, 8,
            )
            mesh.pill(at(-.024, -.004, .062), at(.012, -.01, .064), .009, .012, Material.Body, 10, 3)
        }
    }

    private fun limbs(side: LifterSide) {
        val o = side.joints
        val up = body.chest.up
        val front = body.chest.forward
        loft(side, BodyPart.Thigh, BodyPart.Thigh.shape.first, 1.0, 14, 24)
        loft(side, BodyPart.Shin, BodyPart.Shin.shape.first, 1.0, 14, 22)
        loft(side, BodyPart.Arm, 0.0, 1.0, 12, 20)
        loft(side, BodyPart.Forearm, BodyPart.Forearm.shape.first, 1.0, 10, 18)
        mesh.pill(o.elbow, o.elbow, .036, .036, Material.Body, 16, 6)
        mesh.pill(o.knee, o.knee.plus(o.kneeFront, .003), .045, .044, Material.Base, 18, 6)
        // Shoulder blade and armpit.
        mesh.pill(
            o.shoulder.plus(up, -.008), body.at(.475).mix(o.shoulder, .45).plus(front, -.014),
            .038, .042, Material.Base, 18, 5,
        )
        mesh.pill(
            o.shoulder.plus(up, -.02), body.at(.37).plus(SIDEWAYS, o.side * .108).plus(front, -.012),
            .036, .056, Material.Base, 18, 5,
        )
        // Point of the elbow, kneecap and its tendon, collarbone.
        mesh.pill(
            o.elbow.plus(o.elbowFront, -.022), o.elbow.plus(o.elbowFront, -.02).plus(o.along, .03),
            .017, .014, Material.Body, 12, 4,
        )
        val leg = (o.hip - o.ankle).unit()
        val cap = o.knee.plus(o.kneeFront, .031)
        mesh.pill(cap.plus(leg, .012), cap.plus(leg, -.012), .025, .02, Material.Body, 16, 5)
        mesh.pill(cap.plus(leg, -.02), side.skin(BodyPart.Shin, .13, 0.0, -.002), .011, .008, Material.Tendon, 12, 3)
        mesh.tube(COLLARBONE.map(side::skin), .0065, Material.Body, 8)
        foot(o)
        hand(o)
    }

    private fun foot(o: BodySide) {
        val lift = o.footUp ?: (if (motion.feet.direction != null) (o.knee - o.ankle).unit() else Vec(0.0, 1.0, 0.0)).square(o.toeDirection)
        val out = (o.toeDirection cross lift).unit() * o.side.toDouble()
        val toes = o.toes
        fun bent(t: Double) = toes != null && t > .125

        /** The point [t] metres in front of the ankle, [x] outward and [y] up. */
        fun at(t: Double, x: Double, y: Double) =
            if (toes != null && bent(t)) toes.ball.plus(toes.direction, t - .13).plus(toes.up, .085).plus(out, x).plus(toes.up, y)
            else o.ankle.plus(o.toeDirection, t).plus(out, x).plus(lift, y)
        val around = 20
        val g = DoubleArray(FOOT.size * around * 3)
        var put = 0
        for ((t, wide, top, bottom, shift) in FOOT) for (j in 0 until around) {
            val e = j / around.toDouble() * 2 * PI
            val c = cos(e)
            val s = sin(e)
            // The arch is on the inside.
            val arch = if (s < 0 && c < 0 && t > 0 && t < .1) .012 * sin(t / .1 * PI) else 0.0
            val p = at(
                t, shift + wide * sign(s) * abs(s).pow(.8),
                (top + bottom) / 2 + (top - bottom) / 2 * sign(c) * abs(c).pow(if (c < 0) .5 else 1.0) + arch,
            )
            g[put++] = p.x
            g[put++] = p.y
            g[put++] = p.z
        }
        mesh.rings(g, FOOT.size, around, Material.Body)
        for ((x, r, from, to) in TOES) {
            mesh.pill(at(from - .012, x, r - .085), at(to - r, x, r - .085), r, r * .95, Material.Body, 10, 4)
        }
        for ((z, y) in ANKLE_BONES) {
            mesh.pill(
                o.ankle.plus(out, z * .026).plus(lift, y), o.ankle.plus(out, z * .024).plus(lift, y + .02),
                .017, .017 * .8, Material.Body, 12, 4,
            )
        }
    }

    private fun finger(points: List<Vec>, vararg r: Double) {
        for (i in 1 until points.size) mesh.pill(points[i - 1], points[i], r[i - 1], r[i], Material.Body, 10, 3)
    }

    private fun hand(o: BodySide) {
        val wrist = o.elbow.mix(o.straightHand, .86)
        val palm = o.palm
        if (palm != null) openHand(o, wrist, palm) else fist(o, wrist)
    }

    private fun openHand(o: BodySide, wrist: Vec, palm: Vec) {
        val out = (palm cross o.along).unit() * -o.side.toDouble()
        fun at(x: Double, z: Double, y: Double = 0.0) = o.hand.plus(palm, x).plus(out, z).plus(o.along, y)
        mesh.pill(wrist, at(-.004, 0.0, -.012), .024, .025, Material.Body, 14, 4)
        for (z in doubleArrayOf(-.027, -.009, .009, .026)) finger(listOf(at(-.012, z * .7, -.012), at(.05, z, -.002)), .016, .0135)
        for ((z, middle, end, r) in OPEN_FINGERS) {
            finger(
                listOf(
                    at(.048, z), at((.05 + middle) / 2 + .003, z * 1.04, -.004), at(middle, z * 1.08), at(end, z * 1.1, .003),
                ),
                r + .001, r, r * .95, r * .85,
            )
        }
        finger(listOf(at(-.004, -.022, -.004), at(.026, -.046, -.002), at(.056, -.054, .002)), .015, .0122, .0096)
    }

    private fun fist(o: BodySide, wrist: Vec) {
        val out = o.along.square(o.axis)
        val knuckles = (o.axis cross out) * o.side.toDouble()

        /** A point round the bar: the angle [a] from the palm, [r] from the middle and [z] along the bar. */
        fun on(a: Double, r: Double, z: Double) = o.hand.plus(out, -cos(a) * r).plus(knuckles, sin(a) * r).plus(o.axis, z)
        mesh.pill(wrist, on(.35, .036, 0.0), .024, .023, Material.Body, 14, 4)
        for (z in doubleArrayOf(-.031, -.0105, .0105, .031)) finger(listOf(on(.25, .037, z * .75), on(1.05, .035, z)), .0165, .0135)
        for ((n, r) in doubleArrayOf(.0112, .0118, .0114, .0102).withIndex()) {
            val z = (n - 1.5) * .0215
            finger(
                listOf(on(1.0, .031, z), on(1.75, .031, z), on(2.5, .031, z), on(3.2, .031, z), on(3.95, .031, z)),
                r * 1.12, r * 1.02, r, r * .96, r * .84,
            )
        }
        finger(
            listOf(on(.1, .032, -.028), on(-.55, .036, -.036), on(-1.35, .033, -.034), on(-2.15, .031, -.028)),
            .0165, .0138, .0118, .0098,
        )
    }

    private fun equipment() {
        if (motion.barbell) barbell()
        for (part in body.equipment()) {
            val material = when (part.color) {
                GearColor.Pad -> Material.Pad
                GearColor.Steel -> Material.Steel
                GearColor.Plate -> Material.Plate
                GearColor.Frame -> Material.Frame
            }
            when (part) {
                is Rod -> mesh.pill(lower(part.a), lower(part.b), part.radius, part.radius, material, if (part.radius > .012) 14 else 8, 3)
                is Disc -> disc(part, material)
                is Box -> mesh.box(lower(part.center), part.axes, part.size, material)
            }
        }
        if (motion.pullBar) {
            val bar = Vec(body.pose[Joint.BarX], body.pose[Joint.BarY], 0.0)
            mesh.pill(bar.plus(SIDEWAYS, -.72), bar.plus(SIDEWAYS, .72), .017, .017, Material.Steel, 16, 3)
            for (z in doubleArrayOf(.72, -.72)) {
                mesh.pill(bar + Vec(0.0, 0.0, z), bar + Vec(0.0, .6, z), .024, .024, Material.Frame, 16, 3)
            }
        }
        if (motion.bench) {
            val top = motion.benchTop
            mesh.box(
                Vec(-.325, top - .0375, 0.0), listOf(Vec(1.0, 0.0, 0.0), Vec(0.0, 1.0, 0.0), SIDEWAYS),
                Vec(1.25, .075, .29), Material.Pad, .02,
            )
            for (x in doubleArrayOf(-.72, .2)) {
                mesh.pill(Vec(x, .024, -.2), Vec(x, .024, .2), .022, .022, Material.Frame, 14, 4)
                mesh.pill(Vec(x, .02, 0.0), Vec(x, top - .08, 0.0), .026, .026, Material.Frame, 14, 3)
            }
        }
    }

    /** Equipment is placed as if a body rolled on its side stood on the ground. */
    private fun lower(p: Vec) = Vec(p.x, p.y - motion.rollHeight, p.z)

    private fun disc(d: Disc, material: Material) {
        val w = d.width
        val r = d.radius
        val e = min(.006, min(w * .2, r * .2))
        val rim = if (d.color == GearColor.Plate) Material.Rim else material
        mesh.turned(
            lower(d.center).plus(d.axis, -w / 2), d.axis,
            listOf(
                MeshBuilder.Edge(0.0, .0005, material), MeshBuilder.Edge(0.0, r * .8, material), MeshBuilder.Edge(e * .6, r * .84, rim),
                MeshBuilder.Edge(0.0, r * .9, rim), MeshBuilder.Edge(0.0, r - e, rim), MeshBuilder.Edge(e, r, rim),
                MeshBuilder.Edge(w - e, r, rim), MeshBuilder.Edge(w, r - e, rim), MeshBuilder.Edge(w, r * .9, rim),
                MeshBuilder.Edge(w - e * .6, r * .84, rim), MeshBuilder.Edge(w, r * .8, material), MeshBuilder.Edge(w, .0005, material),
            ),
            if (r > .08) 40 else 24,
        )
    }

    private fun barbell() {
        val load = motion.load
        val held = min(if (motion.grip == 0.0) .3 else motion.grip, .5)

        /** The middle of the bar at [z]: bent for a curl bar, and drooping at the ends under load. */
        fun bar(z: Double): Vec {
            val u = min(4.0, abs(z) / .07)
            val n = u.toInt()
            val bend = load.bend * (ZIGZAG[n] + (ZIGZAG[n + 1] - ZIGZAG[n]) * (u - n))
            val x = max(0.0, abs(z) - held)
            return body.bar + Vec(0.0, bend - lifter.whip * x * x * 3, z)
        }
        mesh.tube(List(49) { bar(load.at * (it - 24) / 24.0) }, .014, Material.Steel, 14)
        for (side in SIGNS) {
            val c = bar(side * load.at)
            val axis = (bar(side * load.end) - c).unit()
            val sleeve = load.end - load.at
            fun steel(along: Double, r: Double) = MeshBuilder.Edge(along, r, Material.Steel)
            mesh.turned(
                c, axis,
                listOf(steel(-.022, .014), steel(-.022, .03), steel(-.004, .03), steel(-.004, .0245), steel(sleeve, .0245), steel(sleeve, .001)),
                24,
            )
            if (load.plate == 0.0) continue
            val half = load.thick * .5
            if (load.thick > .04) {
                plate(c, axis, half)
                plate(c.plus(axis, half + .003), axis, half - .003)
            } else plate(c, axis, load.thick)
        }
    }

    private fun plate(c: Vec, axis: Vec, w: Double) {
        val r = motion.load.plate
        fun edge(along: Double, radius: Double, material: Material) = MeshBuilder.Edge(along, radius, material)
        mesh.turned(
            c, axis,
            listOf(
                edge(w * .3, .025, Material.Plate), edge(w * .3, r * .3, Material.Ring), edge(w * .06, r * .34, Material.Ring),
                edge(w * .06, r * .4, Material.Plate), edge(w * .3, r * .46, Material.Plate), edge(w * .3, r * .8, Material.Plate),
                edge(0.0, r * .85, Material.Rim), edge(0.0, r * .97, Material.Rim), edge(w * .15, r, Material.Rim),
                edge(w * .85, r, Material.Rim), edge(w, r * .97, Material.Rim), edge(w, r * .85, Material.Rim),
                edge(w * .7, r * .8, Material.Plate), edge(w * .7, r * .46, Material.Plate), edge(w * .94, r * .4, Material.Plate),
                edge(w * .94, r * .34, Material.Ring), edge(w * .7, r * .3, Material.Ring), edge(w * .7, .025, Material.Plate),
            ),
        )
    }

    private companion object {
        val SIGNS = doubleArrayOf(1.0, -1.0)
        val DOME = doubleArrayOf(.02, .5, .87)
        val ZIGZAG = doubleArrayOf(0.0, -1.0, .4, -.6, 0.0, 0.0)
        val COLLARBONE = listOf(
            SkinPoint(BodyPart.Trunk, .486, 6.0, .004), SkinPoint(BodyPart.Trunk, .489, 26.0, .008),
            SkinPoint(BodyPart.Trunk, .487, 50.0, .009), SkinPoint(BodyPart.Trunk, .486, 72.0, .008),
        )

        /** Metres in front of the ankle, half width, top, bottom and shift outward. */
        val FOOT = arrayOf(
            doubleArrayOf(-.071, .012, -.05, -.068, 0.0), doubleArrayOf(-.066, .024, -.03, -.08, 0.0),
            doubleArrayOf(-.05, .031, -.004, -.085, 0.0), doubleArrayOf(-.025, .034, .016, -.085, 0.0),
            doubleArrayOf(.005, .035, .024, -.083, .001), doubleArrayOf(.035, .036, .006, -.08, .003),
            doubleArrayOf(.065, .039, -.018, -.08, .004), doubleArrayOf(.095, .044, -.038, -.083, .003),
            doubleArrayOf(.125, .047, -.052, -.085, .002), doubleArrayOf(.15, .045, -.06, -.085, .001),
            doubleArrayOf(.163, .038, -.066, -.084, 0.0),
        )

        /** Each toe: outward, radius, where it starts and where it ends. */
        val TOES = arrayOf(
            doubleArrayOf(-.032, .0135, .155, .2), doubleArrayOf(-.011, .0095, .16, .2), doubleArrayOf(.007, .009, .157, .193),
            doubleArrayOf(.023, .0085, .152, .183), doubleArrayOf(.037, .008, .146, .172),
        )
        val ANKLE_BONES = arrayOf(doubleArrayOf(1.0, -.012), doubleArrayOf(-1.0, -.004))
        val OPEN_FINGERS = arrayOf(
            doubleArrayOf(-.028, .097, .118, .0098), doubleArrayOf(-.0095, .103, .13, .0102),
            doubleArrayOf(.0095, .1, .124, .0098), doubleArrayOf(.0275, .09, .108, .0086),
        )
    }
}
