package com.simplejim.tracker.motion

import kotlin.math.max
import kotlin.math.sqrt

/** One row of a body part: [t] along it, half [width], half [depth], and its shift [forward] and [outward]. */
internal class Row(val t: Double, val width: Double, val depth: Double, val forward: Double, val outward: Double)

/** Points along the edge of a muscle or a line on the skin: how far along the part, and the angle round it. */
internal class Edge(val along: DoubleArray, val angle: DoubleArray)

/** Both edges run the way the fibres run. */
internal class MuscleShape(val muscle: Muscle, val from: Edge, val to: Edge, val fibres: Int)

internal const val EDGE_STEPS = 10

private fun spline(a: Double, b: Double, c: Double, d: Double, t: Double) =
    (a * (-t + 2 * t * t - t * t * t) + b * (2 - 5 * t * t + 3 * t * t * t) +
        c * (t + 4 * t * t - 3 * t * t * t) + d * (t * t * t - t * t)) / 2

/** Angles are in degrees: 0 is the front, 90 the outside and 180 the back. */
internal fun edge(vararg points: Double): Edge {
    val count = points.size / 2
    fun read(part: Int) = DoubleArray(EDGE_STEPS + 1) { i ->
        val x = i.toDouble() / EDGE_STEPS * (count - 1)
        val n = x.toInt().coerceAtMost(count - 2)
        fun at(j: Int) = points[j.coerceIn(0, count - 1) * 2 + part]
        spline(at(n - 1), at(n), at(n + 1), at(n + 2), x - n)
    }
    return Edge(read(0), read(1))
}

private fun row(vararg v: Double) = DoubleArray(5) { v.getOrElse(it) { 0.0 } }

/** Rows are rounded off once with a curve through them. */
private fun round(steps: Int, vararg rows: DoubleArray): List<Row> {
    val out = ArrayList<Row>()
    fun add(v: (Int) -> Double) = out.add(Row(v(0), v(1), v(2), v(3), v(4)))
    for (i in 0 until rows.size - 1) for (j in 0 until steps) {
        fun at(k: Int, n: Int) = rows[k.coerceIn(0, rows.size - 1)][n]
        add { n -> spline(at(i - 1, n), at(i, n), at(i + 1, n), at(i + 2, n), j.toDouble() / steps) }
    }
    add { rows.last()[it] }
    return out
}

internal object BodyShape {
    val torso = round(
        2,
        row(-.09, .08, .07, -.01), row(-.04, .148, .1, -.012), row(.03, .166, .11, -.014), row(.09, .157, .102, -.01),
        row(.16, .138, .092), row(.22, .136, .094, .005), row(.29, .152, .106, .008), row(.36, .173, .12, .01),
        row(.42, .182, .115, .004), row(.46, .168, .096, -.006), row(.495, .118, .07, -.014), row(.53, .062, .056, -.012),
    )
    val thigh = round(
        3,
        row(-.07, .066, .07), row(.05, .086, .094), row(.2, .09, .098, .004, .005), row(.4, .082, .091, .01, .008),
        row(.6, .071, .077, .011, .004), row(.78, .061, .062, .009, -.003), row(.9, .053, .054, .007, -.002),
        row(1.0, .049, .051, .005),
    )
    val shin = round(
        3,
        row(.0, .049, .051, .005), row(.09, .048, .052), row(.2, .056, .06, -.012, .002), row(.33, .058, .061, -.017),
        row(.5, .048, .051, -.013), row(.7, .035, .038, -.005), row(.88, .028, .033, -.002), row(1.0, .031, .037),
    )
    val upperArm = round(
        3,
        row(-.19, .03, .034, .0, -.012), row(-.12, .053, .056, .0, -.004), row(.04, .064, .067, .0, .002),
        row(.2, .058, .063, .0, .005), row(.36, .049, .058, -.001, .003), row(.55, .046, .06, .001),
        row(.75, .043, .051), row(.9, .039, .041), row(1.0, .037, .037),
    )
    val forearm = round(
        3,
        row(.0, .037, .037), row(.12, .045, .042, .002, .003), row(.28, .047, .042, .002, .004), row(.5, .039, .035, .0, .002),
        row(.75, .029, .025), row(1.0, .027, .021),
    )
    val head = round(
        2,
        row(-.118, .016, .014, .054), row(-.108, .032, .03, .046), row(-.08, .047, .05, .03), row(-.04, .058, .075, .01),
        row(.01, .066, .09), row(.055, .07, .093, -.007), row(.088, .06, .08, -.009), row(.108, .038, .052, -.009),
        row(.117, .012, .016, -.009),
    )
    val seat = listOf(-1.0, -.8, -.5, -.2, .1, .4, .7, .9, 1.0).map { t ->
        val e = sqrt(max(.02, 1 - t * t))
        Row(t, .088 * e, .082 * e, .0, .0)
    }
    val foot = round(
        2,
        row(-.07, .02, .022, -.012), row(-.055, .032, .036, -.006), row(-.01, .037, .05, .006), row(.05, .038, .042, -.002),
        row(.11, .046, .029, -.014), row(.155, .047, .02, -.022), row(.19, .034, .014, -.028), row(.205, .016, .008, -.032),
    )
}

/** Where each muscle lies on its body part. */
internal object MuscleMap {
    val torso = listOf(
        MuscleShape(Muscle.Serratus, edge(.345, 72.0, .325, 88.0), edge(.325, 66.0, .305, 86.0), 2),
        MuscleShape(Muscle.Serratus, edge(.318, 70.0, .297, 88.0), edge(.298, 64.0, .278, 84.0), 2),
        MuscleShape(Muscle.Serratus, edge(.29, 68.0, .27, 86.0), edge(.27, 62.0, .25, 80.0), 2),
        MuscleShape(
            Muscle.Chest, edge(.413, 5.0, .416, 42.0, .408, 86.0),
            edge(.314, 9.0, .3, 38.0, .335, 70.0, .385, 88.0), 13,
        ),
        MuscleShape(
            Muscle.UpperChest, edge(.472, 9.0, .478, 36.0, .45, 78.0),
            edge(.419, 5.0, .422, 42.0, .414, 84.0), 7,
        ),
        MuscleShape(Muscle.Core, edge(.296, 3.0, .279, 2.0, .262, 3.0), edge(.296, 27.0, .279, 33.0, .262, 27.0), 5),
        MuscleShape(Muscle.Core, edge(.257, 3.0, .238, 2.0, .219, 3.0), edge(.257, 27.0, .238, 33.0, .219, 27.0), 5),
        MuscleShape(Muscle.Core, edge(.214, 3.0, .192, 2.0, .17, 3.0), edge(.214, 25.0, .192, 31.0, .17, 25.0), 5),
        MuscleShape(Muscle.Core, edge(.164, 3.0, .1045, 2.0, .045, 3.0), edge(.164, 22.0, .1045, 28.0, .045, 9.0), 5),
        MuscleShape(
            Muscle.Core, edge(.297, 58.0, .25, 40.0, .17, 36.0, .09, 34.0),
            edge(.262, 98.0, .18, 104.0, .1, 92.0, .055, 56.0), 10,
        ),
        MuscleShape(
            Muscle.Back, edge(.285, 171.0, .335, 150.0, .392, 112.0),
            edge(.085, 168.0, .17, 136.0, .27, 108.0, .37, 94.0), 15,
        ),
        MuscleShape(Muscle.Back, edge(.408, 152.0, .413, 112.0), edge(.378, 146.0, .394, 108.0), 5),
        MuscleShape(Muscle.Back, edge(.452, 150.0, .442, 114.0), edge(.411, 154.0, .418, 112.0), 6),
        MuscleShape(Muscle.Traps, edge(.432, 177.0, .442, 146.0), edge(.262, 177.0, .34, 166.0, .424, 148.0), 10),
        MuscleShape(
            Muscle.Traps, edge(.522, 172.0, .497, 146.0, .47, 112.0),
            edge(.438, 177.0, .449, 148.0, .454, 118.0), 8,
        ),
        MuscleShape(Muscle.Lower, edge(.255, 177.0, .05, 177.0), edge(.262, 163.0, .16, 155.0, .05, 161.0), 6),
        MuscleShape(Muscle.Glutes, edge(.112, 134.0, .03, 104.0), edge(.118, 72.0, .0, 78.0), 7),
    )
    val thigh = listOf(
        MuscleShape(
            Muscle.Adductors, edge(.1, -34.0, .36, -40.0, .5, -60.0),
            edge(.1, -110.0, .34, -104.0, .56, -88.0), 6,
        ),
        MuscleShape(
            Muscle.Hams, edge(.14, 176.0, .5, 175.0, .74, 160.0, .98, 124.0),
            edge(.2, 122.0, .5, 106.0, .76, 102.0, .98, 106.0), 9,
        ),
        MuscleShape(
            Muscle.Hams, edge(.14, 184.0, .5, 185.0, .74, 200.0, .98, 236.0),
            edge(.2, 238.0, .5, 252.0, .76, 254.0, .98, 252.0), 9,
        ),
        MuscleShape(
            Muscle.Quads, edge(.1, 24.0, .45, 25.0, .72, 20.0, .9, 18.0),
            edge(.14, 86.0, .45, 96.0, .7, 84.0, .86, 46.0), 12,
        ),
        MuscleShape(Muscle.Quads, edge(.42, -24.0, .7, -18.0, .93, -16.0), edge(.48, -52.0, .74, -84.0, .94, -54.0), 9),
        MuscleShape(
            Muscle.Quads, edge(.05, -10.0, .4, -20.0, .7, -13.0, .86, -7.0),
            edge(.05, 14.0, .4, 21.0, .7, 15.0, .86, 9.0), 7,
        ),
    )
    val shin = listOf(
        MuscleShape(Muscle.Calves, edge(.4, 84.0, .6, 102.0, .84, 158.0), edge(.44, 124.0, .62, 150.0, .84, 174.0), 5),
        MuscleShape(
            Muscle.Calves, edge(.01, 176.0, .25, 177.0, .47, 176.0),
            edge(.03, 128.0, .22, 96.0, .45, 124.0), 9,
        ),
        MuscleShape(
            Muscle.Calves, edge(.01, 184.0, .25, 183.0, .55, 184.0),
            edge(.03, 232.0, .26, 268.0, .52, 236.0), 9,
        ),
        MuscleShape(Muscle.Shins, edge(.1, 8.0, .4, 7.0, .82, -8.0), edge(.1, 40.0, .4, 52.0, .82, 12.0), 5),
    )
    val upperArm = listOf(
        MuscleShape(Muscle.Triceps, edge(.2, 183.0, .5, 183.0, .74, 181.0), edge(.16, 236.0, .5, 264.0, .76, 226.0), 9),
        MuscleShape(
            Muscle.Triceps, edge(.24, 177.0, .5, 177.0, .74, 179.0),
            edge(.34, 128.0, .54, 104.0, .78, 138.0), 8,
        ),
        MuscleShape(Muscle.Triceps, edge(.72, 226.0, .92, 196.0), edge(.7, 258.0, .92, 224.0), 4),
        MuscleShape(Muscle.Biceps, edge(.5, 58.0, .7, 62.0, .94, 38.0), edge(.52, 88.0, .72, 94.0, .94, 70.0), 4),
        MuscleShape(
            Muscle.Biceps, edge(.22, -2.0, .55, -1.0, .84, .0, .98, 2.0),
            edge(.26, -34.0, .55, -66.0, .82, -40.0, .98, -8.0), 7,
        ),
        MuscleShape(
            Muscle.Biceps, edge(.22, 2.0, .55, 1.0, .84, 2.0, .98, 4.0),
            edge(.32, 34.0, .55, 54.0, .8, 40.0, .98, 12.0), 7,
        ),
    )
    val shoulder = listOf(
        MuscleShape(
            Muscle.RearDelt, edge(-.12, 136.0, .08, 136.0, .3, 118.0, .5, 98.0),
            edge(-.1, 206.0, .1, 194.0, .28, 156.0, .48, 106.0), 8,
        ),
        MuscleShape(
            Muscle.FrontDelt, edge(-.1, -32.0, .1, -20.0, .3, 26.0, .5, 76.0),
            edge(-.12, 44.0, .08, 44.0, .3, 62.0, .5, 84.0), 8,
        ),
        MuscleShape(
            Muscle.SideDelt, edge(-.13, 48.0, .08, 48.0, .3, 66.0, .53, 86.0),
            edge(-.13, 132.0, .08, 132.0, .3, 114.0, .53, 94.0), 9,
        ),
    )
    val forearm = listOf(
        MuscleShape(
            Muscle.Forearms, edge(.04, -84.0, .3, -84.0, .82, -50.0),
            edge(.04, -150.0, .3, -160.0, .82, -120.0), 6,
        ),
        MuscleShape(
            Muscle.Forearms, edge(.02, 128.0, .3, 130.0, .84, 116.0),
            edge(.04, 176.0, .3, 184.0, .84, 160.0), 6,
        ),
        MuscleShape(Muscle.Forearms, edge(.02, -12.0, .3, -8.0, .8, 6.0), edge(.04, -72.0, .3, -78.0, .8, -42.0), 7),
        MuscleShape(Muscle.Forearms, edge(.03, 72.0, .3, 70.0, .84, 62.0), edge(.04, 122.0, .3, 124.0, .84, 110.0), 6),
        MuscleShape(Muscle.Forearms, edge(-.04, 14.0, .3, .0, .86, 22.0), edge(.0, 60.0, .3, 64.0, .86, 50.0), 6),
    )
    val seat = listOf(
        MuscleShape(
            Muscle.Glutes, edge(-.5, -42.0, -.86, 10.0, -.55, 66.0, -.2, 120.0),
            edge(.4, -52.0, .86, -12.0, .92, 40.0, .6, 112.0), 13,
        ),
    )
}

/** Faint lines that give the body its features. */
internal object SkinLines {
    val collarbone = edge(.478, 6.0, .487, 40.0, .476, 74.0)
    val ribs = edge(.3, 8.0, .29, 34.0, .262, 56.0)
    val breastbone = edge(.47, .0, .38, .0, .31, .0)
    val backbone = edge(.5, 180.0, .3, 180.0, .05, 180.0)
    val navel = edge(.172, -3.0, .166, .0, .172, 3.0)
    val face = listOf(
        edge(.02, 12.0, .027, 26.0, .02, 42.0),
        edge(.004, 17.0, .007, 26.0, .002, 36.0),
        edge(-.034, 92.0, -.072, 78.0, -.098, 48.0),
        edge(-.02, 5.0, -.036, 11.0, -.038, 4.0),
    )
    val mouth = edge(-.066, -22.0, -.068, .0, -.066, 22.0)
    val toes = listOf(-48.0, -20.0, 8.0, 34.0).map { edge(.165, it, .182, it, .2, it) }
    val ankle = listOf(edge(.9, 70.0, .95, 84.0, .99, 74.0), edge(.62, 172.0, .8, 158.0, .94, 152.0))
}
