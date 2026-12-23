package com.simplejim.tracker.motion

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAU = PI * 2
private val OUT = Vec(0.0, 0.0, 1.0)
private val UP = Vec(0.0, 1.0, 0.0)

/** Points on screen, in pixels. */
private class Line(size: Int = 32) {
    var x = DoubleArray(size)
    var y = DoubleArray(size)
    var size = 0

    fun add(px: Double, py: Double) {
        if (size == x.size) {
            x = x.copyOf(size * 2)
            y = y.copyOf(size * 2)
        }
        x[size] = px
        y[size++] = py
    }
}

private fun Path.move(x: Double, y: Double) = moveTo(x.toFloat(), y.toFloat())
private fun Path.line(x: Double, y: Double) = lineTo(x.toFloat(), y.toFloat())
private fun Path.curve(x1: Double, y1: Double, x2: Double, y2: Double) =
    quadraticBezierTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat())

private fun Path.polygon(l: Line): Path {
    for (i in 0 until l.size) if (i == 0) move(l.x[0], l.y[0]) else line(l.x[i], l.y[i])
    close()
    return this
}

/** A soft curve that uses the points as guides. */
private fun Path.smooth(l: Line, closed: Boolean = false): Path {
    val n = l.size
    fun midX(a: Int, b: Int) = (l.x[a] + l.x[b]) / 2
    fun midY(a: Int, b: Int) = (l.y[a] + l.y[b]) / 2
    if (closed) {
        move(midX(n - 1, 0), midY(n - 1, 0))
        for (i in 0 until n) curve(l.x[i], l.y[i], midX(i, (i + 1) % n), midY(i, (i + 1) % n))
        close()
    } else {
        move(l.x[0], l.y[0])
        if (n == 2) line(l.x[1], l.y[1])
        for (i in 1 until n - 1) {
            if (i == n - 2) curve(l.x[i], l.y[i], l.x[n - 1], l.y[n - 1])
            else curve(l.x[i], l.y[i], midX(i, i + 1), midY(i, i + 1))
        }
    }
    return this
}

/** The ellipse with these two half axes, given as screen directions. */
private fun Path.ellipse(cx: Double, cy: Double, ax: Double, ay: Double, bx: Double, by: Double): Path {
    val c = .5522847498
    move(cx + ax, cy + ay)
    var px = ax; var py = ay; var qx = bx; var qy = by
    repeat(4) {
        cubicTo(
            (cx + px + qx * c).toFloat(), (cy + py + qy * c).toFloat(),
            (cx + qx + px * c).toFloat(), (cy + qy + py * c).toFloat(),
            (cx + qx).toFloat(), (cy + qy).toFloat(),
        )
        val nx = -px; val ny = -py
        px = qx; py = qy; qx = nx; qy = ny
    }
    close()
    return this
}

/** Finds the outline round two sets of points, each already in order from left to right. */
private class Hull {
    private var x = DoubleArray(128)
    private var y = DoubleArray(128)
    private val stack = IntArray(256)

    fun sort(l: Line) {
        for (i in 1 until l.size) {
            val px = l.x[i]
            val py = l.y[i]
            var j = i - 1
            while (j >= 0 && (l.x[j] > px || l.x[j] == px && l.y[j] > py)) {
                l.x[j + 1] = l.x[j]
                l.y[j + 1] = l.y[j]
                j--
            }
            l.x[j + 1] = px
            l.y[j + 1] = py
        }
    }

    fun wrap(path: Path, a: Line, b: Line) {
        val n = a.size + b.size
        var i = 0
        var j = 0
        for (k in 0 until n) {
            val first = j == b.size || i < a.size && (a.x[i] < b.x[j] || a.x[i] == b.x[j] && a.y[i] <= b.y[j])
            x[k] = if (first) a.x[i] else b.x[j]
            y[k] = if (first) a.y[i++] else b.y[j++]
        }
        var top = half(0, n) { it }
        top = half(top, n) { n - 1 - it }
        for (k in 0 until top) stack[k].let { if (k == 0) path.move(x[it], y[it]) else path.line(x[it], y[it]) }
        if (top > 0) path.close()
    }

    private inline fun half(start: Int, n: Int, order: (Int) -> Int): Int {
        var top = start
        for (k in 0 until n) {
            val p = order(k)
            while (top - start > 1) {
                val a = stack[top - 2]
                val b = stack[top - 1]
                if ((x[b] - x[a]) * (y[p] - y[a]) - (y[b] - y[a]) * (x[p] - x[a]) > 0) break
                top--
            }
            stack[top++] = p
        }
        return top - 1
    }
}

/** A ball used to decide what is in front: its place on screen, depth, size, and how far it reaches to the viewer. */
private class Spot(val x: Double, val y: Double, val z: Double, val r: Double, val deep: Double, val flat: Boolean = false)

private enum class Kind { Torso, Head, Leg, Arm, Fore, Hand, Bar, Plate, Gear, Grip, Ride, Bench }

/** Pieces that take their place from another piece instead of from their own depth. */
private enum class Beside { OverTorso, OverLeg, UnderArm }

private class Layer(val kind: Kind, val side: Int, val spots: List<Spot>, val beside: Beside?, val paint: () -> Unit)

private class Camera(val toViewer: Vec, val right: Vec, val up: Vec) {
    fun turned(by: (Vec) -> Vec) = Camera(by(toViewer), by(right), by(up))

    companion object {
        fun of(turn: Double, height: Double): Camera {
            val a = turn * DEGREES
            val e = height * DEGREES
            val c = Vec(sin(a) * cos(e), sin(e), cos(a) * cos(e))
            val r = Vec(cos(a), 0.0, -sin(a))
            return Camera(c, r, c cross r)
        }
    }
}

/**
 * Draws one exercise as flat shapes: a one-colour body, faint lines for its anatomy, and the worked muscles on top.
 * Keeps the drawing order it has worked out, so use one renderer per exercise, from one thread at a time.
 */
internal class MotionRenderer(private val motion: Motion) {
    private val barPath by lazy { motion.barPath() }
    private val orders = HashMap<Long, IntArray>()
    private val hull = Hull()
    private val fillPaint = Paint()
    private val strokePaint = Paint().apply { style = PaintingStyle.Stroke; strokeJoin = StrokeJoin.Round }

    /** [turn] and [height] are the viewing angle in degrees: 0 is the lifter's right side, 90 the front. */
    fun draw(
        canvas: Canvas, width: Int, height: Int, seconds: Double, colors: MotionColors,
        turn: Double = motion.turn, cameraHeight: Double = motion.height,
    ) {
        val frame = Picture(canvas, width, height, seconds, colors, turn, cameraHeight)
        val main = frame.layers.filter { it.beside == null }
        val order = order(width, height, seconds, colors, turn, cameraHeight).mapTo(ArrayList()) { main[it] }
        for (layer in frame.layers) {
            if (layer.beside == null) continue
            val torso = order.indexOfFirst { it.kind == Kind.Torso && it.beside == null }
            fun at(kind: Kind) = order.indexOfFirst { it.kind == kind && it.side == layer.side && it.beside == null }
            val place = when (layer.beside) {
                Beside.UnderArm -> min(torso, at(Kind.Arm))
                Beside.OverTorso -> 1 + torso
                Beside.OverLeg -> 1 + max(torso, at(Kind.Leg))
            }
            order.add(place, layer)
        }
        for (layer in order) layer.paint()
    }

    // ---- What is in front of what. Wherever two parts overlap on screen at any point of the rep their depths are
    // compared, and the parts are then drawn back to front in that one order. The order is settled once for the whole
    // rep, so nothing can swap places halfway through a movement.

    private fun rollerSide(seconds: Double, camera: Camera) =
        (Body(motion, motion.sample(seconds).first).p.x dot camera.toViewer) * motion.swing > 0

    /** Lifts with very different stages start a new order part way through. Returns its number, start and length. */
    private fun stage(seconds: Double): Triple<Int, Double, Double> {
        val total = motion.duration
        if (motion.phases.isEmpty()) return Triple(0, 0.0, total)
        val starts = motion.steps.runningFold(0.0) { t, s -> t + s.move + s.hold }
        val cuts = motion.phases.map { starts[it.toInt()] + (it % 1) * motion.steps[it.toInt()].move }
        val now = ((seconds % total) + total) % total
        val k = (cuts.count { it <= now }.takeIf { it > 0 } ?: cuts.size) - 1
        return Triple(k, cuts[k], if (k == cuts.lastIndex) cuts[0] + total - cuts[k] else cuts[k + 1] - cuts[k])
    }

    private fun order(
        width: Int, height: Int, seconds: Double, colors: MotionColors, turn: Double, cameraHeight: Double,
    ): IntArray {
        val (cut, start, length) = stage(seconds)
        val swings = motion.swing != 0
        val camera = Camera.of(turn, cameraHeight)
        val side = swings && rollerSide(seconds, camera)
        val part = if (swings) (if (side) 1 else 0) else cut
        val turnStep = Math.floorMod(floor(turn / 4 + .5).toInt(), 90)
        val key = part * 100_000L + turnStep * 100L + floor(cameraHeight / 4 + .5).toLong() + 50
        return orders.getOrPut(key) {
            val times = if (swings) 40 else 16
            var sum = DoubleArray(0)
            var names = emptyList<Layer>()
            for (t in 0 until times) {
                val at = start + (t + .5) / times * length
                if (swings && rollerSide(at, camera) != side) continue
                names = Picture(null, width, height, at, colors, turn, cameraHeight).layers.filter { it.beside == null }
                val n = names.size
                if (sum.isEmpty()) sum = DoubleArray(n * n)
                for (i in 0 until n) for (j in i + 1 until n) {
                    val a = names[i]
                    val b = names[j]
                    if (a.kind == Kind.Leg && b.kind == Kind.Ride) sum[i * n + j] = if (side) 9.0 else -9.0
                    else if (a.kind != Kind.Bar || b.kind != Kind.Bar) sum[i * n + j] += inFront(a, b, camera)
                }
            }
            // The bar is one straight line, so all of it lies on the same side of any one body part.
            val n = names.size
            val bars = names.indices.filter { names[it].kind == Kind.Bar }
            for (j in 0 until n) if (names[j].kind != Kind.Bar && names[j].kind != Kind.Hand) {
                fun get(i: Int) = if (i < j) sum[i * n + j] else -sum[j * n + i]
                var all = 0.0
                for (i in bars) all += get(i)
                for (i in bars) if (get(i) != 0.0) {
                    if (i < j) sum[i * n + j] = all else sum[j * n + i] = -all
                }
            }
            stack(names, sum)
        }
    }

    private fun stack(names: List<Layer>, sum: DoubleArray): IntArray {
        val n = names.size
        fun isGear(i: Int) = names[i].kind == Kind.Gear
        val load = DoubleArray(n)
        val left = BooleanArray(n) { true }
        for (i in 0 until n) for (j in i + 1 until n) {
            val v = sum[i * n + j]
            load[if (v > 0) j else i] += abs(v)
        }
        return IntArray(n) {
            var best = -1
            for (i in 0 until n) if (left[i]) {
                // When nothing else decides it, a machine goes behind the body.
                val tie = best >= 0 && abs(load[i] - load[best]) < 1e-9
                if (best < 0 || !tie && load[i] < load[best] || tie && isGear(i) && !isGear(best)) best = i
            }
            left[best] = false
            for (j in 0 until n) if (left[j]) {
                val v = if (best < j) sum[best * n + j] else -sum[j * n + best]
                if (v > 0) load[j] -= v
            }
            best
        }
    }

    /** Above zero when [b] is in front of [a]. */
    private fun inFront(a: Layer, b: Layer, camera: Camera): Double {
        // A hand always wraps its bar and sits on its own arm.
        if (a.kind == Kind.Hand && b.kind == Kind.Fore && a.side == b.side) return -9.0
        if (a.kind == Kind.Fore && b.kind == Kind.Hand && a.side == b.side) return 9.0
        val v = over(a.spots, b.spots, camera)
        fun held(kind: Kind) = kind == Kind.Bar || kind == Kind.Grip
        return when {
            a.kind == Kind.Hand && held(b.kind) -> if (v != 0.0) -9.0 else 0.0
            b.kind == Kind.Hand && held(a.kind) -> if (v != 0.0) 9.0 else 0.0
            else -> v
        }
    }

    private fun over(first: List<Spot>, second: List<Spot>, camera: Camera): Double {
        var sum = 0.0
        for (a in first) for (b in second) {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val reach = (a.r + b.r) * .95
            if (dx * dx + dy * dy > reach * reach) continue
            if (a.flat || b.flat) {
                if (a.flat && b.flat) {
                    sum += (b.z - a.z) * 9
                    continue
                }
                val face = if (a.flat) a else b
                val other = if (a.flat) b else a
                val gap = other.z - depthOn(face, other.x, other.y, camera)
                sum += (if (a.flat) 1 else -1) * other.r * gap.coerceIn(-.06, .06)
                continue
            }
            val d = hypot(dx, dy)
            val lo = max(-a.r, d - b.r)
            val hi = min(a.r, d + b.r)
            val m = (lo + hi) / 2
            val p = (d - m) / b.r
            val q = m / a.r
            val gap = b.z + b.deep * sqrt(max(0.0, 1 - p * p)) - a.z - a.deep * sqrt(max(0.0, 1 - q * q))
            sum += (hi - lo) * gap.coerceIn(-.06, .06)
        }
        return sum
    }

    /** Depth of a weight plate at one point of the screen. */
    private fun depthOn(a: Spot, x: Double, y: Double, camera: Camera): Double {
        if (abs(camera.right.x) < .12) return a.z
        val p = (x - a.x) / camera.right.x
        val q = (y - a.y - p * camera.up.x) / camera.up.y
        return if (p * p + q * q < a.r * a.r) a.z + p * camera.toViewer.x + q * camera.toViewer.y else a.z
    }

    // ---- One moment of the exercise. Without a canvas it only works out where everything is.

    private inner class Picture(
        private val canvas: Canvas?, private val width: Int, private val height: Int, seconds: Double,
        private val colors: MotionColors, turn: Double, cameraHeight: Double,
    ) {
        val layers = ArrayList<Layer>()
        private val pose = motion.sample(seconds).first
        private val body = Body(motion, pose)
        private val eye = Camera.of(turn, cameraHeight)

        // A body lying on its side is posed as if upright, then rolled over.
        private val rollCos = cos(motion.rollDegrees * DEGREES)
        private val rollSin = sin(motion.rollDegrees * DEGREES)
        private val cam = if (motion.rollDegrees == 0.0) eye else eye.turned(::rolled)
        private val centerY = motion.view.y - motion.rollHeight * eye.up.y
        private val k = min(width, height) / motion.view.z
        private val fine = k > 60
        private var hush = false
        private var alpha = 1f

        init {
            floor()
            torso()
            if (motion.barbell) barbell()
            for (part in body.equipment()) equipment(part)
            if (motion.pullBar) pullBar()
            if (motion.bench) bench()
        }

        private fun rolled(p: Vec) = if (motion.rollDegrees == 0.0) p
            else Vec(p.x, p.y * rollCos + p.z * rollSin, p.z * rollCos - p.y * rollSin)

        private fun inBody(p: Vec) = rolled(Vec(p.x, p.y - motion.rollHeight, p.z))
        private fun px(p: Vec) = width / 2.0 + ((p dot cam.right) - motion.view.x) * k
        private fun py(p: Vec) = height / 2.0 - ((p dot cam.up) - centerY) * k
        private fun depth(p: Vec) = p dot cam.toViewer

        private fun put(kind: Kind, side: Int, spots: List<Spot>, beside: Beside? = null, paint: () -> Unit) {
            layers += Layer(kind, side, spots, beside, paint)
        }

        private fun spot(c: Vec, r: Double, deep: Double = r, flat: Boolean = false) =
            Spot(c dot cam.right, c dot cam.up, c dot cam.toViewer, r, deep, flat)

        // ---- pens
        private fun fill(path: Path, color: Color) {
            fillPaint.color = color
            fillPaint.alpha = alpha
            canvas?.drawPath(path, fillPaint)
        }

        private fun stroke(path: Path, color: Color, thickness: Double, cap: StrokeCap) {
            strokePaint.color = color
            strokePaint.alpha = alpha
            strokePaint.strokeWidth = (k * thickness).toFloat()
            strokePaint.strokeCap = cap
            canvas?.drawPath(path, strokePaint)
        }

        /** The thin gap round a part. A wider copy underneath looks the same as an outline and is much faster to draw. */
        private fun gap(vararg blobs: Blob) = blobs.forEach { fill(it.halo, colors.gap) }
        private fun gap(path: Path) = stroke(path, colors.gap, GAP * 2, StrokeCap.Butt)
        private fun fill(blob: Blob, color: Color) = fill(blob.path, color)
        private fun ink(path: Path, color: Color = colors.line, thickness: Double = .006) =
            stroke(path, color, thickness, StrokeCap.Round)

        private fun line(a: Vec, b: Vec, radius: Double, color: Color, cap: StrokeCap = StrokeCap.Round) {
            strokePaint.color = color
            strokePaint.alpha = alpha
            strokePaint.strokeWidth = (radius * 2 * k).toFloat()
            strokePaint.strokeCap = cap
            canvas?.drawLine(Offset(px(a).toFloat(), py(a).toFloat()), Offset(px(b).toFloat(), py(b).toFloat()), strokePaint)
        }

        /** Leaves the gap out near a joint, so the limb grows out of the body. */
        private fun except(vararg joints: Pair<Vec, Double>, paint: () -> Unit) {
            val canvas = canvas ?: return
            val circles = Path()
            for ((c, r) in joints) {
                circles.addOval(Rect(Offset(px(c).toFloat(), py(c).toFloat()), (r * k).toFloat()))
            }
            canvas.save()
            canvas.clipPath(circles, ClipOp.Difference)
            paint()
            canvas.restore()
        }

        // ---- shapes
        /** A rounded shape that can also be made a little wider all round. */
        private inner class Blob(make: (Double) -> Path) {
            val path by lazy(LazyThreadSafetyMode.NONE) { make(0.0) }
            val halo by lazy(LazyThreadSafetyMode.NONE) { make(GAP) }
        }

        private fun egg(c: Vec, vararg axes: Vec) = Blob { extra -> ellipse(c, axes, extra * k) }

        private fun ellipse(c: Vec, axes: Array<out Vec>, extra: Double): Path {
            var a = 0.0
            var b = 0.0
            var d = 0.0
            for (axis in axes) {
                val x = (axis dot cam.right) * k
                val y = -(axis dot cam.up) * k
                a += x * x
                b += x * y
                d += y * y
            }
            val m = (a + d) / 2
            val z = hypot((a - d) / 2, b)
            val r1 = sqrt(m + z) + extra
            val r2 = sqrt(max(.01, m - z)) + extra
            val turn = atan2(2 * b, a - d) / 2
            return Path().ellipse(px(c), py(c), r1 * cos(turn), r1 * sin(turn), -r2 * sin(turn), r2 * cos(turn))
        }

        private fun ball(c: Vec, r: Double) = egg(c, Vec(r, 0.0, 0.0), Vec(0.0, r, 0.0), Vec(0.0, 0.0, r))

        /** Balls joined by straight sides, for small parts. */
        private fun limb(vararg balls: Pair<Vec, Double>) = Blob { extra ->
            val path = Path()
            var last: Line? = null
            for ((c, r) in balls) {
                val x = px(c)
                val y = py(c)
                val dots = Line(LIMB_DOTS)
                val size = (r + extra) * k
                for (i in 0 until LIMB_DOTS) dots.add(x + LIMB_COS[i] * size, y + LIMB_SIN[i] * size)
                hull.sort(dots)
                last?.let { hull.wrap(path, it, dots) }
                last = dots
            }
            path
        }

        private fun around(vararg points: Vec): Path {
            val l = Line()
            for (p in points) l.add(px(p), py(p))
            hull.sort(l)
            return Path().also { hull.wrap(it, l, NOTHING) }
        }

        private fun ring(c: Vec, axis: Vec, r: Double, count: Int = 44): Line {
            val a = (if (abs(axis.y) > .9) Vec(1.0, 0.0, 0.0) else UP).square(axis)
            val b = axis cross a
            val l = Line(count)
            for (i in 0 until count) {
                val p = c.plus(a, cos(i * TAU / count) * r).plus(b, sin(i * TAU / count) * r)
                l.add(px(p), py(p))
            }
            return l
        }

        private fun drum(a: Line, b: Line): Path {
            hull.sort(a)
            hull.sort(b)
            return Path().also { hull.wrap(it, a, b) }
        }

        private fun disc(line: Line) = Path().polygon(line)

        /** A body part as a tube. [frame] gives its centre, front and outward directions at any point along it. */
        private inner class Tube(private val rows: List<Row>, frame: (Double) -> Array<Vec>) {
            private val frames = rows.map { frame(it.t) }
            private val centers = rows.indices.map { i ->
                val (c, f, o) = frames[i]
                c.plus(f, rows[i].forward).plus(o, rows[i].outward)
            }

            // For each row: centre x, y, sideways x, y, front x, y, and how far each faces the viewer.
            private val screen by lazy(LazyThreadSafetyMode.NONE) {
                DoubleArray(rows.size * 8).also { s ->
                    rows.forEachIndexed { i, row ->
                        val (_, f, o) = frames[i]
                        s[i * 8] = px(centers[i])
                        s[i * 8 + 1] = py(centers[i])
                        s[i * 8 + 2] = (o dot cam.right) * row.width * k
                        s[i * 8 + 3] = -(o dot cam.up) * row.width * k
                        s[i * 8 + 4] = (f dot cam.right) * row.depth * k
                        s[i * 8 + 5] = -(f dot cam.up) * row.depth * k
                        s[i * 8 + 6] = (o dot cam.toViewer) / row.width
                        s[i * 8 + 7] = (f dot cam.toViewer) / row.depth
                    }
                }
            }

            val shape = Blob { extra ->
                val path = Path()
                var last: Line? = null
                for (i in rows.indices) {
                    val dots = Line(TUBE_DOTS)
                    val at = i * 8
                    val wide = 1 + extra / rows[i].width
                    val deep = 1 + extra / rows[i].depth
                    // The wider copy is also a little longer at both ends.
                    val end = if (i == 0) centers[0] - centers[1] else centers[i] - centers[i - 1]
                    val longer = end.unit() * if (i == 0 || i == rows.lastIndex) extra * k else 0.0
                    val cx = screen[at] + (longer dot cam.right)
                    val cy = screen[at + 1] - (longer dot cam.up)
                    for (j in 0 until TUBE_DOTS) {
                        val a = TUBE_SIN[j] * wide
                        val b = TUBE_COS[j] * deep
                        dots.add(
                            cx + screen[at + 2] * a + screen[at + 4] * b,
                            cy + screen[at + 3] * a + screen[at + 5] * b,
                        )
                    }
                    hull.sort(dots)
                    last?.let { hull.wrap(path, it, dots) }
                    last = dots
                }
                path
            }

            // Where the last point asked for lands on screen, and above zero if it faces the viewer.
            var x = 0.0
            var y = 0.0
            var facing = 0.0

            fun skin(t: Double, degrees: Double, mirror: Int) {
                var i = 0
                while (i < rows.size - 2 && rows[i + 1].t < t) i++
                val u = ((t - rows[i].t) / (rows[i + 1].t - rows[i].t)).coerceIn(0.0, 1.0)
                val out = sin(degrees * DEGREES) * mirror
                val front = cos(degrees * DEGREES)
                val a = i * 8
                fun at(n: Int) = screen[a + n] + (screen[a + 8 + n] - screen[a + n]) * u
                x = at(0) + at(2) * out + at(4) * front
                y = at(1) + at(3) * out + at(5) * front
                facing = at(6) * out + at(7) * front
            }

            /** Adds a line on the skin, hidden where it goes round the back. */
            fun mark(path: Path, edge: Edge, mirror: Int = 1) {
                val l = Line(EDGE_STEPS + 1)
                for (i in 0..EDGE_STEPS) {
                    skin(edge.along[i], edge.angle[i], mirror)
                    if (facing > 0) l.add(x, y)
                }
                if (l.size > 2) path.smooth(l)
            }

            fun spots(from: Double): List<Spot> {
                val out = ArrayList<Spot>()
                for (i in rows.indices step 2) {
                    val row = rows[i]
                    if (row.t < from) continue
                    val (_, f, o) = frames[i]
                    val r = hypot((o dot cam.right) * row.width, (f dot cam.right) * row.depth) +
                        hypot((o dot cam.up) * row.width, (f dot cam.up) * row.depth)
                    val deep = hypot((o dot cam.toViewer) * row.width, (f dot cam.toViewer) * row.depth)
                    out += spot(centers[i], if (r == 0.0) row.width else r, deep)
                }
                return out
            }
        }

        private fun bone(rows: List<Row>, a: Vec, b: Vec, front: Vec, side: Int): Tube {
            val axis = (b - a).unit()
            val f = front.square(axis)
            val o = (axis cross f) * side.toDouble()
            return Tube(rows) { arrayOf(a.mix(b, it), f, o) }
        }

        // ---- muscles
        private fun tint(muscle: Muscle): Array<Color>? = when {
            hush -> null
            muscle in motion.main -> colors.main
            muscle in motion.support -> colors.support
            else -> null
        }

        /** Colours one muscle: a darker edge, the belly, then dark and light fibres running along it. */
        private fun muscle(tube: Tube, shape: MuscleShape, mirror: Int = 1) {
            val c = tint(shape.muscle)
            if (c == null && !fine) return
            val lo = DoubleArray(EDGE_STEPS + 1)
            val hi = DoubleArray(EDGE_STEPS + 1)
            val rows = IntArray(EDGE_STEPS + 1)
            var count = 0
            fun at(i: Int, x: Double) = tube.skin(
                shape.from.along[i] + (shape.to.along[i] - shape.from.along[i]) * x,
                shape.from.angle[i] + (shape.to.angle[i] - shape.from.angle[i]) * x, mirror,
            )
            for (i in 0..EDGE_STEPS) {
                var from = -1.0
                var to = 0.0
                var last = 0.0
                for (j in 0..ACROSS) {
                    at(i, j.toDouble() / ACROSS)
                    val n = tube.facing
                    if (n > 0) {
                        if (from < 0) from = if (j > 0) (j - n / (n - last)) / ACROSS else 0.0
                        to = j.toDouble() / ACROSS
                    } else if (j > 0 && last > 0) {
                        to = (j - 1 + last / (last - n)) / ACROSS
                    }
                    last = n
                }
                if (from >= 0) {
                    lo[i] = from
                    hi[i] = to
                    rows[count++] = i
                }
            }
            if (count < 4) return
            fun outline(inset: Double, trim: Int): Path {
                val l = Line(2 * EDGE_STEPS + 2)
                fun edge(i: Int) = min(inset, (hi[i] - lo[i]) / 2)
                for (n in trim until count - trim) {
                    val i = rows[n]
                    at(i, lo[i] + if (lo[i] > 0) 0.0 else edge(i))
                    l.add(tube.x, tube.y)
                }
                for (n in count - trim - 1 downTo trim) {
                    val i = rows[n]
                    at(i, hi[i] - if (hi[i] < 1) 0.0 else edge(i))
                    l.add(tube.x, tube.y)
                }
                return Path().smooth(l, closed = true)
            }
            val whole = outline(0.0, 0)
            if (c == null) return ink(whole, colors.line, .0045)
            fill(whole, if (fine) c[1] else c[0])
            ink(whole, colors.body, .008)
            if (!fine) return
            fill(outline(.09, 1), c[0])
            fun strand(path: Path, x: Double, first: Int, last: Int) {
                var l = Line(EDGE_STEPS + 1)
                for (n in 0..count) {
                    val i = if (n < count) rows[n] else -1
                    if (i in first..last && x >= lo[i] && x <= hi[i]) {
                        at(i, x)
                        l.add(tube.x, tube.y)
                    } else {
                        if (l.size > 2) path.smooth(l)
                        l = Line(EDGE_STEPS + 1)
                    }
                }
            }
            val dark = Path()
            val light = Path()
            val fibres = shape.fibres
            for (j in 1 until fibres) {
                strand(dark, j.toDouble() / fibres, if (j % 3 == 1) 1 else 2, EDGE_STEPS - 1 - if (j % 3 == 2) 1 else 0)
            }
            for (j in 1 until fibres - 1 step 2) {
                strand(light, (j + .5) / fibres, 2 + j % 3, EDGE_STEPS - 3 + j % 2)
            }
            ink(light, c[3], .0032)
            ink(dark, c[2], .0036)
        }

        // ---- floor and the path of the bar
        private fun floor() {
            if (canvas == null) return
            if (motion.floor != null || !motion.feet.hang) {
                // A patch of ground seen from the same angle, so feet and plates all stand on it.
                val f = motion.floor ?: Vec(0.0, .62, .98)
                val l = Line(48)
                for (i in 0 until 48) {
                    val p = inBody(Vec(f.x + cos(i * TAU / 48) * f.y, 0.0, sin(i * TAU / 48) * f.z))
                    l.add(px(p), py(p))
                }
                fill(Path().polygon(l), colors.floor)
            }
            if (!motion.showTrack) return
            val z = (if (cam.toViewer.z > 0) 1 else -1) * motion.trackZ
            val dots = ArrayList<Offset>()
            var wait = 0.0
            for (i in 1 until barPath.size) {
                val a = Vec(barPath[i - 1].x, barPath[i - 1].y, z)
                val b = Vec(barPath[i].x, barPath[i].y, z)
                val dx = px(b) - px(a)
                val dy = py(b) - py(a)
                val length = hypot(dx, dy)
                while (wait <= length && length > 0) {
                    dots += Offset((px(a) + dx * wait / length).toFloat(), (py(a) + dy * wait / length).toFloat())
                    wait += k * .05
                }
                wait -= length
            }
            strokePaint.color = colors.main[0]
            strokePaint.alpha = 1f
            strokePaint.strokeWidth = (k * .022).toFloat()
            strokePaint.strokeCap = StrokeCap.Round
            canvas.drawPoints(PointMode.Points, dots, strokePaint)
        }

        // ---- body
        private fun isFar(o: BodySide) = o.side * cam.toViewer.z < 0

        private inner class Cheek(val o: BodySide) {
            val thigh = (o.knee - o.hip).unit()
            val axis = body.pelvis.up.plus(thigh, -.75).unit()
            val out = (OUT cross axis).unit()
            val center = o.hip.plus(body.pelvis.forward, -.052).plus(thigh, .016) + Vec(0.0, 0.0, o.side * -.006)
            val shape = egg(center, out * .082, axis * .112, OUT * .088)

            /** Seen from behind. */
            val showing = ((body.pelvis.forward * -.8 + Vec(0.0, 0.0, o.side * .6)).unit() dot cam.toViewer) > -.15
        }

        private fun torso() {
            val chest = body.chest
            val pelvis = body.pelvis
            val shrug = pose[Joint.Shrug] * .75
            val torso = Tube(BodyShape.torso) { q ->
                val t = ((q - .1) / .2).coerceIn(0.0, 1.0)
                val w = ((q - .3) / .12).coerceIn(0.0, 1.0)
                val up = shrug * w * w * (3 - 2 * w) * ((.535 - q) / .05).coerceIn(0.0, 1.0)
                arrayOf(body.at(q).plus(chest.up, up), pelvis.forward.mix(chest.forward, t * t * (3 - 2 * t)).unit(), OUT)
            }
            val head = Lean(pose[Joint.Head] + pose[Joint.Chest])
            val neckBase = body.at(.49).plus(chest.forward, -.012)
            val skullCenter = neckBase.plus(head.up, .175).plus(head.forward, .018)
            val nape = skullCenter.plus(head.up, -.05).plus(head.forward, -.016)
            val cheeks = body.sides.map(::Cheek)

            // Slope from neck to shoulder, and the fold from chest and back into the arm.
            fun yoke(o: BodySide) = limb(
                neckBase.plus(head.up, .04) to .036,
                body.at(.488).mix(o.shoulder, .5).plus(chest.up, .012) to .042,
                o.shoulder to .056,
            )
            fun fold(o: BodySide) = limb(
                body.at(.35) + Vec(0.0, 0.0, o.side * .1) to .068,
                o.shoulder.mix(o.elbow, .1) + Vec(0.0, 0.0, o.side * -.03) to .058,
                o.shoulder.mix(o.elbow, .3) to .044,
            )
            val joints = arrayOf(
                body.sides[0].shoulder to .14, body.sides[1].shoulder to .14,
                body.sides[0].hip to .125, body.sides[1].hip to .125,
                body.at(-.06) to .13, nape to .08, body.at(.49) to .13,
            )
            put(Kind.Torso, 0, torso.spots(-1.0) + spot(neckBase.mix(nape, .5), .055)) {
                val neck = limb(
                    body.at(.475) to .066,
                    neckBase.mix(nape, .45).plus(head.forward, -.002) to .056,
                    nape to .055,
                )
                val near = body.sides.filterNot(::isFar)
                val trunk = listOf(torso.shape, neck) + near.map(::yoke) + near.map(::fold)
                val seat = cheeks.map { it.shape }
                except(*joints) {
                    gap(*trunk.toTypedArray())
                    if (cheeks.any { it.showing }) gap(*seat.toTypedArray())
                }
                (trunk + seat).forEach { fill(it, colors.body) }
                for (z in MIRROR) for (m in MuscleMap.torso) {
                    hush = motion.coloredSide != 0 && z != motion.coloredSide && m.muscle != Muscle.Core
                    muscle(torso, m, z)
                    hush = false
                }
                if (fine) {
                    val p = Path()
                    for (z in MIRROR) {
                        torso.mark(p, SkinLines.collarbone, z)
                        torso.mark(p, SkinLines.ribs, z)
                    }
                    torso.mark(p, SkinLines.breastbone)
                    torso.mark(p, SkinLines.backbone)
                    torso.mark(p, SkinLines.navel)
                    ink(p)
                }
            }
            head(head, skullCenter, nape)
            for (cheek in cheeks) {
                leg(cheek.o)
                cheek(cheek)
                if (isFar(cheek.o)) put(Kind.Arm, cheek.o.side, emptyList(), Beside.UnderArm) {
                    for (p in listOf(yoke(cheek.o), fold(cheek.o))) {
                        except(*joints) { gap(p) }
                        fill(p, colors.body)
                    }
                }
                arm(cheek.o)
            }
        }

        private fun head(head: Lean, center: Vec, nape: Vec) {
            val skull = Tube(BodyShape.head) { arrayOf(center.plus(head.up, it), head.forward, OUT) }
            fun at(up: Double, front: Double, side: Double = 0.0) =
                center.plus(head.up, up).plus(head.forward, front) + Vec(0.0, 0.0, side)
            put(Kind.Head, 0, skull.spots(-1.0) + spot(at(-.03, .095), .012)) {
                val nose = limb(at(.014, .084) to .007, at(-.026, .1) to .0105, at(-.034, .088) to .01)
                val ears = MIRROR.filter { it * cam.toViewer.z > -.25 }.map { z ->
                    egg(at(-.008, -.012, z * .067), head.forward.plus(head.up, -.2) * .015, head.up * .027, OUT * .008)
                }
                except(nape.plus(head.forward, -.01) to .08) { gap(skull.shape, nose) }
                ink(skull.shape.path, colors.line, .008)
                fill(skull.shape, colors.body)
                fill(nose, colors.body)
                ears.forEach { fill(it, colors.body) }
                if (fine) {
                    val p = Path()
                    for (z in MIRROR) for (l in SkinLines.face) skull.mark(p, l, z)
                    skull.mark(p, SkinLines.mouth)
                    ears.forEach { p.addPath(it.path) }
                    ink(p, colors.line, .005)
                }
            }
        }

        private fun leg(o: BodySide) {
            val thigh = bone(BodyShape.thigh, o.hip, o.knee, o.kneeFront, o.side)
            val shin = bone(BodyShape.shin, o.knee, o.ankle, o.kneeFront, o.side)
            val up = if (motion.feet.direction != null) (o.knee - o.ankle).unit() else UP
            val lift = o.footUp ?: up.square(o.toeDirection)
            val across = (o.toeDirection cross lift).unit() * o.side.toDouble()
            val toes = o.toes
            val foot = Tube(BodyShape.foot) { t ->
                if (t > .13 && toes != null) {
                    arrayOf(toes.ball.plus(toes.direction, t - .13).plus(toes.up, .044), toes.up, across)
                } else {
                    arrayOf(o.ankle.plus(o.toeDirection, t).plus(lift, -.041), lift, across)
                }
            }
            val spots = thigh.spots(.3) + shin.spots(0.0) + spot(o.ankle, .04) + spot(o.ankle.plus(o.toeDirection, .1), .04)
            put(Kind.Leg, o.side, spots) {
                val kneeUp = (o.hip - o.ankle).unit()
                val kneeSide = o.kneeFront cross kneeUp
                val ankle = limb(
                    o.knee.mix(o.ankle, .93) to .031,
                    o.ankle.plus(lift, -.03).plus(o.toeDirection, .012) to .038,
                )
                val cap = egg(o.knee.plus(o.kneeFront, .03), o.kneeFront * .027, kneeUp * .037, kneeSide * .034)
                val parts = arrayOf(foot.shape, ankle, shin.shape, ball(o.knee, .05), cap, thigh.shape)
                except(o.hip to .14, body.at(-.02) to .13) { gap(*parts) }
                parts.forEach { fill(it, colors.body) }
                MuscleMap.shin.forEach { muscle(shin, it) }
                MuscleMap.thigh.forEach { muscle(thigh, it) }
                if (fine) {
                    val p = Path()
                    if ((o.kneeFront dot cam.toViewer) > .15) for (z in MIRROR) {
                        val l = Line()
                        for (a in KNEECAP) {
                            val c = o.knee.plus(o.kneeFront, .048).plus(kneeUp, sin(a * DEGREES) * .034 - .004)
                                .plus(kneeSide, z * cos(a * DEGREES) * .03)
                            l.add(px(c), py(c))
                        }
                        p.smooth(l)
                    }
                    SkinLines.toes.forEach { foot.mark(p, it) }
                    SkinLines.ankle.forEach { shin.mark(p, it) }
                    ink(p, colors.line, .005)
                }
            }
        }

        private fun cheek(cheek: Cheek) {
            val o = cheek.o
            // The far cheek fades in as it comes round into view.
            val facing = (cheek.out * .8 + Vec(0.0, 0.0, o.side * .6)).unit() dot cam.toViewer
            val show = if (isFar(o)) ((facing + .2) / .22).coerceIn(0.0, 1.0) else 1.0
            if (show == 0.0) return
            put(Kind.Torso, o.side, emptyList(), if (isFar(o)) Beside.OverTorso else Beside.OverLeg) {
                alpha = show.toFloat()
                if (tint(Muscle.Glutes) != null) {
                    val tube = Tube(BodyShape.seat) {
                        arrayOf(cheek.center.plus(cheek.axis, -it * .108), cheek.out, Vec(0.0, 0.0, o.side.toDouble()))
                    }
                    MuscleMap.seat.forEach { muscle(tube, it) }
                } else if (fine && cheek.showing) {
                    val l = Line()
                    for (a in SEAT_FOLD) {
                        val c = cheek.center.plus(cheek.axis, sin(a * DEGREES) * .108)
                            .plus(cheek.out, cos(a * DEGREES) * .079) + Vec(0.0, 0.0, o.side * .02)
                        l.add(px(c), py(c))
                    }
                    ink(Path().smooth(l), colors.line, .0055)
                }
                alpha = 1f
            }
        }

        private fun arm(o: BodySide) {
            val wrist = o.elbow.mix(o.straightHand, .84)
            val upper = bone(BodyShape.upperArm, o.shoulder, o.elbow, o.elbowFront, o.side)
            val fore = bone(BodyShape.forearm, o.elbow, wrist, o.elbowFront, o.side)
            val quiet = motion.coloredSide != 0 && o.side != motion.coloredSide
            fun elbow() = ball(o.elbow.plus(o.elbowFront, -.004), .037)

            // Upper arm and forearm are ordered separately, because a bent arm can be both in front of and behind the bar.
            put(Kind.Arm, o.side, upper.spots(-1.0)) {
                val elbow = elbow()
                except(o.shoulder to .13, o.elbow to .056) { gap(upper.shape, elbow) }
                fill(upper.shape, colors.body)
                fill(elbow, colors.body)
                hush = quiet
                MuscleMap.upperArm.forEach { muscle(upper, it) }
                // The shoulder cap follows the chest, not the twist of the arm.
                val chest = body.chest
                val raised = max(0.0, (o.elbow - o.shoulder).unit() dot chest.forward)
                val front = chest.forward.plus(chest.up, raised * if (motion.press) .3 else 1.0)
                val cap = bone(BodyShape.upperArm, o.shoulder, o.elbow, front, o.side)
                MuscleMap.shoulder.forEach { muscle(cap, it) }
                hush = false
            }
            put(Kind.Fore, o.side, fore.spots(.12)) {
                val elbow = elbow()
                except(o.elbow to .056, wrist to .036) { gap(fore.shape, elbow) }
                fill(fore.shape, colors.body)
                fill(elbow, colors.body)
                hush = quiet
                MuscleMap.forearm.forEach { muscle(fore, it) }
                hush = false
            }
            val palm = o.palm
            if (palm != null) openHand(o, palm, wrist) else fist(o)
        }

        private fun openHand(o: BodySide, fingersTo: Vec, wrist: Vec) {
            put(Kind.Hand, o.side, listOf(spot(o.hand, .035), spot(o.hand.plus(fingersTo, .08), .03))) {
                val out = (fingersTo cross o.along).unit() * -o.side.toDouble()
                fun at(x: Double, z: Double) = o.hand.plus(fingersTo, x).plus(out, z)
                val palms = listOf(-.02, .02).map { limb(wrist to .024, at(0.0, it * .8) to .021, at(.05, it) to .018) }
                val fingers = FINGERS.map {
                    limb(
                        at(.055, it * .018) to .0115, at(.1, it * .021) to .0105,
                        at(.135 - abs(it) * .006, it * .023) to .009,
                    )
                }
                val thumb = limb(at(.01, -.03) to .012, at(.05, -.052) to .0105)
                except(o.elbow.mix(o.straightHand, .82) to .05) {
                    gap(*palms.toTypedArray(), thumb, *fingers.toTypedArray())
                }
                fingers.forEach { finger(it, .006) }
                fill(thumb, colors.body)
                palms.forEach { fill(it, colors.body) }
            }
        }

        private fun finger(shape: Blob, line: Double) {
            if (fine) ink(shape.path, colors.line, line)
            fill(shape, colors.body)
        }

        /** The palm sits on the near side of the bar and four fingers wrap over it. */
        private fun fist(o: BodySide) {
            val axis = o.axis
            put(Kind.Hand, o.side, listOf(spot(o.hand.plus(axis, .025), .04), spot(o.hand.plus(axis, -.025), .04))) {
                val d = o.along.square(axis)
                val knuckles = (axis cross d) * o.side.toDouble()
                fun on(a: Double, r: Double, z: Double) =
                    o.hand.plus(d, -cos(a) * r).plus(knuckles, sin(a) * r).plus(axis, z)
                val wrist = o.elbow.mix(o.straightHand, .8)
                val palm = limb(wrist to .025, on(.5, .03, .022) to .021, on(1.1, .033, .03) to .015)
                val palm2 = limb(wrist to .025, on(.5, .03, -.022) to .021, on(1.1, .033, -.03) to .015)
                val thumb = limb(on(-.3, .036, -.03) to .016, on(-1.3, .034, -.04) to .0125, on(-2.3, .032, -.034) to .011)
                val fingers = FINGERS.map { i ->
                    limb(*Array(CURL.size) { n -> on(CURL[n], .032, i * .0215) to .0125 - n * .0006 })
                }
                except(o.elbow.mix(o.straightHand, .82) to .05) { gap(palm, palm2, thumb, *fingers.toTypedArray()) }
                fill(palm, colors.body)
                fill(palm2, colors.body)
                fill(thumb, colors.body)
                ink(thumb.path, colors.line, .004)
                fill(thumb, colors.body)
                fingers.forEach { finger(it, .007) }
            }
        }

        // ---- equipment
        /** A bar in short pieces. Its outline is two thin edges, so one piece never cuts into the next. */
        private fun bar(at: (Double) -> Vec, half: Int, r: Double) {
            val side = (cam.toViewer cross OUT).unit()
            for (i in -half until half) {
                put(Kind.Bar, 0, listOf(spot(at((i + .25) * .05), r), spot(at((i + .75) * .05), r))) {
                    for (e in listOf(side * (r + .004), side * (-r - .004))) {
                        line(at(i * .05) + e, at((i + 1) * .05) + e, .005, colors.gap, StrokeCap.Butt)
                    }
                    line(at(i * .05 - .002), at((i + 1) * .05 + .002), r, colors.steel, StrokeCap.Butt)
                }
            }
        }

        private fun barbell() {
            val load = motion.load
            // An EZ bar zigzags either side of a straight line.
            bar({ z ->
                val u = min(4.0, abs(z) / .07)
                val n = u.toInt()
                body.bar + Vec(0.0, load.bend * (ZIGZAG[n] + (ZIGZAG[n + 1] - ZIGZAG[n]) * (u - n)), z)
            }, floor(load.at / .05 - .2 + .5).toInt(), .014)
            if (load.plate == 0.0) return
            for (z in MIRROR) {
                val near = z * cam.toViewer.z > 0
                val far = load.at + load.thick
                fun along(x: Double) = body.bar + Vec(0.0, 0.0, z * x)
                fun face(x: Double, r: Double) = ring(along(x), OUT, r)
                put(Kind.Plate, z, listOf(spot(along(load.at + .03), load.plate, flat = true))) {
                    val whole = drum(face(load.at, load.plate), face(far, load.plate))
                    val f = if (near) far else load.at
                    if (!near) line(along(load.at + .04), along(load.end), .024, colors.steel)
                    gap(whole)
                    fill(whole, colors.rim)
                    fill(disc(face(f, load.plate * .978)), colors.plate)
                    fill(disc(face(f, load.plate * .667)), colors.ring)
                    fill(disc(face(f, load.plate * .542)), colors.plate)
                    line(along(if (near) far + .005 else load.at - .02), along(if (near) load.end else load.at), .024, colors.steel)
                }
            }
        }

        private fun equipment(part: Part) {
            val kind = if (part.held) Kind.Grip else if (part.ride) Kind.Ride else Kind.Gear
            when (part) {
                is Rod -> rod(part, kind)
                is Disc -> disc(part, kind)
                is Box -> box(part, kind)
            }
        }

        private fun rod(rod: Rod, kind: Kind) {
            val a = inBody(rod.a)
            val b = inBody(rod.b)
            val n = ceil((b - a).length() / max(.03, rod.radius * 1.6)).toInt().coerceIn(1, 40)
            put(kind, 0, List(n + 1) { spot(a.mix(b, it.toDouble() / n), rod.radius) }) {
                line(a, b, rod.radius + .007, colors.gap)
                line(a, b, rod.radius, colors.of(rod.color))
            }
        }

        private fun disc(disc: Disc, kind: Kind) {
            val c = inBody(disc.center)
            val axis = rolled(disc.axis)
            val near = if ((axis dot cam.toViewer) > 0) 1 else -1
            val face = c.plus(axis, near * disc.width / 2)
            val back = c.plus(axis, -near * disc.width / 2)
            val a = (if (abs(axis.y) > .9) Vec(1.0, 0.0, 0.0) else UP).square(axis)
            val b = axis cross a
            val e = max(disc.width / 2, .02)
            val n = min(4, ceil(disc.radius / (e * 2)).toInt())
            val balls = ArrayList<Spot>()
            for (i in -n..n) for (j in -n..n) if (i * i + j * j <= n * n) {
                val reach = max(0.0, disc.radius - e) / n
                balls += spot(c.plus(a, i * reach).plus(b, j * reach), max(e, disc.radius / n / 2), e)
            }
            put(kind, 0, balls) {
                val color = colors.of(disc.color)
                val whole = drum(ring(face, axis, disc.radius, 28), ring(back, axis, disc.radius, 28))
                gap(whole)
                fill(whole, if (disc.color == GearColor.Plate) colors.rim else colors.frame)
                fill(disc(ring(face, axis, disc.radius * .94, 28)), color)
                if (disc.radius > .1) {
                    fill(disc(ring(face, axis, disc.radius * .667)), colors.ring)
                    fill(disc(ring(face, axis, disc.radius * .542)), color)
                }
            }
        }

        private fun box(box: Box, kind: Kind) {
            val c = inBody(box.center)
            val axes = box.axes.map(::rolled)
            val size = doubleArrayOf(box.size.x, box.size.y, box.size.z)
            fun at(i: Double, j: Double, l: Double) =
                c.plus(axes[0], i * size[0] / 2).plus(axes[1], j * size[1] / 2).plus(axes[2], l * size[2] / 2)
            val e = max(.022, size.min() / 2)
            val m = IntArray(3) { ceil(size[it] / e / 2.6).toInt().coerceIn(1, 9) }
            val r = max(e, max(size[0] / m[0], max(size[1] / m[1], size[2] / m[2])) / 2)
            fun place(i: Int, axis: Int) = if (m[axis] < 2) 0.0
                else (i.toDouble() / (m[axis] - 1) * 2 - 1) * max(0.0, 1 - e * 2 / size[axis])
            val balls = ArrayList<Spot>(m[0] * m[1] * m[2])
            for (i in 0 until m[0]) for (j in 0 until m[1]) for (l in 0 until m[2]) {
                balls += spot(at(place(i, 0), place(j, 1), place(l, 2)), r, e)
            }
            // A tall post or wall between the viewer and the lifter turns see-through.
            val middle = inBody(body.at(.15))
            val wide = abs(axes[0] dot cam.right) * size[0] / 2 + abs(axes[2] dot cam.right) * size[2] / 2
            val off = abs((c - middle) dot cam.right) - wide
            val ghost = if (size[1] > 1.4 && depth(c) > depth(middle)) ((off - .1) / .25).coerceIn(.22, 1.0) else 1.0
            put(kind, 0, balls) {
                alpha = ghost.toFloat()
                val pad = box.color == GearColor.Pad
                val solid = colors.of(box.color)
                val shade = if (pad) colors.plate else colors.rim
                val corners = ArrayList<Vec>(8)
                for (i in ENDS) for (j in ENDS) for (l in ENDS) corners += at(i, j, l)
                val whole = around(*corners.toTypedArray())
                gap(whole)
                fill(whole, shade)
                ink(whole, shade, .012)
                // The three sides that face the viewer. The one facing up is the lightest.
                val up = rolled(UP)
                val top = axes.indices.maxBy { abs(axes[it] dot up) }
                val areas = List(3) { size[(it + 1) % 3] * size[(it + 2) % 3] }
                for (i in 0..2) {
                    val n = axes[i] dot cam.toViewer
                    if (abs(n) < .02) continue
                    val f = if (n > 0) 1.0 else -1.0
                    val l = Line(4)
                    for ((x, y) in SQUARE) {
                        val p = when (i) {
                            0 -> at(f, x, y)
                            1 -> at(x, f, y)
                            else -> at(x, y, f)
                        }
                        l.add(px(p), py(p))
                    }
                    fill(Path().polygon(l), if (areas[i] >= areas.max() * .99 || i == top) solid else shade)
                }
                alpha = 1f
            }
        }

        private fun pullBar() {
            val at = { z: Double -> Vec(pose[Joint.BarX], pose[Joint.BarY], z) }
            for (z in listOf(.72, -.72)) put(Kind.Bar, 0, emptyList()) {
                line(at(z), at(z) + Vec(0.0, .6, 0.0), .024, colors.frame)
            }
            bar(at, 14, .017)
        }

        private fun bench() {
            val t = motion.benchTop
            val spots = listOf(-.88, -.7, -.5, -.3, -.1, .1, .23).flatMap { x ->
                listOf(-.08, .0, .08).map { z -> spot(Vec(x, t - .06, z), .06) }
            }
            put(Kind.Bench, 0, spots) {
                for (x in listOf(-.72, .2)) {
                    line(Vec(x, .024, -.2), Vec(x, .024, .2), .022, colors.frame)
                    line(Vec(x, .02, 0.0), Vec(x, t - .08, 0.0), .026, colors.frame)
                }
                val top = listOf(-.95, .3).flatMap { x -> listOf(-.145, .145).map { z -> Vec(x, t, z) } }
                fill(around(*(top + top.map { it - Vec(0.0, .075, 0.0) }).toTypedArray()), colors.plate)
                fill(around(*top.toTypedArray()), colors.ring)
            }
        }
    }

    private companion object {
        const val GAP = .013
        const val ACROSS = 6
        const val LIMB_DOTS = 14
        const val TUBE_DOTS = 18
        val LIMB_COS = DoubleArray(LIMB_DOTS) { cos(it * TAU / LIMB_DOTS) }
        val LIMB_SIN = DoubleArray(LIMB_DOTS) { sin(it * TAU / LIMB_DOTS) }
        val TUBE_COS = DoubleArray(TUBE_DOTS) { cos(it * TAU / TUBE_DOTS) }
        val TUBE_SIN = DoubleArray(TUBE_DOTS) { sin(it * TAU / TUBE_DOTS) }
        val NOTHING = Line(1)
        val MIRROR = listOf(1, -1)
        val ENDS = listOf(-1.0, 1.0)
        val SQUARE = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0)
        val FINGERS = listOf(-1.5, -.5, .5, 1.5)
        val CURL = doubleArrayOf(1.0, 1.7, 2.4, 3.1, 3.9)
        val KNEECAP = doubleArrayOf(70.0, 30.0, -15.0, -60.0)
        val SEAT_FOLD = doubleArrayOf(160.0, 185.0, 215.0, 250.0, 285.0)
        val ZIGZAG = doubleArrayOf(.0, -1.0, .4, -.6, .0, .0)
    }
}
