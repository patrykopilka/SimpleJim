package com.simplejim.tracker.motion

import com.simplejim.tracker.standards.newExerciseName
import com.simplejim.tracker.strength.strengthExerciseKey
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** A point or direction in metres: x is the way the lifter faces, y is up, z is the lifter's right. */
internal class Vec(@JvmField val x: Double, @JvmField val y: Double, @JvmField val z: Double) {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = Vec(x * k, y * k, z * k)
    fun plus(o: Vec, k: Double) = Vec(x + o.x * k, y + o.y * k, z + o.z * k)
    infix fun dot(o: Vec) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec) = Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun unit(): Vec = length().let { if (it == 0.0) this else this * (1 / it) }
    fun mix(o: Vec, t: Double) = Vec(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t)

    /** The part of this direction at right angles to [axis]. */
    fun square(axis: Vec) = plus(axis, -(this dot axis)).unit()
}

internal enum class Muscle(val label: String) {
    Quads("quads"), Hams("hamstrings"), Glutes("glutes"), Adductors("adductors"), Calves("calves"), Shins("shins"),
    Chest("chest"), UpperChest("upper chest"), Serratus("serratus"), Core("core"), Back("back"), Traps("traps"),
    Lower("lower back"), FrontDelt("front shoulders"), SideDelt("side shoulders"), RearDelt("rear shoulders"),
    Biceps("biceps"), Triceps("triceps"), Forearms("forearms");

    companion object {
        private val byKey = entries.associateBy { it.name.replaceFirstChar(Char::lowercase) }
        fun of(key: String) = requireNotNull(byKey[key]) { "Unknown muscle $key" }
    }
}

/** The numbers that describe a pose. Each can be given for both sides, or for the right or left side only. */
internal enum class Joint {
    HipX, HipY, Pelvis, Chest, Head, Shrug, Protract, BarX, BarY,
    FootX, FootY, FootZ, FootA, Heel, Toe, KneeX, KneeY, KneeZ,
    HandX, HandY, HandZ, ElbowX, ElbowY, ElbowZ, HoldX, HoldY, HoldZ, PalmX, PalmY, PalmZ, Wrist, Widen,
    PX, PY, PA, MX, MY, MA;

    companion object {
        private val byKey = entries.associateBy { it.name.replaceFirstChar(Char::lowercase) }

        /** Where [key] is kept in a [Pose]: three places for each joint, for both sides, right and left. */
        fun slot(key: String): Int {
            byKey[key]?.let { return it.ordinal * 3 }
            val joint = requireNotNull(byKey[key.dropLast(1)]) { "Unknown pose value $key" }
            return joint.ordinal * 3 + if (key.last() == 'R') 1 else 2
        }
    }
}

/** Missing numbers are NaN. */
internal class Pose(val values: DoubleArray = DoubleArray(Joint.entries.size * 3) { Double.NaN }) {
    fun has(joint: Joint) = !values[joint.ordinal * 3].isNaN()
    operator fun get(joint: Joint, missing: Double = 0.0): Double =
        values[joint.ordinal * 3].let { if (it.isNaN()) missing else it }

    /** [side] is 1 for the right and -1 for the left. NaN when the pose does not set it. */
    fun side(joint: Joint, side: Int): Double {
        val own = values[joint.ordinal * 3 + if (side > 0) 1 else 2]
        return if (own.isNaN()) values[joint.ordinal * 3] else own
    }
}

internal class MotionStep(val label: String, val move: Double, val hold: Double, val pose: Pose)

internal enum class Grip { Over, Under, Neutral, Flat, Custom }
internal class Hold(val grip: Grip, val way: Vec? = null)

/** Something a point can be fixed to. P and M are the two moving frames used by machines. */
internal enum class Anchor { World, P, M, Bar, Body, Hand, Elbow, Knee, Ankle, Shoulder, Hip, Grip, Pull }

/** [toward] is the fixed point at the other end of a cable that pulls on a hand. */
internal class Place(val anchor: Anchor, val right: Boolean, val offset: Vec, val toward: Vec? = null)

internal enum class GearColor { Pad, Steel, Plate, Frame }

internal class Gear(
    val rod: Pair<Place, Place>?,
    val box: Place?,
    val disc: Place?,
    val color: GearColor?,
    val radius: Double,
    val width: Double,
    val size: Vec?,
    val tilt: Double,
    val yaw: Double,
    val on: Anchor?,
    /** The disc is turned with this hand. */
    val axisHand: Place?,
    val axis: Vec,
    val shift: Double,
    val both: Boolean,
    val held: Boolean,
    val ride: Boolean,
    /** The model of a cushion that is drawn in place of a box, as big as the box. */
    val skin: Machine?,
)

internal class Feet(
    val x: Double, val y: Double, val z: Double, val angle: Double,
    val direction: Vec?, val hang: Boolean, val on: Anchor?,
)

internal class BarLoad(val at: Double, val plate: Double, val thick: Double, val end: Double, val bend: Double)
internal class DumbbellSize(val half: Double, val radius: Double, val width: Double)

/** The best side to look at the main muscle from, and how many metres then fit in the picture. */
internal class CloseUp(val turn: Double, val height: Double, val size: Double)

/** One exercise: its poses, equipment, worked muscles and best viewing angle. Read from exercise-motions.json. */
internal class Motion(json: JSONObject, models: Map<String, Machine> = emptyMap()) {
    val id: String = json.getString("id")
    val name: String = json.getString("name")
    val turn: Double
    val height: Double
    val view: Vec = json.getJSONArray("view").vec()

    /** With a machine beside the lifter the picture turns round this point between them, so that neither leaves it. */
    private val middle: Vec? = json.getJSONArray("view")
        .let { if (it.length() > 3) Vec(it.getDouble(3), it.getDouble(4), it.getDouble(5)) else null }
    val main: List<Muscle> = json.getJSONArray("main").strings().map(Muscle::of)
    val support: List<Muscle> = json.getJSONArray("support").strings().map(Muscle::of)
    private val props = json.getJSONArray("props").strings()
    val barbell = "barbell" in props
    val pullBar = "pullbar" in props
    val bench = "bench" in props
    val hasProps = props.isNotEmpty()
    val benchTop = json.optDouble("benchTop", 0.43)
    val barHangs = json.optString("bar") == "hang"
    val carry: Pair<Double, Double>? = json.optJSONArray("carry")?.let { it.getDouble(0) to it.getDouble(1) }
        ?: if (json.optString("bar") == "back") BodySize.SPINE - .015 to -.108 else null
    val grip = json.optDouble("grip", 0.0)
    val toe = json.optDouble("toe", 0.0)
    val ground = json.optDouble("ground", 0.0)
    val knee: Vec? = json.optJSONArray("knee")?.vec()
    val floor: Vec? = json.optJSONArray("floor")?.vec()
    val press = json.optBoolean("press")
    val rollDegrees: Double
    val rollHeight: Double
    val swing = json.optInt("swing")
    val phases: List<Double> = json.optJSONArray("phases")?.numbers().orEmpty()
    val coloredSide = json.optInt("one")
    val hands: Anchor = json.optString("hands").let { if (it.isEmpty()) Anchor.World else anchor(it).first }
    val track: Place? = json.opt("track").takeIf { it != null && it != false }?.let(::place)
    val showTrack = track != null || barbell && json.opt("track") != false
    val trackZ = json.optDouble("trackZ", .9)
    val feet: Feet = json.getJSONObject("feet").let { f ->
        Feet(
            f.optDouble("x", 0.0), f.optDouble("y", 0.0), f.optDouble("z", 0.0), f.optDouble("a"),
            f.optJSONArray("dir")?.let { Vec(it.getDouble(0), it.getDouble(1), 0.0).unit() },
            f.optBoolean("hang"), f.optString("on").takeIf(String::isNotEmpty)?.let { anchor(it).first },
        )
    }
    val load: BarLoad = (json.optJSONObject("load") ?: JSONObject()).let {
        BarLoad(
            it.optDouble("at", .66), it.optDouble("plate", .225), it.optDouble("thick", .055),
            it.optDouble("end", .86), it.optDouble("bend", 0.0),
        )
    }
    private val dumbbells = json.opt("dumbbells")
    val dumbbellRight = dumbbells == true || dumbbells == "R"
    val dumbbellLeft = dumbbells == true || dumbbells == "L"
    val dumbbell: DumbbellSize = (json.optJSONObject("dumbbell") ?: JSONObject()).let {
        DumbbellSize(it.optDouble("half", .075), it.optDouble("r", .062), it.optDouble("w", .085))
    }
    private val holdRight = hold(json.opt("holdR") ?: json.opt("hold"))
    private val holdLeft = hold(json.opt("holdL") ?: json.opt("hold"))
    private val palmRight = palm(json, "palmR")
    private val palmLeft = palm(json, "palmL")

    /** What an open hand rests on, when that is not the floor. */
    val palmOnChest = json.optString("face") == "chest"
    val palmFace: Vec? = json.optJSONArray("face")?.vec()
    val gear: List<Gear>
    val machines: List<MachineGear>
    val steps: List<MotionStep>
    val duration: Double
    val closeUp: CloseUp

    init {
        val (stands, plain) = json.optJSONArray("gear")?.objects().orEmpty().partition { it.has("mesh") }
        machines = stands.map { machine(it, models) }
        gear = plain.map { gear(it, models) }
        val cam = json.getJSONArray("cam")
        turn = cam.getDouble(0)
        height = cam.getDouble(1)
        closeUp = json.optJSONArray("close")?.vec()?.let { CloseUp(it.x, it.y, it.z) } ?: CloseUp(turn, height, .7)
        val roll = json.optJSONArray("roll")
        rollDegrees = roll?.getDouble(0) ?: 0.0
        rollHeight = roll?.getDouble(1) ?: 0.0
        val base = Pose()
        json.optJSONObject("base")?.fill(base)
        steps = json.getJSONArray("steps").objects().map { step ->
            val pose = Pose(base.values.copyOf())
            step.getJSONObject("pose").fill(pose)
            MotionStep(step.getString("label"), step.getDouble("move"), step.getDouble("hold"), pose)
        }
        duration = steps.sumOf { it.move + it.hold }
    }

    /** What is in the middle of the picture, to the right and up, for a viewer with these two directions. */
    fun center(right: Vec, up: Vec): Pair<Double, Double> =
        (if (middle == null) view.x else middle dot right) to (if (middle == null) view.y else middle dot up) - rollHeight * up.y

    fun holdOf(side: Int) = if (side > 0) holdRight else holdLeft
    fun palmOf(side: Int) = if (side > 0) palmRight else palmLeft

    val mainText get() = names(main)
    val supportText get() = names(support)

    private fun names(muscles: List<Muscle>) = muscles
        .filter { it != Muscle.UpperChest || Muscle.Chest !in muscles }
        .joinToString { it.label }

    /**
     * The pose at [seconds], and which step it belongs to. Poses with a hold are eased into and out of. The body
     * moves straight through poses without one, and never swings past any pose.
     */
    fun sample(seconds: Double): Pair<Pose, Int> {
        var t = ((seconds % duration) + duration) % duration
        for (i in steps.indices) {
            val to = steps[i]
            if (t < to.move + to.hold || i == steps.lastIndex) {
                val from = step(i - 1)
                val u = (t / to.move).coerceAtMost(1.0)
                val w = 1 - u
                return Pose(DoubleArray(to.pose.values.size) { k ->
                    val b = to.pose.values[k]
                    if (b.isNaN()) b else from.pose.values[k] * w * w * (1 + 2 * u) + b * u * u * (3 - 2 * u) +
                        to.move * u * w * (speed(i - 1, k) * w - speed(i, k) * u)
                }) to i
            }
            t -= to.move + to.hold
        }
        error("A motion needs at least one step")
    }

    private fun step(i: Int) = steps[(i + steps.size) % steps.size]

    private fun speed(i: Int, k: Int): Double {
        val b = step(i)
        if (b.hold != 0.0 || steps.size < 3) return 0.0
        val c = step(i + 1)
        val x = (b.pose.values[k] - step(i - 1).pose.values[k]) / b.move
        val y = (c.pose.values[k] - b.pose.values[k]) / c.move
        if (x * y <= 0) return 0.0
        val most = 3 * min(abs(x), abs(y))
        return ((x * c.move + y * b.move) / (b.move + c.move)).coerceIn(-most, most)
    }
}

/** Every animated exercise, found by the same names the rest of the app uses. */
internal class MotionCatalog(val motions: List<Motion>) {
    private val byName = motions.associateBy { key(it.name) }

    fun find(exerciseName: String): Motion? = byName[key(exerciseName)]

    companion object {
        const val ASSET = "exercise-motions.json"
        private fun key(name: String) = strengthExerciseKey(newExerciseName(name))
        
        /** [machines] is what the file [Machine.ASSET] holds. */
        fun parse(json: String, machines: ByteArray): MotionCatalog {
            val models = Machine.parse(machines)
            return MotionCatalog(JSONArray(json).objects().map { Motion(it, models) })
        }
    }
}

private fun JSONArray.numbers() = List(length()) { getDouble(it) }
private fun JSONArray.strings() = List(length()) { getString(it) }
private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONArray.vec() = Vec(getDouble(0), getDouble(1), getDouble(2))
private fun JSONObject.fill(pose: Pose) = keys().forEach { pose.values[Joint.slot(it)] = getDouble(it) }

private fun anchor(name: String): Pair<Anchor, Boolean> = when (name) {
    "p" -> Anchor.P to true
    "m" -> Anchor.M to true
    "bar" -> Anchor.Bar to true
    "body" -> Anchor.Body to true
    else -> when (name.dropLast(1)) {
        "hand" -> Anchor.Hand
        "elbow" -> Anchor.Elbow
        "knee" -> Anchor.Knee
        "ankle" -> Anchor.Ankle
        "sh" -> Anchor.Shoulder
        "hip" -> Anchor.Hip
        "grip" -> Anchor.Grip
        "pull" -> Anchor.Pull
        else -> error("Unknown place $name")
    } to (name.last() == 'R')
}

/** "handR", ["handR", x, y, z] or [x, y, z]. */
private fun place(value: Any): Place {
    if (value is String) return anchor(value).let { Place(it.first, it.second, Vec(0.0, 0.0, 0.0)) }
    val list = value as JSONArray
    if (list.opt(0) !is String) return Place(Anchor.World, true, list.vec())
    val (anchor, right) = anchor(list.getString(0))
    if (anchor == Anchor.Pull) {
        return Place(anchor, right, Vec(list.getDouble(1), 0.0, 0.0), Vec(list.getDouble(2), list.getDouble(3), list.getDouble(4)))
    }
    return Place(anchor, right, Vec(list.optDouble(1, 0.0), list.optDouble(2, 0.0), list.optDouble(3, 0.0)))
}

private fun hold(value: Any?): Hold = when (value) {
    null, "over" -> Hold(Grip.Over)
    "under" -> Hold(Grip.Under)
    "neutral" -> Hold(Grip.Neutral)
    "flat" -> Hold(Grip.Flat)
    else -> Hold(Grip.Custom, (value as JSONArray).vec())
}

private fun palm(json: JSONObject, side: String): Vec =
    (json.optJSONArray(side) ?: json.optJSONArray("palm"))?.vec() ?: Vec(1.0, 0.0, 0.0)

private fun Map<String, Machine>.model(name: String) = requireNotNull(this[name]) { "Unknown machine $name" }

private fun machine(g: JSONObject, models: Map<String, Machine>) = MachineGear(
    machine = models.model(g.getString("mesh")),
    at = place(g.get("at")),
    pivot = g.optJSONArray("pivot")?.vec() ?: Vec(0.0, 0.0, 0.0),
    size = g.optDouble("k", 1.0),
    long = g.optDouble("long", 1.0),
    tall = g.optDouble("tall", 1.0),
    wide = g.optDouble("wide", 1.0),
    lean = g.optDouble("lean", 0.0),
    tilt = g.optDouble("tilt", 0.0),
    yaw = g.optDouble("yaw", 0.0),
    on = g.optString("on").takeIf(String::isNotEmpty)?.let { anchor(it).first },
    both = g.optBoolean("both"),
)

private fun gear(g: JSONObject, models: Map<String, Machine>): Gear {
    val axis = g.opt("axis")
    val disc = g.opt("disc")
    return Gear(
        rod = g.optJSONArray("rod")?.let { place(it.get(0)) to place(it.get(1)) },
        box = g.opt("box")?.let(::place),
        disc = disc?.let(::place),
        color = when (val c = g.optString("color")) {
            "" -> null
            else -> GearColor.entries.first { it.name.equals(c, ignoreCase = true) }
        },
        radius = g.optDouble("r", .02),
        width = g.optDouble("w", .04),
        size = g.optJSONArray("size")?.vec(),
        tilt = g.optDouble("tilt", 0.0),
        yaw = g.optDouble("yaw", 0.0),
        on = g.optString("on").takeIf(String::isNotEmpty)?.let { anchor(it).first },
        axisHand = (axis as? String)?.let(::place),
        axis = (axis as? JSONArray)?.vec() ?: Vec(0.0, 0.0, 1.0),
        shift = g.optDouble("shift", 0.0),
        both = g.optBoolean("both"),
        held = g.optBoolean("held"),
        ride = g.optBoolean("ride"),
        skin = g.optString("skin").takeIf(String::isNotEmpty)?.let(models::model),
    )
}

internal object BodySize {
    const val THIGH = .44
    const val SHIN = .43
    const val SPINE = .5
    const val UPPER = .295
    const val FORE = .325
    const val HIP = .095
    const val SHOULDER = .227
}

