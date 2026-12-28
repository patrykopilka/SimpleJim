package com.simplejim.tracker.motion

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Real gym machines, benches and cushions. Their models come from gym3d by way of the TalkToFit 3D exercises; the licence
// texts are in the assets, in licenses/gym-machines.txt. The file is written by tools/machines.js.

/** Where a cushion lies on its machine: its middle, how far it leans, and its length, thickness and width. */
internal class Cushion(val x: Double, val y: Double, val z: Double, val lean: Double, val length: Double, val thick: Double, val wide: Double)

/** What a foot of a machine leaves on the ground: a line from one x and z to another, and how far the shadow reaches. */
internal class FootMark(val x: Double, val z: Double, val toX: Double, val toZ: Double, val reach: Double)

/** One machine, or a loose part of one. [runs] says for how many corners in a row each material goes on. */
internal class Machine(
    val name: String,
    private val runs: List<Pair<Material, Int>>,
    /** Only cushions that are used on their own have one. */
    val cushion: Cushion?,
    val feet: List<FootMark>,
    private val points: ShortArray,
    private val order: ShortArray,
) {
    /** Ready to draw. It is worked out the first time it is needed. */
    val part: ReadyPart by lazy(::build)

    /** The points as steps of a tenth of a millimetre from one to the next, unpacked. */
    private fun places(): FloatArray {
        val last = ShortArray(3)
        return FloatArray(points.size) {
            last[it % 3] = (last[it % 3] + points[it]).toShort()
            (last[it % 3] / 1e4).toFloat()
        }
    }

    private fun corners(): IntArray {
        var last = 0
        return IntArray(order.size) {
            last = (last + order[it]) and 0xffff
            last
        }
    }

    /** Sides that meet at less than 40 degrees look round, and sharper edges stay sharp. */
    private fun build(): ReadyPart {
        val p = places()
        val corners = corners()
        val sides = corners.size / 3
        val normals = FloatArray(sides * 3)
        val sizes = FloatArray(sides)
        for (s in 0 until sides) {
            val a = corners[s * 3] * 3
            val b = corners[s * 3 + 1] * 3
            val c = corners[s * 3 + 2] * 3
            fun way(to: Int, from: Int) = Vec(
                p[to].toDouble() - p[from], p[to + 1].toDouble() - p[from + 1], p[to + 2].toDouble() - p[from + 2],
            )
            val n = way(b, a) cross way(c, a)
            normals[s * 3] = n.x.toFloat()
            normals[s * 3 + 1] = n.y.toFloat()
            normals[s * 3 + 2] = n.z.toFloat()
            val x = normals[s * 3].toDouble()
            val y = normals[s * 3 + 1].toDouble()
            val z = normals[s * 3 + 2].toDouble()
            sizes[s] = sqrt(x * x + y * y + z * z).let { if (it == 0.0) 1e-12 else it }.toFloat()
        }
        // The sides round each point: those of point v start at first[v] in the list.
        val first = IntArray(p.size / 3 + 1)
        for (v in corners) first[v + 1]++
        for (i in 1 until first.size) first[i] += first[i - 1]
        val next = first.copyOf()
        val around = IntArray(corners.size)
        for ((i, v) in corners.withIndex()) around[next[v]++] = i / 3

        val numbers = FloatArray(corners.size * ReadyPart.CORNER)
        var size = 0
        val places = IntArray(corners.size)
        val seen = HashMap<Long, Int>(corners.size)
        var run = 0
        var left = runs[0].second
        for ((i, v) in corners.withIndex()) {
            while (left == 0) left = runs[++run].second
            left--
            val t = i / 3
            val nx = normals[t * 3].toDouble()
            val ny = normals[t * 3 + 1].toDouble()
            val nz = normals[t * 3 + 2].toDouble()
            var x = 0.0
            var y = 0.0
            var z = 0.0
            for (j in first[v] until first[v + 1]) {
                val s = around[j]
                val turn = normals[s * 3] * nx + normals[s * 3 + 1] * ny + normals[s * 3 + 2] * nz
                if (turn > SMOOTH * sizes[s] * sizes[t]) {
                    x += normals[s * 3]
                    y += normals[s * 3 + 1]
                    z += normals[s * 3 + 2]
                }
            }
            val l = sqrt(x * x + y * y + z * z).let { if (it == 0.0) 1.0 else it }
            // Corners at one place that look the same are one corner.
            var key = v * 8L + run
            for (n in doubleArrayOf(x, y, z)) key = key * 21 + Math.round(n / l * 10) + 10
            places[i] = seen.getOrPut(key) {
                p.copyInto(numbers, size, v * 3, v * 3 + 3)
                numbers[size + 3] = (x / l).toFloat()
                numbers[size + 4] = (y / l).toFloat()
                numbers[size + 5] = (z / l).toFloat()
                numbers[size + 6] = runs[run].first.ordinal.toFloat()
                size += ReadyPart.CORNER
                size / ReadyPart.CORNER - 1
            }
        }
        return ReadyPart(numbers.copyOf(size), places)
    }

    companion object {
        const val ASSET = "exercise-machines.bin"
        private const val SMOOTH = .766

        fun parse(file: ByteArray): Map<String, Machine> = DataInputStream(ByteArrayInputStream(file)).run {
            List(readInt()) {
                Machine(
                    name = readUTF(),
                    runs = List(readInt()) { Material.entries[readByte().toInt()] to readInt() },
                    cushion = if (readByte().toInt() == 0) null else Cushion(
                        readDouble(), readDouble(), readDouble(), readDouble(), readDouble(), readDouble(), readDouble(),
                    ),
                    feet = List(readInt()) { FootMark(readDouble(), readDouble(), readDouble(), readDouble(), readDouble()) },
                    points = readShorts(),
                    order = readShorts(),
                )
            }.associateBy { it.name }
        }

        /** First the high bytes of all numbers and then the low ones, which packs smaller. */
        private fun DataInputStream.readShorts(): ShortArray {
            val n = readInt()
            val bytes = ByteArray(n * 2).also(::readFully)
            return ShortArray(n) { ((bytes[it].toInt() shl 8) or (bytes[n + it].toInt() and 255)).toShort() }
        }
    }
}

/** A machine in its place for one moment. The three directions of [axes] also say how much it is stretched. */
internal class PlacedMachine(val machine: Machine, val axes: Axes)

/** A model that stands at [at], with [pivot] of its own points there. It is turned like the other equipment, and stretched. */
internal class MachineGear(
    val machine: Machine, val at: Place, val pivot: Vec, val size: Double,
    val long: Double, val tall: Double, val wide: Double, val lean: Double,
    val tilt: Double, val yaw: Double, val on: Anchor?, val both: Boolean,
)

internal fun Body.machines(): List<PlacedMachine> = motion.machines.flatMap { g ->
    (if (g.both) intArrayOf(1, -1) else intArrayOf(1)).map { flip ->
        // First turned round the upright axis, then tilted with the frame it is on.
        val tilt = g.tilt * DEGREES + when (g.on) { Anchor.P -> p.angle; Anchor.M -> m.angle; else -> 0.0 }
        val yaw = g.yaw * DEGREES * flip
        val c = cos(tilt)
        val n = sin(tilt)
        val e = cos(yaw)
        val i = sin(yaw)
        val long = Vec(e * c, e * n, -i)
        val x = long * (g.size * g.long)
        val y = Vec(g.lean * long.x - n, g.lean * long.y + c, g.lean * long.z) * (g.size * g.tall)
        val z = Vec(i * c, i * n, e) * (g.size * g.wide * flip)
        val origin = find(g.at, flip).plus(x, -g.pivot.x).plus(y, -g.pivot.y).plus(z, -g.pivot.z)
        PlacedMachine(g.machine, Axes(origin, x, y, z))
    }
}
