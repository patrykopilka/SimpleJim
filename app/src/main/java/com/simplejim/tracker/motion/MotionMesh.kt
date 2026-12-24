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
        doubleArrayOf(-.121, .0004, .0004, .05), doubleArrayOf(-.116, .024, .02, .048), doubleArrayOf(-.1, .038, .036, .04),
        doubleArrayOf(-.078, .048, .055, .025), doubleArrayOf(-.05, .055, .07, .012), doubleArrayOf(-.02, .061, .079, .005),
        doubleArrayOf(.01, .066, .087, .001), doubleArrayOf(.04, .069, .092, -.004), doubleArrayOf(.066, .068, .09, -.007),
        doubleArrayOf(.088, .06, .079, -.009), doubleArrayOf(.104, .046, .06, -.01), doubleArrayOf(.114, .0285, .0375, -.01),
        doubleArrayOf(.1171, .0135, .0178, -.01), doubleArrayOf(.118, .0004, .0004, -.01),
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

/**
 * An ear: a shell that stands off the head at the back, with a rolled rim, a ridge inside it, a hollow and a lobe. Its
 * rings go from the root behind it over the rim into the hollow.
 */
private val EAR: ReadyShape by lazy {
    // Size, and height above the plane of the ear.
    val rings = arrayOf(
        .5 to -.022, .82 to -.008, .97 to -.003, 1.02 to .0005, 1.0 to .004, .93 to .0062, .85 to .0048, .77 to .0008,
        .7 to .0012, .62 to .0036, .54 to .0032, .45 to -.001, .32 to -.0034, .15 to -.0042, .01 to -.0044,
    )
    val around = 32
    val points = rings.map { (size, high) ->
        Array(around) { j ->
            val a = j / around.toDouble() * 2 * PI
            val y = cos(a) * .031 * size
            val z = -sin(a) * .0178 * (1 + .24 * cos(a)) * size
            val lobe = ease(((-.013 - y) / .01).coerceIn(0.0, 1.0))
            val front = ease(((z - .001) / .01).coerceIn(0.0, 1.0)) * (1 - lobe)
            var up = high + if (size < .9) {
                (.0022 - high) * lobe * ease((size / .5).coerceIn(0.0, 1.0)) + (.0005 - high) * front * .6
            } else -.005 * front
            if (size < .97 && size > .1) up += .0062 * exp(-((y + .003) / .006).pow(2) - ((z - .0095) / .0045).pow(2))
            // The top leans back, and the back edge stands away from the head.
            val back = z - .22 * y
            Vec(.069 - (z - .008) * .33 + up, .003 + y, -.0135 + back + up * .3)
        }
    }
    val data = FloatArray(rings.size * around * 6)
    var put = 0
    for ((i, ring) in points.withIndex()) for ((j, p) in ring.withIndex()) {
        val n = ((ring[(j + around - 1) % around] - ring[(j + 1) % around]) cross
            (points[min(rings.size - 1, i + 1)][j] - points[max(0, i - 1)][j])).unit()
        for (v in doubleArrayOf(p.x, p.y, p.z, n.x, n.y, n.z)) data[put++] = v.toFloat()
    }
    ReadyShape(data, rings.size, around)
}

/** Adds everything but the muscles: the body under them, head, hands, feet and equipment. */
internal fun MeshBuilder.add(lifter: Lifter) = LifterMesh(this, lifter).build()

private class LifterMesh(private val mesh: MeshBuilder, private val lifter: Lifter) {
    private val body = lifter.body
    private val motion = lifter.motion
    private val gear = body.equipment()

    fun build() {
        trunk()
        head()
        for (side in lifter.sides) limbs(side)
        equipment()
    }

    private fun loft(
        side: LifterSide, part: BodyPart, from: Double, to: Double, rows: Int, around: Int, material: Material = Material.Base,
    ) {
        val out = RingPoints(rows + 1, around)
        for (i in 0..rows) {
            val u = i / rows.toDouble()
            // More rows at the bottom of the trunk, which is round.
            val t = from + (to - from) * if (part == BodyPart.Trunk) 1.06 * u * u / (u + .06) else u
            ring(out, side, part, t, 0.0)
        }
        out.addTo(mesh, material)
    }

    /** A ring [high] metres above the plain body. */
    private fun ring(out: RingPoints, side: LifterSide, part: BodyPart, t: Double, high: Double) {
        val girth = part.shape.at(t)
        val section = side.section(part, t)
        out.ring { c, s -> section.at(girth.outward + s * (girth.wide + high), girth.forward + c * (girth.deep * section.depth + high)) }
    }

    private fun trunk() {
        loft(lifter.sides[0], BodyPart.Trunk, -.075, .548, 34, 28)
        loft(lifter.sides[0], BodyPart.Neck, -.1, 1.1, 8, 24)
    }

    private fun head() {
        mesh.stamp(HEAD, lifter.headCenter, SIDEWAYS, lifter.headUp, lifter.headFront, Material.Body)
        for (z in SIGNS) mesh.stamp(EAR, lifter.headCenter, SIDEWAYS * z, lifter.headUp, lifter.headFront, Material.Body)
    }

    private fun limbs(side: LifterSide) {
        val o = side.joints
        // Around the knee the bone and its sheath are pale.
        loft(side, BodyPart.Thigh, -.05, .8, 12, 24)
        loft(side, BodyPart.Thigh, .8, .91, 2, 24, Material.Tendon)
        loft(side, BodyPart.Shin, 0.0, .14, 3, 22, Material.Tendon)
        loft(side, BodyPart.Shin, .14, .78, 9, 22)
        loft(side, BodyPart.Shin, .78, 1.08, 5, 22, Material.Body)
        arm(side)
        val low = side.section(BodyPart.Thigh, .92)
        mesh.pill(low.center.plus(low.front, .004), o.knee.plus(o.kneeFront, .002), .047, .048, Material.Tendon, 20, 7)
        mesh.pill(
            o.shoulder.plus(body.chest.up, -.002), body.at(.486).mix(o.shoulder, .45).plus(body.chest.forward, -.022),
            .036, .034, Material.Base, 18, 5,
        )
        kneecap(side)
        collarbone(side)
        strap(side, BodyPart.Shin, ANKLE_STRAP, 22)
        foot(o)
        mesh.hand(side, grip(o))
    }

    /**
     * The plain arm is one skin from the dome of the shoulder round the elbow to the wrist. In the bend it leaves room
     * for the muscles on it.
     */
    private fun arm(side: LifterSide) {
        val out = RingPoints(DOME.size + 12 + ELBOW.size + 12, 20)
        fun ring(part: BodyPart, t: Double, size: Double = 1.0, high: Double = 0.0, shift: Vec? = null) {
            val girth = part.shape.at(t)
            val section = side.section(part, t)
            val fold = side.fold(part)
            val k = if (part == BodyPart.Arm) size * (1 - .13 * ease(((.3 - t) / .25).coerceIn(0.0, 1.0))) else size
            out.ring { c, s ->
                var p = section.at(girth.outward + s * (girth.wide + high) * k, girth.forward + c * (girth.deep + high) * k)
                if (fold != null) p = fold.press(p, .003 + .009 * ease((((p - fold.at).length() - .036) / .04).coerceIn(0.0, 1.0)))
                if (shift == null) p else p + shift
            }
        }
        for (k in DOME) ring(BodyPart.Arm, 0.0, k, shift = side.arm.axis * (-.033 * sqrt(1 - k * k)))
        for (i in 0 until 12) ring(BodyPart.Arm, i / 12.0)
        for (t in ELBOW) ring(BodyPart.Elbow, t, high = -.002)
        for (i in 1..12) ring(BodyPart.Forearm, i / 12.0)
        out.addTo(mesh, Material.Base)
        strap(side, BodyPart.Forearm, WRIST_STRAP, 28)
    }

    /** The band at a wrist or ankle that holds the tendons down. */
    private fun strap(side: LifterSide, part: BodyPart, rows: Array<Pair<Double, Double>>, around: Int) {
        val out = RingPoints(rows.size, around)
        for ((t, high) in rows) ring(out, side, part, t, high)
        out.addTo(mesh, Material.Body)
    }

    private fun kneecap(side: LifterSide) {
        val knee = side.section(BodyPart.Knee, 0.0)
        val up = (side.section(BodyPart.Knee, .01).center - knee.center).unit()
        val out = RingPoints(6, 18)
        for (i in 0 until 6) {
            val a = i / 5.0 * 1.569
            val r = cos(a)
            out.ring { c, s ->
                val y = r * if (c > 0) .025 * c else .031 * c
                val x = r * .028 * s * if (c < 0) 1 + .3 * c else 1.0
                knee.center.plus(knee.out, x).plus(up, y).plus(knee.front, .042 + .019 * sin(a))
            }
        }
        out.addTo(mesh, Material.Body)
    }

    /** One smooth S from the breastbone to the tip of the shoulder, and behind it the rim of the shoulder blade. */
    private fun collarbone(side: LifterSide) {
        val p = COLLARBONE.map(side::skin)
        val steps = 12
        val line = List(steps + 1) {
            val x = it / steps.toDouble() * 3
            val k = min(2, x.toInt())
            curve(p[max(0, k - 1)], p[k], p[k + 1], p[min(3, k + 2)], x - k)
        }
        fun thick(i: Int) = .0062 + .0022 * (1 - ease((i / 3.0).coerceIn(0.0, 1.0)))
        for (i in 0 until steps) mesh.pill(line[i], line[i + 1], thick(i), thick(i + 1), Material.Body, 12, 3)
        mesh.pill(p[3], side.skin(BLADE_RIM), .008, .008, Material.Body, 12, 2)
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
        // The ankle joint and the knuckles of bone on both sides of it, which belong to the shin.
        val leg = (o.knee - o.ankle).unit()
        mesh.pill(o.ankle.plus(leg, -.006), o.ankle.plus(leg, .018), .0315, .029, Material.Body, 18, 5)
        for ((z, y) in ANKLE_BONES) {
            mesh.pill(
                o.ankle.plus(out, z * .0162).plus(leg, y), o.ankle.plus(out, z * .012).plus(leg, y + .045),
                .0198, .0165, Material.Body, 18, 6,
            )
        }
    }

    /** How thick the thing in a fist is: the bar, or the rod or round grip that runs through it. An empty fist is clenched. */
    private fun grip(o: BodySide): Double {
        if (motion.hasProps && hypot(o.hand.x - body.bar.x, o.hand.y - body.bar.y) < .01) return if (motion.pullBar) .017 else .014
        var thick = 0.0
        for (part in gear) {
            val (from, axis, length) = when (part) {
                is Rod -> Triple(part.a, (part.b - part.a).unit(), (part.b - part.a).length())
                is Disc -> Triple(part.center.plus(part.axis, -part.width / 2), part.axis, part.width)
                is Box -> continue
            }
            val radius = if (part is Rod) part.radius else (part as Disc).radius
            val d = o.hand - from
            val t = d dot axis
            if (radius < .03 && t > -.03 && t < length + .03 && d.plus(axis, -t).length() < .01 && abs(axis dot o.axis) > .8) {
                thick = max(thick, radius)
            }
        }
        return if (thick == 0.0) .008 else thick
    }

    private fun equipment() {
        if (motion.barbell) barbell()
        for (part in gear) {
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

        fun zigzag(z: Double): Double {
            val u = min(4.0, abs(z) / .07)
            val n = u.toInt()
            return load.bend * (ZIGZAG[n] + (ZIGZAG[n + 1] - ZIGZAG[n]) * (u - n))
        }
        // The bends of a curl bar pass through the middle of both fists.
        val atHands = zigzag(motion.grip)

        /** The middle of the bar at [z]: bent for a curl bar, and drooping at the ends under load. */
        fun bar(z: Double): Vec {
            val bend = zigzag(z) - atHands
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
        val ELBOW = doubleArrayOf(0.0, .17, .34, .5, .66, .83, 1.0)
        val COLLARBONE = listOf(
            SkinPoint(BodyPart.Trunk, .486, 6.0, .003), SkinPoint(BodyPart.Trunk, .489, 26.0, .008),
            SkinPoint(BodyPart.Trunk, .4875, 50.0, .008), SkinPoint(BodyPart.Blade, .036, 50.0, -.014),
        )
        val BLADE_RIM = SkinPoint(BodyPart.Blade, .034, 96.0, -.016)

        /** How far along the limb, and how far above it. */
        val WRIST_STRAP = arrayOf(
            .85 to -.003, .875 to .0008, .9 to .003, .94 to .0036, .965 to .0032, .985 to .0024, 1.005 to .001, 1.025 to -.002,
        )
        val ANKLE_STRAP = arrayOf(.89 to -.003, .905 to .0012, .925 to .0036, .955 to .0045, .985 to .004, 1.01 to .003, 1.04 to .001)

        /** Metres in front of the ankle, half width, top, bottom and shift outward. */
        val FOOT = arrayOf(
            doubleArrayOf(-.0725, .0005, -.0585, -.0595, 0.0), doubleArrayOf(-.071, .012, -.05, -.068, 0.0),
            doubleArrayOf(-.066, .024, -.03, -.08, 0.0),
            doubleArrayOf(-.05, .031, -.004, -.085, 0.0), doubleArrayOf(-.025, .034, .016, -.085, 0.0),
            doubleArrayOf(.005, .035, .024, -.083, .001), doubleArrayOf(.035, .036, .006, -.08, .003),
            doubleArrayOf(.065, .039, -.018, -.08, .004), doubleArrayOf(.095, .044, -.038, -.083, .003),
            doubleArrayOf(.125, .047, -.052, -.085, .002), doubleArrayOf(.15, .045, -.06, -.085, .001),
            doubleArrayOf(.163, .038, -.066, -.084, 0.0), doubleArrayOf(.166, .001, -.0745, -.0755, 0.0),
        )

        /** Each toe: outward, radius, where it starts and where it ends. */
        val TOES = arrayOf(
            doubleArrayOf(-.032, .0135, .155, .2), doubleArrayOf(-.011, .0095, .16, .2), doubleArrayOf(.007, .009, .157, .193),
            doubleArrayOf(.023, .0085, .152, .183), doubleArrayOf(.037, .008, .146, .172),
        )
        val ANKLE_BONES = arrayOf(doubleArrayOf(1.0, -.01), doubleArrayOf(-1.0, -.002))
    }
}
