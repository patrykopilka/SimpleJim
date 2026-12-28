package com.simplejim.tracker.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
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

/**
 * Collects triangles. Each corner is a point, the way its surface faces, and a [Material]. Use one again for the next
 * picture: which corners make a triangle hardly ever changes, and then nothing of that is written again.
 */
internal class MeshBuilder {
    var corners = FloatArray(60_000)
        private set

    /** The three corners of every triangle. */
    var order = IntArray(60_000)
        private set

    /** Numbers used in [corners], and places used in [order]. */
    var size = 0
        private set
    var count = 0
        private set

    /** Goes up whenever [order] changes, and then its first [written] places are new. */
    var version = 0
        private set
    var written = 0
        private set

    /** For every piece of [order] what it was written for: its first corner and two numbers for its size. */
    private var notes = IntArray(900)
    private var known = 0
    private var piece = 0
    private var fresh = false
    private val dots = RingPoints()

    fun clear() {
        size = 0
        count = 0
        piece = 0
    }

    /** Call this when everything is there. */
    fun finish() {
        if (!fresh) return
        known = piece
        written = count
        fresh = false
    }

    /** Starts a new skin of rings with [around] points each. Finish it before the next one. */
    fun skin(around: Int) = dots.apply { start(around) }

    private fun need(points: Int, places: Int) {
        if (size + points * CORNER > corners.size) corners = corners.copyOf(max(corners.size * 2, size + points * CORNER))
        if (count + places > order.size) order = order.copyOf(max(order.size * 2, count + places))
    }

    /** Whether the triangles of the next piece are still there from the last picture. */
    private fun kept(first: Int, a: Int, b: Int): Boolean {
        val i = piece++ * 3
        if (!fresh && piece <= known && notes[i] == first && notes[i + 1] == a && notes[i + 2] == b) return true
        if (!fresh) {
            fresh = true
            version++
        }
        if (i + 3 > notes.size) notes = notes.copyOf(notes.size * 2)
        notes[i] = first
        notes[i + 1] = a
        notes[i + 2] = b
        return false
    }

    private fun put(x: Double, y: Double, z: Double, nx: Double, ny: Double, nz: Double, color: Float) {
        corners[size] = x.toFloat()
        corners[size + 1] = y.toFloat()
        corners[size + 2] = z.toFloat()
        corners[size + 3] = nx.toFloat()
        corners[size + 4] = ny.toFloat()
        corners[size + 5] = nz.toFloat()
        corners[size + 6] = color
        size += CORNER
    }

    /** Joins [rows] rings of [around] points each, already written from corner [first] on, into a closed skin. */
    private fun join(first: Int, rows: Int, around: Int) {
        if (kept(first, rows, around)) {
            count += (rows - 1) * around * 6
            return
        }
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

    /**
     * Rings of points with smooth normals. [g] holds x, y and z of every point. [thin] is for tendons that go under the
     * skin in a small picture. [paint] gives a material for each point instead of one for all.
     */
    fun rings(
        g: DoubleArray, rows: Int, around: Int, material: Material, thin: Boolean = false,
        paint: ((row: Int, place: Int) -> Material)? = null,
    ) {
        val color = material.ordinal + if (thin) THIN else 0f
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
                put(g[o], g[o + 1], g[o + 2], x / l, y / l, z / l, if (paint == null) color else paint(i, j).ordinal.toFloat())
            }
        }
        join(first, rows, around)
    }

    /** A ready-made shape with its own normals, moved to [at] and turned as a whole. */
    fun stamp(shape: ReadyShape, at: Vec, x: Vec, y: Vec, z: Vec, material: Material) {
        need(shape.rows * shape.around, shape.rows * shape.around * 6)
        val first = size / CORNER
        val color = material.ordinal.toFloat()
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
                d * x.x + e * y.x + f * z.x, d * x.y + e * y.y + f * z.y, d * x.z + e * y.z + f * z.z, color,
            )
        }
        join(first, shape.rows, shape.around)
    }

    /** A part made once. Every point goes with the place [a], and those with a weight that far with [b]. */
    fun model(part: ReadyPart, a: Axes, b: Axes? = null) {
        val g = part.data
        need(g.size / ReadyPart.CORNER, part.order.size)
        val first = size / CORNER
        var last = -1f
        var at = a
        // A stretched part turns its surfaces by other directions than its points, or its light would be wrong.
        val still = if (b == null) a.facing() else null
        for (i in g.indices step ReadyPart.CORNER) {
            val weight = if (b == null) 0f else g[i + 7]
            if (weight != last) {
                at = if (weight == 0f) a else a.mix(b!!, weight.toDouble())
                last = weight
            }
            val x = g[i].toDouble()
            val y = g[i + 1].toDouble()
            val z = g[i + 2].toDouble()
            val nx = g[i + 3].toDouble()
            val ny = g[i + 4].toDouble()
            val nz = g[i + 5].toDouble()
            val turn = still ?: at
            var fx = turn.x.x * nx + turn.y.x * ny + turn.z.x * nz
            var fy = turn.x.y * nx + turn.y.y * ny + turn.z.y * nz
            var fz = turn.x.z * nx + turn.y.z * ny + turn.z.z * nz
            if (still != null) {
                val l = sqrt(fx * fx + fy * fy + fz * fz).let { if (it == 0.0) 1.0 else it }
                fx /= l
                fy /= l
                fz /= l
            }
            put(
                at.origin.x + at.x.x * x + at.y.x * y + at.z.x * z, at.origin.y + at.x.y * x + at.y.y * y + at.z.y * z,
                at.origin.z + at.x.z * x + at.y.z * y + at.z.z * z,
                fx, fy, fz, g[i + 6],
            )
        }
        val places = part.order
        if (!kept(first, g.size, -places.size)) for (i in places.indices) order[count + i] = places[i] + first
        count += places.size
    }

    /** Everything written since the corners had [fromSize] numbers and the triangles [fromCount], as a mirror picture. */
    fun twin(fromSize: Int, fromCount: Int) {
        val numbers = size - fromSize
        val places = count - fromCount
        val shift = numbers / CORNER
        need(shift, places)
        val first = size / CORNER
        corners.copyInto(corners, size, fromSize, size)
        for (i in size until size + numbers step CORNER) {
            corners[i + 2] = -corners[i + 2]
            corners[i + 5] = -corners[i + 5]
        }
        size += numbers
        if (!kept(first, numbers, -places)) for (i in 0 until places) order[count + i] = order[fromCount + i] + shift
        count += places
    }

    /** A rod with round ends, which can have different sizes. */
    fun pill(a: Vec, b: Vec, ra: Double, rb: Double, material: Material, around: Int = 12, cap: Int = 4) {
        val d = b - a
        val length = d.length()
        val axis = if (length > 1e-6) d * (1 / length) else Vec(0.0, 1.0, 0.0)
        val x = across(axis)
        val y = axis cross x
        val circle = circle(around)
        val color = material.ordinal.toFloat()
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
                put(p.x + nx * big, p.y + ny * big, p.z + nz * big, nx, ny, nz, color)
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
                    ox * nr + axis.x * na, oy * nr + axis.y * na, oz * nr + axis.z * na, b.material.ordinal.toFloat(),
                )
            }
            join(first, 2, around)
        }
    }

    /** A box with cut edges and corners. */
    fun box(center: Vec, axes: List<Vec>, size: Vec, material: Material, cut: Double = min(.018, min(size.x, min(size.y, size.z)) * .3)) {
        val half = doubleArrayOf(size.x / 2, size.y / 2, size.z / 2)
        val color = material.ordinal.toFloat()
        need(BOX, BOX)
        val old = kept(this.size / CORNER, BOX, 0)
        fun corner(p: Vec, n: Vec) {
            if (!old) order[count] = this.size / CORNER
            count++
            put(p.x, p.y, p.z, n.x, n.y, n.z, color)
        }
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
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) corner(face[i], n)
            for (g in SIGNS) {
                val side = axes[b] * g
                val p1 = point(g * wide, -high, 0.0)
                val p2 = point(g * wide, high, 0.0)
                val q1 = point(g * (wide + cut), -high, cut)
                val q2 = point(g * (wide + cut), high, cut)
                corner(p1, n)
                corner(q1, side)
                corner(q2, side)
                corner(p1, n)
                corner(q2, side)
                corner(p2, n)
            }
            for (x in SIGNS) for (y in SIGNS) {
                corner(point(x * wide, y * high, 0.0), n)
                corner(point(x * wide + x * cut, y * high, cut), axes[b] * x)
                corner(point(x * wide, y * high + y * cut, cut), axes[d] * y)
            }
        }
    }

    companion object {
        /** Numbers for each corner. */
        const val CORNER = 7

        /** Corners of a box. */
        private const val BOX = 180

        /** Added to the colour of a thin tendon. The graphics chip hides those under the skin in a small picture. */
        private const val THIN = .25f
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

/** Collects the points of a closed skin, ring after ring. */
internal class RingPoints {
    private var points = DoubleArray(9_000)
    private var size = 0
    var around = 0
        private set
    var circle = DoubleArray(0)
        private set

    fun start(around: Int) {
        this.around = around
        circle = MeshBuilder.circle(around)
        size = 0
    }

    fun add(p: Vec) {
        if (size + 3 > points.size) points = points.copyOf(points.size * 2)
        points[size++] = p.x
        points[size++] = p.y
        points[size++] = p.z
    }

    inline fun ring(at: (cos: Double, sin: Double) -> Vec) {
        for (j in 0 until around) add(at(circle[j * 2], circle[j * 2 + 1]))
    }

    fun addTo(mesh: MeshBuilder, material: Material, thin: Boolean = false, paint: ((row: Int, place: Int) -> Material)? = null) =
        mesh.rings(points, size / around / 3, around, material, thin, paint)
}

/** A place with three directions. */
internal class Axes(val origin: Vec, val x: Vec, val y: Vec, val z: Vec) {
    fun mix(o: Axes, t: Double) = Axes(origin.mix(o.origin, t), x.mix(o.x, t), y.mix(o.y, t), z.mix(o.z, t))

    /** The directions that keep the ways a surface faces at right angles to it when this place stretches or mirrors it. */
    fun facing(): Axes {
        val side = sign(x dot (y cross z))
        return Axes(origin, (y cross z) * side, (z cross x) * side, (x cross y) * side)
    }
}

/** A part made once: x, y, z, normal, colour and weight of each corner, and the corners of each triangle. */
internal class ReadyPart(val data: FloatArray, val order: IntArray) {
    companion object {
        const val CORNER = 8

        /** [weight] says for each point how far it goes with the second place. */
        fun of(weight: (Vec) -> Double, build: MeshBuilder.() -> Unit): ReadyPart {
            val mesh = MeshBuilder().apply(build)
            val from = mesh.corners
            val data = FloatArray(mesh.size / MeshBuilder.CORNER * CORNER)
            for (n in 0 until mesh.size / MeshBuilder.CORNER) {
                val i = n * MeshBuilder.CORNER
                from.copyInto(data, n * CORNER, i, i + MeshBuilder.CORNER)
                data[n * CORNER + 7] = weight(Vec(from[i].toDouble(), from[i + 1].toDouble(), from[i + 2].toDouble())).toFloat()
            }
            return ReadyPart(data, mesh.order.copyOf(mesh.count))
        }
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
internal fun MeshBuilder.add(lifter: Lifter) {
    LifterMesh(this, lifter).build()
    finish()
}

private class LifterMesh(private val mesh: MeshBuilder, private val lifter: Lifter) {
    private val body = lifter.body
    private val motion = lifter.motion
    private val gear = lifter.gear

    fun build() {
        val (right, left) = lifter.sides
        loft(right, BodyPart.Trunk, -.075, .548, 34, 28)
        loft(right, BodyPart.Neck, -.1, 1.1, 8, 24)
        mesh.stamp(HEAD, lifter.headCenter, SIDEWAYS, lifter.headUp, lifter.headFront, Material.Body)
        for (z in SIGNS) mesh.stamp(EAR, lifter.headCenter, SIDEWAYS * z, lifter.headUp, lifter.headFront, Material.Body)
        val size = mesh.size
        val count = mesh.count
        val grip = grip(right.joints)
        limbs(right, grip)
        // Most lifts do the same on both sides, and then the left one is a mirror picture.
        val other = grip(left.joints)
        if (lifter.twins && grip == other) mesh.twin(size, count) else limbs(left, other)
        equipment()
    }

    private fun loft(
        side: LifterSide, part: BodyPart, from: Double, to: Double, rows: Int, around: Int, material: Material = Material.Base,
    ) {
        val out = mesh.skin(around)
        for (i in 0..rows) {
            val u = i / rows.toDouble()
            // More rows at the bottom of the trunk, which is round.
            out.ring(side, part, from + (to - from) * if (part == BodyPart.Trunk) 1.06 * u * u / (u + .06) else u)
        }
        out.addTo(mesh, material)
    }

    /** A ring [high] metres above the plain body. */
    private fun RingPoints.ring(side: LifterSide, part: BodyPart, t: Double, high: Double = 0.0) {
        val girth = part.shape.at(t)
        val section = side.section(part, t)
        ring { c, s -> section.at(girth.outward + s * (girth.wide + high), girth.forward + c * (girth.deep * section.depth + high)) }
    }

    private fun limbs(side: LifterSide, grip: Double) {
        val o = side.joints
        loft(side, BodyPart.Thigh, -.05, .95, 14, 24)
        loft(side, BodyPart.Shin, .03, .78, 12, 22)
        loft(side, BodyPart.Shin, .78, 1.0, 4, 22, Material.Body)
        arm(side)
        val low = side.section(BodyPart.Thigh, .92)
        mesh.pill(low.center.plus(low.front, .004), o.knee.plus(o.kneeFront, .002), .047, .048, Material.Base, 20, 7)
        mesh.pill(
            o.shoulder.plus(body.chest.up, -.002),
            body.at(.486).mix(o.shoulder, .3).plus(body.chest.forward, -.026).plus(body.chest.up, -.026),
            .036 * BALL, .02 * BALL, Material.Base, 18, 5,
        )
        kneecap(side)
        collarbone(side)
        ankle(side)
        mesh.foot(side)
        mesh.hand(side, grip)
    }

    /**
     * The plain arm is one skin from the dome of the shoulder round the elbow to the wrist. In the bend it leaves room
     * for the muscles on it.
     */
    private fun arm(side: LifterSide) {
        val out = mesh.skin(ARM_AROUND)
        fun ring(part: BodyPart, t: Double, size: Double = 1.0, high: Double = 0.0, shift: Vec? = null) {
            val girth = part.shape.at(t)
            val section = side.section(part, t)
            val fold = side.fold(part)
            val k = if (part == BodyPart.Arm) size * (1 - .13 * step((.3 - t) / .25)) else size
            out.ring { c, s ->
                var p = section.at(girth.outward + s * (girth.wide + high) * k, girth.forward + c * (girth.deep + high) * k)
                if (fold != null) p = fold.press(p, .003 + .009 * step(((p - fold.at).length() - .036) / .04))
                if (shift == null) p else p + shift
            }
        }
        for (k in DOME) ring(BodyPart.Arm, 0.0, k, shift = side.arm.axis * (-.033 * BALL * sqrt(1 - k * k)))
        for (i in 0 until 12) ring(BodyPart.Arm, i / 12.0)
        for (t in ELBOW) ring(BodyPart.Elbow, t, high = -.008 * t * (1 - t))
        for (i in 1..12) ring(BodyPart.Forearm, i / 12.0)
        // Round the point of the elbow, where no muscle covers it, the skin is the pale sheet over the bones.
        out.addTo(mesh, Material.Base) { row, place ->
            if (row in 13..23 && out.circle[place * 2] < .45) Material.Tendon else Material.Base
        }
        // The point of the elbow: the end of the ulna, which belongs to the forearm, and its ridge under the skin.
        fun tip(t: Double, y: Double, x: Double) = side.section(BodyPart.Ulna, t).let { it.center.plus(it.front, y).plus(it.out, x) }
        mesh.limb(
            side.section(BodyPart.Ulna, 0.0).out,
            Stop(tip(-.13, -.004, 0.0), .002, .002), Stop(tip(-.1, -.015, 0.0), .0092, .0082),
            Stop(tip(-.05, -.0245, 0.0), .0122, .0108), Stop(tip(.02, -.0275, 0.0), .013, .012),
            Stop(tip(.1, -.0262, -.003), .0095, .01), Stop(tip(.27, -.0262, -.009), .006, .007),
            material = Material.Tendon, steps = 2,
        )
        // The strap of the wrist, which holds the tendons down.
        val strap = mesh.skin(28)
        for ((t, high) in WRIST_STRAP) strap.ring(side, BodyPart.Forearm, t, high)
        strap.addTo(mesh, Material.Body)
    }

    private fun kneecap(side: LifterSide) {
        val knee = side.section(BodyPart.Knee, 0.0)
        val up = (side.section(BodyPart.Knee, .01).center - knee.center).unit()
        val out = mesh.skin(18)
        for (r in KNEECAP) out.ring { c, s ->
            val y = r * if (c > 0) .025 * c else .031 * c
            val x = r * .028 * s * if (c < 0) 1 + .3 * c else 1.0
            knee.center.plus(knee.out, x).plus(up, y).plus(knee.front, .042 + .019 * sqrt(1 - r * r * r))
        }
        out.addTo(mesh, Material.Tendon)
    }

    /**
     * One smooth S from the breastbone to the tip of the shoulder, thicker at its inner end, and behind it the rim of the
     * shoulder blade.
     */
    private fun collarbone(side: LifterSide) {
        val p = COLLARBONE.map(side::skin)
        val steps = 12
        val line = List(steps + 1) {
            val x = it / steps.toDouble() * 3
            val k = min(2, x.toInt())
            curve(p[max(0, k - 1)], p[k], p[k + 1], p[min(3, k + 2)], x - k)
        }
        fun thick(i: Int) = .0062 + .0022 * (1 - step(i / 3.0)) + .0028 * step((i - 7) / 4.0)
        for (i in 0 until steps) mesh.pill(line[i], line[i + 1], thick(i), thick(i + 1), Material.Body, 12, 3)
        mesh.pill(p[3], side.skin(BLADE_RIM), .0095, .0085, Material.Body, 16, 5)
    }

    /**
     * The strap of the ankle, under which the tendons of the shin and the calf run into the foot, with the knuckle of
     * bone on either side. The outer one sits lower and further back. At the back the strap fills the hollow between the
     * shin and the Achilles tendon, which runs straight to the heel.
     */
    private fun ankle(side: LifterSide) {
        val shin = side.shin
        val end = shin.at(1.0)
        val girth = BodyPart.Shin.shape.at(1.0)
        val heel = side.skin(ACHILLES) - end.center
        val down = max(.02, (heel dot shin.axis) / shin.length)
        val away = max(0.0, girth.forward - girth.deep - (heel dot end.front) - .0055)
        val leave = 1 - .1 * side.tiptoe
        fun knob(a: Double, middle: Double, wide: Double, t: Double, low: Double, tall: Double, high: Double) =
            high * exp(-((a - middle) / wide).pow(2) - ((t - low) / tall).pow(2))
        val out = mesh.skin(28)
        for ((t, high) in ANKLE_STRAP) {
            val size = BodyPart.Shin.shape.at(t)
            val section = shin.at(t)
            // It stays a little below the tendon, hence the 1.8.
            val fill = .0035 * step((t - .92) / .07) + away * part((t - leave) / (1 + down - leave)).pow(1.8)
            out.ring { c, s ->
                val a = atan2(s, c) / DEGREES
                val bone = if (a > 0) knob(a, 96.0, 25.0, t, 1.02, .03, .0082) else knob(a, -84.0, 28.0, t, 1.0, .032, .0072)
                val k = high + bone + fill * exp(-((180 - abs(a)) / 24).pow(2))
                section.at(size.outward + s * (size.wide + k), size.forward + c * (size.deep + k))
            }
        }
        out.addTo(mesh, Material.Body)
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
        for (placed in lifter.machines) machine(placed)
        if (motion.barbell) barbell()
        for (part in gear) {
            val material = when (part.color) {
                GearColor.Pad -> Material.Pad
                GearColor.Steel -> Material.Steel
                GearColor.Plate -> Material.Plate
                GearColor.Frame -> Material.Frame
            }
            when (part) {
                is Rod -> rod(part, material)
                is Disc -> disc(part, material)
                is Box -> if (part.skin == null) mesh.box(lower(part.center), part.axes, part.size, material)
                    else cushion(part, part.skin)
            }
        }
        if (motion.pullBar) {
            val bar = Vec(body.pose[Joint.BarX], body.pose[Joint.BarY], 0.0)
            mesh.pill(bar.plus(SIDEWAYS, -.72), bar.plus(SIDEWAYS, .72), .017, .017, Material.Steel, 16, 3)
            for (z in doubleArrayOf(.72, -.72)) {
                mesh.pill(bar + Vec(0.0, 0.0, z), bar + Vec(0.0, .6, z), .024, .024, Material.Frame, 16, 3)
            }
        }
        if (motion.bench && motion.machines.isEmpty()) {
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

    private fun machine(placed: PlacedMachine) {
        val a = placed.axes
        val home = placed.machine.cushion
        // The model of a loose cushion lies flat, so here it goes back to its place on the machine.
        val at = if (home == null) a else {
            val c = cos(home.lean * DEGREES)
            val s = sin(home.lean * DEGREES)
            Axes(
                a.origin.plus(a.x, home.x).plus(a.y, home.y).plus(a.z, home.z), (a.x * c).plus(a.y, s), (a.x * -s).plus(a.y, c), a.z,
            )
        }
        mesh.model(placed.machine.part, Axes(lower(at.origin), at.x, at.y, at.z))
    }

    /** The cushion of a machine in place of a box: the thinnest side of the box is its depth, and it looks up. */
    private fun cushion(box: Box, model: Machine) {
        val home = checkNotNull(model.cushion) { "${model.name} is not a cushion" }
        val flat = box.size.x >= box.size.y
        val deep = if (flat) box.axes[1] else box.axes[0]
        val up = if (deep.y < 0) deep * -1.0 else deep
        val along = up cross box.axes[2]
        mesh.model(
            model.part,
            Axes(
                lower(box.center), along * ((if (flat) box.size.x else box.size.y) / home.length),
                up * ((if (flat) box.size.y else box.size.x) / home.thick), box.axes[2] * (box.size.z / home.wide),
            ),
        )
    }

    private fun rod(rod: Rod, material: Material) {
        val d = rod.b - rod.a
        val r = rod.radius
        if (rod.color == GearColor.Pad && r > .03) {
            // A rolled cushion with rounded edges.
            val axis = d.unit()
            val l = d.length() + r
            val e = r * .25
            fun edge(along: Double, radius: Double) = MeshBuilder.Edge(along, radius, material)
            mesh.turned(
                lower(rod.a).plus(axis, -r / 2), axis,
                listOf(
                    edge(.004, .0005), edge(.004, r * .3), edge(0.0, r * .4), edge(0.0, r - e * 1.3), edge(e * .3, r - e * .3),
                    edge(e, r), edge(l - e, r), edge(l - e * .3, r - e * .3), edge(l, r - e * 1.3), edge(l, r * .4),
                    edge(l - .004, r * .3), edge(l - .004, .0005),
                ),
                28,
            )
        } else if (rod.color == GearColor.Frame && r > .0155 && !rod.held) {
            // Frames are square steel tube, like those of the machines. Bars, handles and cables are round.
            val x = d.unit()
            val z = (if (abs(x.z) > .8) x cross Vec(0.0, 1.0, 0.0) else SIDEWAYS.plus(x, -x.z)).unit()
            val w = r * 1.9
            mesh.box(lower(rod.a.mix(rod.b, .5)), listOf(x, z cross x, z), Vec(d.length() + w * .9, w, w), material)
        } else {
            val thick = r > .03
            mesh.pill(lower(rod.a), lower(rod.b), r, r, material, if (thick) 24 else if (r > .012) 14 else 8, if (thick) 5 else 3)
        }
    }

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
        const val ARM_AROUND = 20
        val DOME = doubleArrayOf(.02, .5, .87)
        val KNEECAP = doubleArrayOf(1.0, .95, .82, .6, .32, .001)
        val ZIGZAG = doubleArrayOf(0.0, -1.0, .4, -.6, 0.0, 0.0)
        val ELBOW = doubleArrayOf(0.0, .17, .34, .5, .66, .83, 1.0)
        val COLLARBONE = listOf(
            SkinPoint(BodyPart.Trunk, .486, 6.0, .003), SkinPoint(BodyPart.Trunk, .489, 26.0, .008),
            SkinPoint(BodyPart.Trunk, .492, 54.0, .007), SkinPoint(BodyPart.Blade, .046 * BALL, 52.0, -.004),
        )
        val BLADE_RIM = SkinPoint(BodyPart.Blade, .036 * BALL, 116.0, -.016)

        /** Where the tendon of the calf ends. */
        val ACHILLES = SkinPoint(BodyPart.Heel, .036, 180.0, 0.0)

        /** How far along the limb, and how far above it. */
        val WRIST_STRAP = arrayOf(
            .85 to -.003, .875 to .0008, .9 to .003, .94 to .0036, .965 to .0032, .985 to .0024, 1.005 to .001, 1.025 to -.002,
        )
        val ANKLE_STRAP = arrayOf(
            .885 to -.004, .9 to .0008, .92 to .003, .945 to .0036, .97 to .0034, .995 to .003, 1.015 to .002, 1.035 to .0008,
            1.055 to -.0014, 1.08 to -.012,
        )
    }
}
