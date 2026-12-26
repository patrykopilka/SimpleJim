package com.simplejim.tracker.motion

/** The parts of the body that muscles are laid on. */
internal enum class BodyPart {
    Trunk, Neck,

    /** The upper arm as the shoulder sees it, and as the elbow sees it. */
    ArmTop, Arm,

    /** The bend of the elbow, from 0 on the side of the upper arm to 1 on the side of the forearm. */
    Elbow,

    /** The back of the elbow, from the end of the triceps at 0 round to the point of the elbow at 1. */
    ElbowPoint,

    /** The forearm, and the same without the turn that the hand gives it. */
    Forearm, Ulna,
    Thigh, Shin,

    /** The front of the knee and the heel. Places on them are in metres, up from the kneecap and down from the ankle. */
    Knee, Heel,

    /** The top of the shoulder blade, and the same as the traps see it. Places on them are in metres, upwards. */
    Blade, BladeTip,
}

/** A point on the body: how far along the part it is, the angle round it, and the height above it in metres. */
internal class SkinPoint(val part: BodyPart, val along: Double, degrees: Double, val lift: Double) {
    val angle = degrees * DEGREES
}

/** A joint a muscle slides over, and how large that joint is. */
internal class Ball(val joint: Anchor, val size: Double)

/** With the hip fully bent the joint under a muscle lies this far further [back] and [down], and is this much [smaller]. */
internal class Seat(val back: Double, val down: Double, val smaller: Double)

/** How much a muscle spreads towards an arm straight up, and towards an arm behind the body. */
internal class Fan(val high: Double, val back: Double = 0.0)

/**
 * A muscle over the upper arm stays [ball] metres away from the bone, down to [down] of its length. [first] and [last]
 * are how much nearer its two edges lie.
 */
internal class OverArm(val ball: Double, val down: Double, val first: Double = 0.0, val last: Double = 0.0)

/**
 * A muscle round the shoulder joint stays [ball] metres away from it, on the side of the arm at angle [first] for one
 * edge to [last] for the other.
 */
internal class RoundJoint(val ball: Double, val first: Double, val last: Double)

/**
 * A muscle over the front of the hip lies [above] metres above belly and thigh. From a bend of [from] degrees on, the
 * fold swallows it, as far as [down] along the thigh.
 */
internal class HipFold(val above: Double, val from: Double, val down: Double = .5)

/**
 * Fibres pulled tight over the shoulder. They stay [ball] metres away from the joint and pass over the side of the arm
 * at angle [first] to [last]. [short] is how much the shortest way counts next to that. [quarter], [half] and [three]
 * are how much wider the strip is on the way, [liftFirst] and [liftLast] extra distance from the bone, and [cut] is how
 * far the way cuts the corner.
 */
internal class Strings(
    val ball: Double, val first: Double, val last: Double, val short: Double, private val quarter: Double,
    private val half: Double, private val three: Double, val liftFirst: Double, val liftLast: Double, val cut: Double = 0.0,
) {
    val wider = doubleArrayOf(0.0, quarter, half, three, 0.0)

    /** These numbers with [part] of those of [more] added. */
    fun plus(more: Strings, part: Double) = Strings(
        ball + more.ball * part, first + more.first * part, last + more.last * part, short + more.short * part,
        quarter + more.quarter * part, half + more.half * part, three + more.three * part,
        liftFirst + more.liftFirst * part, liftLast + more.liftLast * part, cut + more.cut * part,
    )
}

/** Another place for the row with this number. It takes it as the elbow, the hip or the ankle bends. */
internal class Bent(val row: Int, val to: SkinRow)

/**
 * One muscle as a strip of fibres, from where it starts to where it ends. Each row goes from one edge to the other.
 * [height] is how far the belly stands out in metres, and [fibres] how many bundles lie side by side. [pen] is how
 * steeply they slant, where 2 means a feather. [start] and [end] are how much of the strip is tendon.
 */
internal class Strip(
    val muscle: Muscle?, val height: Double, val fibres: Int, vararg val rows: SkinRow,
    val pen: Double = 0.0, val start: Double = .06, val end: Double = .1,
    /** The limbs that push this muscle out of the way. */
    val yields: List<BodyPart> = emptyList(),
    val balls: List<Ball> = emptyList(),
    val seat: Seat? = null,
    /** How much smaller the joint is for the first and for the last row. */
    val tuck: Double = 0.0, val dive: Double = 0.0,
    /** How far the last row but one moves down the thigh when the knee bends. */
    val slide: Double = 0.0,
    /** Its end stays this far above the shoulder joint. */
    val above: Double = 0.0,
    /** The height it keeps over the plain trunk. */
    val ribs: Double = 0.0,
    /** How far its rows are spread evenly along the way. */
    val even: Double = 0.0,
    /** How fast it thickens as it shortens, when that is not the usual way. */
    val swell: Double = 0.0,
    /** How far down the arm the sides in [string] are taken, so that they turn with the elbow part of the way. */
    val follow: Double = 0.0,
    /** How far the first fibre cuts the corner with the arm straight forward. */
    val fore: Double = 0.0,
    /** Pulls straight instead of following every hollow. */
    val taut: Boolean = false,
    /** Lies flat under a forearm or a barbell that rests on it. */
    val pressed: Boolean = false,
    /** Runs through the bend of the elbow, so the fold there does not press it flat. */
    val crook: Boolean = false,
    /** Wraps round the body, so it needs a finer mesh. */
    val broad: Boolean = false,
    val fan: Fan? = null, val over: OverArm? = null, val round: RoundJoint? = null, val fold: HipFold? = null,
    val string: Strings? = null,
    /** What is added to [string] with the arm straight up. */
    val raise: Strings? = null,
    /** Where the three rows between the two ends lie with the arm straight up. */
    val high: List<SkinRow> = emptyList(),
    val bent: List<Bent> = emptyList(),
    /** A short, blocky muscle, such as the abs. */
    val box: Boolean = false,
    /** Its outside faces up. */
    val up: Boolean = false,
    val tendon: Boolean = false,
    /** Lies mostly under another muscle, so the close-up does not aim at it. */
    val deep: Boolean = false,
) {
    /** The part of the body the middle of the strip lies on. */
    val own = rows[rows.size / 2].first.part

    /** The row nearest to line [i] of the net. */
    fun rowAt(i: Int) = rows[(i * (rows.size - 1) / (Lifter.POINTS - 1.0) + .5).toInt()]
}

private fun T(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Trunk, along, degrees, lift)
private fun N(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Neck, along, degrees, lift)
private fun U(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.ArmTop, along, degrees, lift)
private fun A(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Arm, along, degrees, lift)
private fun F(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Forearm, along, degrees, lift)
private fun O(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Ulna, along, degrees, lift)
private fun H(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Thigh, along, degrees, lift)
private fun S(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Shin, along, degrees, lift)
private fun E(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Elbow, along, degrees, lift)
private fun W(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.ElbowPoint, along, degrees, lift)
private fun P(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Knee, along, degrees, lift)
private fun Q(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Heel, along, degrees, lift)
private fun J(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.BladeTip, along, degrees, lift)
private fun G(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Blade, along, degrees, lift)

/**
 * Every muscle on one side of the body. Angles: 0 is the front, 90 the outside, 180 the back and -90 the inside.
 * Written by tools/muscles.js from the web version's table.
 */
internal val STRIPS: List<Strip> = listOf(
    // sheath
    Strip(
        null, .003, 7,
        SkinRow(T(.496, -4.0, .002), T(.496, 7.0, .001)),
        SkinRow(T(.465, -4.0, .002), T(.465, 6.0, .001)),
        SkinRow(T(.425, -3.0, .002), T(.425, 6.0, .001)),
        SkinRow(T(.37, -3.0, .003), T(.37, 7.0, .002)),
        SkinRow(T(.305, -1.5, .004), T(.305, 2.0, .004)),
        start = .4, end = .4,
    ),
    // chest
    Strip(
        Muscle.Chest, .02, 28,
        SkinRow(T(.441, 2.0), T(.306, 8.0)),
        SkinRow(T(.442, 25.0), T(.3, 36.0)),
        SkinRow(T(.439, 57.0), T(.33, 70.0)),
        SkinRow(U(.08, 34.0, .01), U(.3, -60.0, .012)),
        SkinRow(U(.14, 60.0, .006), U(.32, 22.0, .014)),
        start = .03, end = .18, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), taut = true,
        fan = Fan(.32), over = OverArm(.066, .35, 0.0, .011),
    ),
    // upperChest
    Strip(
        Muscle.UpperChest, .018, 14,
        SkinRow(T(.486, 6.0), T(.436, 2.0)),
        SkinRow(T(.488, 32.0), T(.43, 32.0, .002)),
        SkinRow(T(.48, 58.0), T(.42, 62.0, .003)),
        SkinRow(U(.08, 60.0, .006), U(.15, 30.0, .008)),
        start = .05, end = .2, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), taut = true,
        fan = Fan(.32), over = OverArm(.058, .3, .014, 0.0),
    ),
    // tendon
    Strip(
        null, .002, 16,
        SkinRow(T(.362, -5.0, .003), T(.378, 72.0, .004)),
        SkinRow(T(.3, -5.0, .003), T(.318, 58.0, .004)),
        SkinRow(T(.238, -5.0, .001), T(.238, 41.0, .001)),
        SkinRow(T(.186, -5.0, .001), T(.186, 40.0, .001)),
        SkinRow(T(.132, -5.0, .001), T(.132, 38.0, .001)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .002, 16,
        SkinRow(T(.17, -5.0, .001), T(.17, 38.0, .001)),
        SkinRow(T(.125, -5.0, .001), T(.125, 34.0, .001)),
        SkinRow(T(.08, -5.0, .001), T(.08, 27.0, .001)),
        SkinRow(T(.035, -5.0, .001), T(.035, 18.0, .001)),
        SkinRow(T(-.006, -6.0, .001), T(.002, 11.0, .001)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // core
    Strip(
        Muscle.Core, .013, 9,
        SkinRow(T(.334, 5.7, .0005), T(.336, 34.0, .0005)),
        SkinRow(T(.31625, 2.25, .003), T(.3195, 38.75, .003)),
        SkinRow(T(.2985, 1.88, .003), T(.303, 39.1, .003)),
        SkinRow(T(.28075, 2.35, .003), T(.2865, 38.25, .003)),
        SkinRow(T(.263, 5.9, .0005), T(.27, 33.0, .0005)),
        start = .1, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .013, 9,
        SkinRow(T(.2595, 5.9, .0005), T(.2665, 33.0, .0005)),
        SkinRow(T(.245, 2.375, .003), T(.25175, 38.0, .003)),
        SkinRow(T(.2305, 1.93, .003), T(.237, 38.6, .003)),
        SkinRow(T(.216, 2.325, .003), T(.22225, 38.0, .003)),
        SkinRow(T(.2015, 5.8, .0005), T(.2075, 33.0, .0005)),
        start = .1, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        SkinRow(T(.198, 5.8, .0005), T(.204, 33.0, .0005)),
        SkinRow(T(.183875, 2.275, .003), T(.189125, 37.75, .003)),
        SkinRow(T(.16975, 1.83, .003), T(.17425, 38.1, .003)),
        SkinRow(T(.155625, 2.225, .003), T(.159375, 37.25, .003)),
        SkinRow(T(.1415, 5.7, .0005), T(.1445, 32.0, .0005)),
        start = .1, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        SkinRow(T(.138, 5.7, .0005), T(.141, 32.0, .0005)),
        SkinRow(T(.1035, 1.875, .003), T(.10575, 30.0, .003)),
        SkinRow(T(.069, 1.13, .003), T(.0705, 23.6, .003)),
        SkinRow(T(.0345, 1.225, .003), T(.03525, 16.0, .003)),
        SkinRow(T(0.0, 1.6, .0005), T(0.0, 8.0, .0005)),
        start = .1, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // sheath
    Strip(
        null, .004, 14,
        SkinRow(T(.185, 34.0, -.002), T(.1, 88.0, -.003)),
        SkinRow(T(.1, 22.0, .001), T(.066, 72.0, .001)),
        SkinRow(T(.04, 12.0, .001), T(.012, 48.0, .001)),
        SkinRow(T(-.03, 3.0, .001), T(-.035, 42.0, .001)),
        SkinRow(T(-.072, 8.0, .003), T(-.071, 120.0, .003)),
        start = .5,
    ),
    // core
    Strip(
        Muscle.Core, .013, 26,
        SkinRow(T(.365, 80.0), T(.205, 154.0), T(.275, 106.0)),
        SkinRow(T(.335, 48.0), T(.175, 152.0), T(.235, 94.0)),
        SkinRow(T(.26, 40.0), T(.145, 150.0), T(.18, 90.0)),
        SkinRow(T(.185, 37.0), T(.122, 149.0), T(.125, 87.0)),
        SkinRow(T(.13, 36.0), T(.1, 146.0, -.001), T(.074, 78.0)),
        start = .05, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 8,
        SkinRow(T(.406, 126.0, -.007), T(.384, 126.0, -.007)),
        SkinRow(T(.408, 109.0, -.005), T(.38, 111.0, -.005)),
        SkinRow(T(.38438, 84.64, .0025), T(.35238, 86.64, .0025)),
        SkinRow(T(.36014, 64.92, .004), T(.33514, 66.92, .004)),
        SkinRow(T(.336, 51.0, .001), T(.33, 53.0, .001)),
        start = .05, end = .08, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 8,
        SkinRow(T(.3795, 126.0, -.007), T(.3575, 126.0, -.007)),
        SkinRow(T(.3815, 109.0, -.005), T(.3535, 111.0, -.005)),
        SkinRow(T(.35872, 87.58, .0025), T(.32672, 89.58, .0025)),
        SkinRow(T(.33516, 70.24, .004), T(.31016, 72.24, .004)),
        SkinRow(T(.3115, 58.0, .001), T(.3055, 60.0, .001)),
        start = .05, end = .08, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 8,
        SkinRow(T(.353, 126.0, -.007), T(.331, 126.0, -.007)),
        SkinRow(T(.355, 109.0, -.005), T(.327, 111.0, -.005)),
        SkinRow(T(.33306, 90.52, .0025), T(.30106, 92.52, .0025)),
        SkinRow(T(.31018, 75.56, .004), T(.28518, 77.56, .004)),
        SkinRow(T(.287, 65.0, .001), T(.281, 67.0, .001)),
        start = .05, end = .08, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 8,
        SkinRow(T(.3265, 126.0, -.007), T(.3045, 126.0, -.007)),
        SkinRow(T(.3285, 109.0, -.005), T(.3005, 111.0, -.005)),
        SkinRow(T(.3074, 93.46, .0025), T(.2754, 95.46, .0025)),
        SkinRow(T(.2852, 80.88, .004), T(.2602, 82.88, .004)),
        SkinRow(T(.2625, 72.0, .001), T(.2565, 74.0, .001)),
        start = .05, end = .08, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 8,
        SkinRow(T(.3, 126.0, -.007), T(.278, 126.0, -.007)),
        SkinRow(T(.302, 109.0, -.005), T(.274, 111.0, -.005)),
        SkinRow(T(.28174, 96.4, .0025), T(.24974, 98.4, .0025)),
        SkinRow(T(.26022, 86.2, .004), T(.23522, 88.2, .004)),
        SkinRow(T(.238, 79.0, .001), T(.232, 81.0, .001)),
        start = .05, end = .08, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .004, 18,
        SkinRow(T(.465, 104.0, .001), T(.345, 110.0, .001)),
        SkinRow(T(.458, 92.0, .002), T(.334, 97.0, .002)),
        SkinRow(T(.45, 77.0, .002), T(.32, 80.0, .002)),
        SkinRow(T(.425, 60.0, .002), T(.303, 58.0, .002)),
        SkinRow(T(.39, 42.0), T(.286, 36.0, .001)),
        start = .1, end = .3,
    ),
    // sheath
    Strip(
        null, .003, 8,
        SkinRow(T(.34, 183.0, .001), T(.34, 177.0, .001)),
        SkinRow(T(.2, 183.0, .004), T(.2, 173.0, .002)),
        SkinRow(T(.07, 184.0, .005), T(.07, 167.0, .002)),
        SkinRow(T(-.025, 186.0, .005), T(-.025, 161.0, .003)),
        SkinRow(T(-.0735, 190.0, .008), T(-.0725, 160.0, .008)),
        start = .3, end = .6,
    ),
    // lower
    Strip(
        Muscle.Lower, .016, 10,
        SkinRow(T(.32, 178.0), T(.32, 165.0)),
        SkinRow(T(.22, 177.0), T(.21, 154.0)),
        SkinRow(T(.12, 176.5), T(.11, 151.0)),
        SkinRow(T(.035, 177.0, .001), T(.04, 158.0, .001)),
        SkinRow(T(-.03, 178.0, .002), T(-.02, 170.0, .002)),
        start = .1, end = .3, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // back
    Strip(
        Muscle.Back, .02, 32,
        SkinRow(T(.37, 170.0, .005), T(.065, 164.0, .004)),
        SkinRow(T(.384, 140.0, .008), T(.145, 124.0, .006)),
        SkinRow(T(.408, 113.0, .001), T(.3, 86.0, .001)),
        SkinRow(U(.12, 222.0, -.012), U(.25, 296.0, -.013)),
        start = .09, end = .05, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), ribs = .003,
        even = .6, fan = Fan(0.0, .8), round = RoundJoint(.054, 222.0, 262.0),
    ),
    // back
    Strip(
        Muscle.Back, .016, 9,
        SkinRow(T(.386, 168.0, -.004), T(.346, 170.0, -.006)),
        SkinRow(T(.418, 129.0, .004), T(.366, 113.0, .001)),
        SkinRow(U(.1, 180.0, -.012), U(.16, 229.0, -.012)),
        start = .03, end = .15, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), ribs = .004,
        even = 1.0, round = RoundJoint(.053, 192.0, 228.0),
    ),
    // back
    Strip(
        Muscle.Back, .015, 15,
        SkinRow(T(.446, 162.0), T(.352, 158.0, -.004)),
        SkinRow(T(.464, 136.0, -.001), T(.392, 131.0)),
        SkinRow(U(.02, 140.0, -.002), U(.18, 182.0, -.004)),
        start = .015, end = .18, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), ribs = .004,
        even = 1.0, round = RoundJoint(.047, 160.0, 190.0),
    ),
    // traps
    Strip(
        Muscle.Traps, .012, 18,
        SkinRow(T(.45, 180.5, .001), T(.25, 180.0, .003)),
        SkinRow(T(.45, 162.0, .004), T(.335, 166.0, .007)),
        SkinRow(T(.464, 134.0, .008), T(.438, 144.0, .01)),
        start = .12,
    ),
    // traps
    Strip(
        Muscle.Traps, .014, 12,
        SkinRow(T(.53, 181.0, .004), T(.43, 180.0)),
        SkinRow(T(.518, 159.0, -.001), T(.436, 170.0, -.001), T(.476, 167.5, .002)),
        SkinRow(T(.507, 143.0, .014), T(.443, 156.0)),
        SkinRow(T(.503, 117.0, .048), T(.448, 142.0), T(.474, 129.5, .013)),
        SkinRow(J(.046, 168.0, .003), T(.452, 130.0, .002)),
        start = .14, above = .051,
    ),
    // traps
    Strip(
        Muscle.Traps, .012, 15,
        SkinRow(N(1.14, 136.0, .002), N(1.14, 181.0, .002)),
        SkinRow(N(.82, 118.0, .003), N(.3, 181.0, .003)),
        SkinRow(N(.52, 92.0, .02), T(.507, 152.0, .013)),
        SkinRow(T(.526, 77.0, .094), T(.488, 124.0, .038)),
        SkinRow(J(.049, 70.0, .004), J(.044, 150.0, .004)),
        start = .05, above = .056, up = true,
    ),
    // neck
    Strip(
        null, .011, 7,
        SkinRow(N(1.26, 80.0), N(1.26, 106.0)),
        SkinRow(N(.6, 58.0, .006), N(.6, 92.0, .006)),
        SkinRow(T(.52, 20.0, .008), T(.518, 56.0, .008)),
        SkinRow(T(.492, 5.0, .005), T(.49, 30.0, .006)),
        start = .1, end = .14, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // neck
    Strip(
        null, .008, 11,
        SkinRow(N(1.26, 98.0, -.002), N(1.26, 146.0, -.002)),
        SkinRow(N(.6, 78.0), N(.6, 124.0)),
        SkinRow(T(.522, 46.0, .004), T(.526, 112.0, .005)),
        SkinRow(T(.5, 36.0, .003), T(.495, 108.0, .006)),
        SkinRow(T(.472, 32.0, -.005), T(.455, 100.0, -.002)),
        start = .04, end = .06, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // neck
    Strip(
        null, .005, 6,
        SkinRow(N(.8, 5.0), N(.8, 48.0)),
        SkinRow(N(.45, 4.0), N(.45, 42.0)),
        SkinRow(T(.505, 3.0, .003), T(.508, 26.0, .004)),
        start = .1,
    ),
    // glutes
    Strip(
        Muscle.Glutes, .035, 42,
        SkinRow(T(.115, 148.0), T(-.066, 174.0, .001)),
        SkinRow(T(.078, 118.0), T(-.074, 172.0, .006)),
        SkinRow(H(.05, 80.0), H(.18, 198.0, -.002)),
        SkinRow(H(.2, 95.0, -.002), H(.38, 138.0, -.014)),
        end = .16, balls = listOf(Ball(Anchor.Hip, .102)), even = 1.0, broad = true, seat = Seat(.018, .01, .016),
        bent = listOf(
            Bent(1, SkinRow(
                T(.078, 118.0), T(.036, 131.0, .006), T(-.018, 140.0, .026), T(-.091, 107.0, .03), T(-.071, 3.0, .007),
            )),
            Bent(2, SkinRow(
                H(.08, 64.0), H(.06, 102.0, .006), H(.045, 140.0, .01), H(.055, 182.0, .01), H(.1, 214.0, .001),
            )),
        ),
    ),
    // glutes
    Strip(
        Muscle.Glutes, .015, 18,
        SkinRow(T(.108, 138.0, -.002), T(.094, 67.0)),
        SkinRow(T(.06, 118.0), T(.05, 68.0)),
        SkinRow(H(.08, 100.0, -.004), H(.04, 70.0, -.004)),
        start = .08, end = .24, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
        balls = listOf(Ball(Anchor.Hip, .09)), dive = .016,
    ),
    // hip
    Strip(
        null, .012, 10,
        SkinRow(T(.092, 74.0, -.006), T(.08, 54.0, -.01)),
        SkinRow(H(.14, 89.0, .008), H(.1, 46.0, .013)),
        SkinRow(H(.5, 104.0, .007), H(.48, 90.0, .021)),
        end = .5,
        bent = listOf(
            Bent(0, SkinRow(T(.06, 82.0, -.02), T(.05, 62.0, -.022))),
            Bent(1, SkinRow(H(.15, 92.0, .006), H(.13, 56.0, .001))),
        ),
    ),
    // hip
    Strip(
        null, .008, 16,
        SkinRow(T(.07, 56.0), T(0.0, 22.0)),
        SkinRow(H(.38, 8.0, -.008), H(.32, -24.0, -.012)),
        start = .04, fold = HipFold(-.004, 80.0),
    ),
    // quads
    Strip(
        Muscle.Quads, .022, 17,
        SkinRow(T(.066, 63.0, .004), T(.056, 49.0, .003)),
        SkinRow(H(.17, 29.0, .003), H(.17, -4.0, .001)),
        SkinRow(H(.5, 27.0, .005), H(.5, -25.0, .005)),
        SkinRow(H(.87, 15.0, .008), H(.87, -15.0, .008)),
        SkinRow(P(.022, 16.0, .002), P(.022, -16.0, .002)),
        pen = 2.0, start = .1, end = .24, balls = listOf(Ball(Anchor.Hip, .094), Ball(Anchor.Knee, .059)),
        tuck = .05, dive = .007, slide = .034,
    ),
    // quads
    Strip(
        Muscle.Quads, .023, 23,
        SkinRow(H(-.04, 100.0), H(0.0, 18.0, .002)),
        SkinRow(H(.32, 110.0), H(.3, 13.0)),
        SkinRow(H(.69, 98.0), H(.69, 10.0)),
        SkinRow(H(.87, 80.0, .003), H(.9, 6.0, .006)),
        SkinRow(P(.004, 42.0, .002), P(.016, 4.0, .002)),
        pen = .9, start = .12, end = .18, balls = listOf(Ball(Anchor.Knee, .057)), dive = .007, slide = .03,
    ),
    // quads
    Strip(
        Muscle.Quads, .025, 17,
        SkinRow(H(.3, -34.0, -.004), H(.26, -12.0, -.004)),
        SkinRow(H(.5, -64.0), H(.48, -14.0)),
        SkinRow(H(.71, -108.0), H(.71, -12.0)),
        SkinRow(H(.87, -114.0, .001), H(.9, -6.0, .006)),
        SkinRow(P(-.004, -48.0, .002), P(.016, -4.0, .002)),
        pen = -1.0, start = .1, end = .16, balls = listOf(Ball(Anchor.Knee, .057)), dive = .007, slide = .03,
    ),
    // hip
    Strip(
        null, .009, 5,
        SkinRow(T(.082, 58.0), T(.072, 47.0)),
        SkinRow(H(.14, 0.0, -.005), H(.105, -24.0, -.011)),
        SkinRow(H(.42, -50.0, .005), H(.39, -64.0, .005)),
        SkinRow(H(.8, -100.0, .002), H(.78, -115.0, .002)),
        SkinRow(S(.06, -48.0, -.005), S(.115, -66.0, -.005)),
        end = .14, fold = HipFold(.015, 85.0),
        bent = listOf(
            Bent(0, SkinRow(T(.045, 60.0, -.008), T(.035, 49.0, -.008))),
        ),
    ),
    // adductors
    Strip(
        Muscle.Adductors, .02, 19,
        SkinRow(T(-.066, 24.0, -.001), T(-.069, 172.0, -.004)),
        SkinRow(H(.1, -40.0), H(.12, -152.0)),
        SkinRow(H(.52, -56.0), H(.52, -126.0)),
        SkinRow(H(.76, -88.0), H(.77, -112.0)),
        start = .08, end = .2,
    ),
    // adductors
    Strip(
        Muscle.Adductors, .014, 10,
        SkinRow(T(-.048, 5.0, -.007), T(-.012, 16.0, -.007)),
        SkinRow(H(.24, -66.0, .007), H(.17, -18.0, -.001)),
        SkinRow(H(.5, -54.0, .003), H(.47, -20.0, -.007)),
        start = .13, end = .04, balls = listOf(Ball(Anchor.Hip, .08)),
    ),
    // adductors
    Strip(
        Muscle.Adductors, .009, 6,
        SkinRow(T(-.068, 60.0, -.01), T(-.07, 120.0, -.01)),
        SkinRow(H(.14, -106.0), H(.14, -132.0)),
        SkinRow(H(.54, -108.0), H(.54, -128.0)),
        SkinRow(H(.82, -106.0), H(.82, -124.0)),
        SkinRow(S(.065, -64.0, -.005), S(.12, -80.0, -.005)),
        end = .42,
    ),
    // hams
    Strip(
        Muscle.Hams, .008, 10,
        SkinRow(H(.24, 122.0, -.002), H(.24, 206.0, -.002)),
        SkinRow(H(.66, 104.0), H(.66, 226.0, .002)),
        SkinRow(H(.89, 80.0, .003), H(.88, 230.0, .002)),
        SkinRow(S(.11, 64.0, -.003), S(.06, 226.0)),
        start = .1, end = .2,
    ),
    // hams
    Strip(
        Muscle.Hams, .022, 16,
        SkinRow(T(-.062, 158.0, -.003), T(-.045, 138.0, -.002)),
        SkinRow(H(.22, 182.0, .002), H(.24, 116.0, -.002)),
        SkinRow(H(.6, 180.0), H(.62, 112.0)),
        SkinRow(H(.84, 146.0, .004), H(.82, 112.0, .006)),
        SkinRow(S(.15, 108.0, .002), S(.09, 102.0, .005)),
        pen = .7, start = .08, end = .38,
    ),
    // hams
    Strip(
        Muscle.Hams, .021, 15,
        SkinRow(T(-.062, 156.0, -.003), T(-.067, 174.0, -.004)),
        SkinRow(H(.22, 178.0, .002), H(.22, 236.0, .002)),
        SkinRow(H(.6, 180.0), H(.62, 246.0)),
        SkinRow(H(.85, 214.0), H(.85, 254.0)),
        SkinRow(S(.13, 262.0, -.004), S(.07, 286.0, -.004)),
        pen = -.5, start = .08, end = .4,
    ),
    // tendon
    Strip(
        null, .004, 8,
        SkinRow(H(-.04, 66.0, .006), H(-.04, 126.0, .006)),
        SkinRow(H(.14, 78.0, .015), H(.16, 118.0, .012)),
        SkinRow(H(.5, 90.0, .021), H(.5, 111.0, .008)),
        SkinRow(H(.9, 76.0, .01), H(.9, 100.0, .006)),
        SkinRow(S(.1, 34.0), S(.14, 72.0)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .004, 16,
        SkinRow(H(.96, 18.0, -.008), H(.82, 122.0)),
        SkinRow(P(.014, 10.0), P(.014, 128.0, .005)),
        SkinRow(P(-.02, 5.0), P(-.02, 128.0, .004)),
        SkinRow(S(.165, 2.0, -.003), S(.14, 116.0, -.003)),
        start = 0.0, end = 0.0, balls = listOf(Ball(Anchor.Knee, .054)), tuck = .012, tendon = true,
    ),
    // tendon
    Strip(
        null, .004, 16,
        SkinRow(H(.96, -18.0, -.008), H(.74, -124.0)),
        SkinRow(P(.014, -10.0), P(.014, -126.0, .009)),
        SkinRow(P(-.02, -5.0), P(-.02, -126.0, .009)),
        SkinRow(S(.165, -2.0, -.003), S(.165, -118.0, -.003)),
        start = 0.0, end = 0.0, balls = listOf(Ball(Anchor.Knee, .054)), tuck = .012, tendon = true,
    ),
    // tendon
    Strip(
        null, .006, 7,
        SkinRow(P(-.008, 24.0, -.006), P(-.008, -24.0, -.006)),
        SkinRow(P(-.03, 23.0, .004), P(-.03, -23.0, .004)),
        SkinRow(S(.08, 18.0, .003), S(.08, -18.0, .003)),
        SkinRow(S(.19, 12.0, .001), S(.19, -13.0, .001)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // calves
    Strip(
        Muscle.Calves, .024, 18,
        SkinRow(H(.96, 146.0), H(.96, 178.0)),
        SkinRow(S(.1, 116.0), S(.1, 181.0)),
        SkinRow(S(.26, 105.0), S(.27, 182.0)),
        SkinRow(S(.43, 114.0, .002), S(.45, 181.0, .003)),
        SkinRow(S(.525, 134.0, .003), S(.55, 176.0, .003), S(.568, 157.0, .005)),
        pen = .8, start = .08, end = .15,
        bent = listOf(
            Bent(2, SkinRow(S(.22, 101.0, .001), S(.23, 182.0, .001))),
            Bent(3, SkinRow(S(.355, 107.0, .003), S(.37, 182.0, .004))),
            Bent(4, SkinRow(S(.445, 130.0, .004), S(.47, 178.0, .004), S(.49, 156.0, .005))),
        ),
    ),
    // calves
    Strip(
        Muscle.Calves, .027, 19,
        SkinRow(H(.96, 214.0), H(.96, 182.0)),
        SkinRow(S(.1, 243.0), S(.1, 179.0)),
        SkinRow(S(.28, 256.0), S(.29, 178.0)),
        SkinRow(S(.475, 246.0, .002), S(.49, 179.0, .003)),
        SkinRow(S(.575, 228.0, .003), S(.595, 184.0, .003), S(.613, 204.0, .005)),
        pen = -.8, start = .08, end = .14,
        bent = listOf(
            Bent(2, SkinRow(S(.24, 260.0, .001), S(.25, 178.0, .001))),
            Bent(3, SkinRow(S(.39, 253.0, .003), S(.41, 178.0, .004))),
            Bent(4, SkinRow(S(.495, 232.0, .004), S(.515, 182.0, .004), S(.535, 205.0, .005))),
        ),
    ),
    // calves
    Strip(
        Muscle.Calves, .013, 9,
        SkinRow(S(.07, 92.0), S(.07, 126.0)),
        SkinRow(S(.4, 94.0), S(.4, 150.0)),
        SkinRow(S(.64, 103.0), S(.64, 170.0)),
        SkinRow(S(.97, 128.0, -.004), S(.97, 174.0, -.004)),
        pen = .5, start = .1, end = .36,
    ),
    // calves
    Strip(
        Muscle.Calves, .012, 9,
        SkinRow(S(.1, 284.0), S(.1, 240.0)),
        SkinRow(S(.4, 286.0), S(.4, 214.0)),
        SkinRow(S(.64, 280.0), S(.64, 190.0)),
        SkinRow(S(.97, 236.0, -.004), S(.97, 186.0, -.004)),
        pen = -.5, start = .1, end = .36,
    ),
    // calves
    Strip(
        Muscle.Calves, .007, 6,
        SkinRow(S(.46, 288.0), S(.46, 262.0)),
        SkinRow(S(.66, 294.0), S(.66, 246.0)),
        SkinRow(S(.82, 288.0), S(.82, 218.0)),
        SkinRow(S(.98, 288.0, -.004), S(.98, 240.0, -.004)),
        start = .1, end = .3,
    ),
    // tendon
    Strip(
        null, .006, 9,
        SkinRow(S(.36, 138.0, .002), S(.38, 222.0, .002)),
        SkinRow(S(.56, 146.0, .005), S(.58, 213.0, .005)),
        SkinRow(S(.8, 164.0, .003), S(.8, 196.0, .003)),
        SkinRow(S(1.0, 165.0, .0065), S(1.0, 195.0, .0065)),
        SkinRow(Q(.036, 156.0, .0005), Q(.036, 204.0, .0005)),
        start = 0.0, end = 0.0, tendon = true,
        bent = listOf(
            Bent(2, SkinRow(S(.74, 160.0, .001), S(.74, 200.0, .001), S(.74, 180.0, .005))),
            Bent(3, SkinRow(S(.93, 158.0, .003), S(.93, 202.0, .003), S(.93, 180.0, .01))),
        ),
    ),
    // tendon
    Strip(
        null, .003, 3,
        SkinRow(S(.05, 0.0, .002), S(.05, -76.0, .002)),
        SkinRow(S(.3, -2.0, .002), S(.3, -80.0, .002)),
        SkinRow(S(.6, -2.0, .002), S(.6, -72.0, .002)),
        SkinRow(S(.98, -10.0, -.002), S(.98, -78.0, -.002)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // shins
    Strip(
        Muscle.Shins, .012, 9,
        SkinRow(S(.06, 2.0), S(.06, 36.0)),
        SkinRow(S(.26, -6.0), S(.26, 42.0)),
        SkinRow(S(.56, -9.0), S(.56, 30.0)),
        SkinRow(S(.98, -28.0, -.005), S(.98, 0.0, -.005)),
        pen = .5, end = .3,
    ),
    // shins
    Strip(
        Muscle.Shins, .01, 7,
        SkinRow(S(.06, 32.0), S(.06, 62.0)),
        SkinRow(S(.32, 36.0), S(.32, 74.0)),
        SkinRow(S(.62, 24.0), S(.62, 74.0)),
        SkinRow(S(.98, -2.0, -.005), S(.98, 44.0, -.005)),
        pen = .4, start = .08, end = .3,
    ),
    // shins
    Strip(
        Muscle.Shins, .01, 7,
        SkinRow(S(.06, 58.0), S(.06, 104.0)),
        SkinRow(S(.33, 66.0), S(.33, 106.0)),
        SkinRow(S(.64, 62.0), S(.64, 114.0)),
        SkinRow(S(.97, 80.0, -.005), S(.97, 126.0, -.005)),
        pen = .4, start = .08, end = .3,
    ),
    // rearDelt
    Strip(
        Muscle.RearDelt, .022, 14,
        SkinRow(T(.458, 142.0, .005), G(.046, 166.0, -.0015)),
        SkinRow(U(.56, 99.0, .01), U(.56, 89.0, .005)),
        end = .14, yields = listOf(BodyPart.Arm), follow = .15,
        string = Strings(.058, 184.0, 130.0, .4, .006, .01, .006, .006, .005),
        high = listOf(
            SkinRow(J(-.016, 173.0, .022), J(.092, 186.0, .034), J(.042, 172.0, .037)),
            SkinRow(U(.14, -176.0, .01), U(.252, -264.0, .031), U(.179, -213.0, .018)),
            SkinRow(U(.348, 134.0, .012), U(.414, 80.0, .02), U(.369, 105.0, .017)),
        ),
    ),
    // frontDelt
    Strip(
        Muscle.FrontDelt, .022, 14,
        SkinRow(T(.486, 57.0, .006), G(.046, 45.0)),
        SkinRow(U(.53, 73.0, .01), U(.53, 89.0, .007)),
        start = .05, end = .14, yields = listOf(BodyPart.Arm), fore = .6, pressed = true,
        string = Strings(.054, 26.0, 68.0, .9, .006, .01, .004, .001, .001),
        high = listOf(
            SkinRow(J(.016, -24.0, .014), J(.084, -70.0, .019), J(.068, -46.0, .047)),
            SkinRow(U(.179, -6.0, .007), U(.244, 53.0, .04), U(.234, 24.0, .031)),
            SkinRow(U(.394, 3.0), U(.401, 46.0, .033), U(.401, 23.0, .022)),
        ),
    ),
    // sideDelt
    Strip(
        Muscle.SideDelt, .021, 16,
        SkinRow(G(.046, 24.0), G(.046, 146.0)),
        SkinRow(U(.53, 76.0), U(.53, 104.0)),
        pen = 2.0, start = .04, end = .16, yields = listOf(BodyPart.Arm), pressed = true,
        string = Strings(.054, 60.0, 134.0, .5, .006, .01, .006, .003, .003),
        high = listOf(
            SkinRow(J(.084, -37.0, .015), J(.08, -176.0, .032), J(.1, -133.0, .013)),
            SkinRow(U(.242, 48.0, .034), U(.254, 95.0, .028), U(.259, 64.0, .032)),
            SkinRow(U(.404, 42.0, .028), U(.415, 82.0, .021), U(.419, 58.0, .025)),
        ),
    ),
    // armpit
    Strip(
        null, .008, 14,
        SkinRow(T(.385, 84.0, -.006), T(.315, 100.0, -.008)),
        SkinRow(U(.56, -84.0, -.006), U(.5, -97.0, -.006)),
        end = .2, yields = listOf(BodyPart.Arm),
        string = Strings(.052, -15.0, -80.0, .5, .004, .008, .006, 0.0, 0.0),
        raise = Strings(0.0, 34.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
    ),
    // armpit
    Strip(
        null, .007, 7,
        SkinRow(A(.05, -34.0, -.003), A(.05, -92.0, -.003)),
        SkinRow(A(.24, -44.0, -.001), A(.24, -112.0, -.001)),
        SkinRow(A(.46, -52.0, -.002), A(.46, -112.0, -.002)),
        SkinRow(A(.68, -66.0, -.003), A(.68, -100.0, -.003)),
        end = .25,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .023, 13,
        SkinRow(A(-.03, 180.0, -.008), A(-.03, 228.0, -.01)),
        SkinRow(A(.32, 178.0, .001), A(.32, 250.0)),
        SkinRow(A(.62, 186.0), A(.62, 246.0)),
        SkinRow(W(.32, 184.0, -.009), W(.32, 206.0, -.011)),
        pen = -.6, start = .08, end = .26,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .024, 13,
        SkinRow(A(.02, 184.0), A(-.03, 104.0, .002)),
        SkinRow(A(.33, 184.0, .001), A(.33, 100.0, -.004)),
        SkinRow(A(.6, 177.0), A(.62, 106.0)),
        SkinRow(W(.32, 180.0, -.009), W(.32, 154.0, -.011)),
        pen = .7, start = .08, end = .3,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .012, 7,
        SkinRow(A(.42, 244.0), A(.42, 268.0)),
        SkinRow(A(.7, 222.0), A(.7, 280.0)),
        SkinRow(A(1.0, 212.0, -.004), A(.99, 252.0, -.005)),
        start = .1, end = .2,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .01, 6,
        SkinRow(A(.55, 122.0), A(.55, 104.0)),
        SkinRow(A(.76, 140.0), A(.76, 98.0)),
        SkinRow(A(1.0, 150.0, -.004), A(.98, 116.0, -.005)),
        start = .1, end = .24,
    ),
    // brachialis
    Strip(
        Muscle.Biceps, .01, 7,
        SkinRow(A(-.03, 70.0, .001), A(-.03, 106.0, .001)),
        SkinRow(A(.4, 58.0, -.001), A(.4, 108.0, -.001)),
        SkinRow(A(.64, 50.0), A(.64, 98.0)),
        SkinRow(A(.85, 28.0), A(.85, 84.0)),
        SkinRow(F(.17, 0.0, -.001), F(.15, 34.0, -.001)),
        start = .08, end = .2, deep = true,
    ),
    // brachialis
    Strip(
        Muscle.Biceps, .011, 7,
        SkinRow(A(.3, -60.0, -.006), A(.3, -80.0, -.006)),
        SkinRow(A(.62, -46.0), A(.62, -98.0)),
        SkinRow(A(.85, -28.0), A(.85, -110.0)),
        SkinRow(F(.14, 2.0, -.002), F(.12, -30.0, -.002)),
        start = .1, end = .2, deep = true,
    ),
    // biceps
    Strip(
        Muscle.Biceps, .024, 11,
        SkinRow(A(0.0, -10.0, -.013), A(0.0, -24.0, -.013)),
        SkinRow(A(.34, 6.0, -.004), A(.34, -52.0)),
        SkinRow(A(.58, 6.0, -.004), A(.58, -60.0)),
        SkinRow(A(.82, 6.0, -.003), A(.82, -36.0)),
        SkinRow(F(.1, -2.0, -.001), F(.1, -16.0)),
        start = .1, end = .2, swell = 1.7,
        bent = listOf(
            Bent(1, SkinRow(A(.29, 2.0, .002), A(.29, -56.0, .007))),
            Bent(2, SkinRow(A(.47, 2.0, .004), A(.47, -64.0, .011))),
            Bent(3, SkinRow(A(.72, 2.0, .001), A(.72, -46.0, .003))),
        ),
    ),
    // biceps
    Strip(
        Muscle.Biceps, .025, 11,
        SkinRow(A(.05, 26.0, -.006), A(.05, 3.0, -.006)),
        SkinRow(A(.34, 54.0), A(.34, 1.0, -.002)),
        SkinRow(A(.58, 56.0), A(.58, 1.0, -.002)),
        SkinRow(A(.82, 34.0), A(.82, 2.0, -.001)),
        SkinRow(F(.1, 8.0), F(.1, -5.0)),
        start = .1, end = .2, swell = 1.7,
        bent = listOf(
            Bent(1, SkinRow(A(.33, 32.0, -.004), A(.33, -2.0, -.002))),
            Bent(2, SkinRow(A(.49, 60.0, .011), A(.49, 2.0, .004))),
            Bent(3, SkinRow(A(.74, 44.0, .003), A(.74, 2.0, .001))),
        ),
    ),
    // tendon
    Strip(
        null, .003, 11,
        SkinRow(A(.5, 176.0, .002), A(.5, 183.0, .002)),
        SkinRow(A(.76, 161.0, .005), A(.76, 201.0, .005)),
        SkinRow(W(.12, 152.0, .0018), W(.12, 212.0, .0018)),
        SkinRow(W(.66, 166.0, .0012), W(.66, 197.0, .0012)),
        SkinRow(W(1.3, 178.0, -.004), W(1.3, 185.0, -.004)),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .007, 9,
        SkinRow(F(.08, 64.0, -.001), F(.14, -26.0, -.004)),
        SkinRow(F(.36, 70.0, -.001), F(.4, -24.0)),
        SkinRow(F(.7, 78.0), F(.7, -14.0)),
        SkinRow(F(.94, 84.0), F(.94, -10.0)),
        start = .02, end = .3,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        SkinRow(E(.3, -100.0, -.002), E(.42, -132.0, -.002)),
        SkinRow(F(.2, -92.0), F(.2, -158.0)),
        SkinRow(F(.45, -72.0), F(.45, -148.0)),
        SkinRow(F(.7, -54.0), F(.7, -129.0)),
        SkinRow(F(.94, -52.0), F(.94, -106.0)),
        start = .1, end = .32,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        SkinRow(E(.06, -84.0, -.002), E(.12, -102.0, -.002)),
        SkinRow(F(.14, -52.0), F(.14, -100.0)),
        SkinRow(F(.38, -34.0), F(.38, -84.0)),
        SkinRow(F(.68, -14.0), F(.68, -62.0)),
        SkinRow(F(.94, -6.0), F(.94, -50.0)),
        start = .1, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 7,
        SkinRow(A(.94, -76.0, -.005), A(.94, -90.0, -.005)),
        SkinRow(F(.12, -24.0), F(.12, -62.0)),
        SkinRow(F(.35, 0.0), F(.35, -42.0)),
        SkinRow(F(.64, 16.0), F(.64, -20.0)),
        SkinRow(F(.94, 34.0), F(.94, 6.0)),
        start = .1, end = .36,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .009, 6,
        SkinRow(A(.95, -68.0, -.004), A(.97, -84.0, -.004)),
        SkinRow(F(.09, 2.0, -.001), F(.11, -34.0, .001)),
        SkinRow(F(.22, 40.0), F(.29, 4.0)),
        SkinRow(F(.36, 74.0, -.005), F(.45, 42.0, -.005)),
        start = .1, end = .06, crook = true,
        bent = listOf(
            Bent(1, SkinRow(F(.2, -8.0, .002), F(.16, -46.0, .001))),
            Bent(2, SkinRow(F(.29, 32.0, .001), F(.32, -2.0, .001))),
        ),
    ),
    // forearms
    Strip(
        Muscle.Forearms, .011, 7,
        SkinRow(E(.3, 104.0, -.002), E(.42, 132.0, -.002)),
        SkinRow(F(.16, 138.0), F(.18, 190.0)),
        SkinRow(F(.46, 156.0), F(.46, 206.0)),
        SkinRow(F(.7, 174.0), F(.7, 228.0)),
        SkinRow(F(.94, 200.0), F(.94, 247.0)),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .012, 8,
        SkinRow(E(.1, 92.0, -.002), E(.16, 110.0, -.002)),
        SkinRow(F(.12, 104.0), F(.12, 146.0)),
        SkinRow(F(.36, 110.0), F(.36, 162.0)),
        SkinRow(F(.66, 122.0), F(.66, 178.0)),
        SkinRow(F(.94, 140.0), F(.94, 204.0)),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 7,
        SkinRow(A(.8, 86.0, -.006), A(.88, 106.0, -.006)),
        SkinRow(F(.1, 58.0), F(.1, 110.0)),
        SkinRow(F(.34, 68.0), F(.34, 116.0)),
        SkinRow(F(.64, 82.0), F(.64, 128.0)),
        SkinRow(F(.94, 100.0), F(.94, 144.0)),
        start = .08, end = .34, crook = true,
        bent = listOf(
            Bent(0, SkinRow(A(.88, 80.0, -.004), A(.95, 102.0, -.006))),
            Bent(1, SkinRow(O(.2, 72.0, .006), O(.1, 112.0, .001))),
        ),
    ),
    // forearms
    Strip(
        Muscle.Forearms, .0135, 8,
        SkinRow(A(.6, 94.0, -.005), A(.73, 108.0, -.005)),
        SkinRow(A(.85, 66.0, .004), A(.88, 104.0, .003)),
        SkinRow(F(.14, 24.0, .004), F(.14, 74.0, .004)),
        SkinRow(F(.5, 32.0, .003), F(.5, 80.0, .003)),
        SkinRow(F(.94, 74.0, .001), F(.94, 98.0, .001)),
        start = .1, end = .36, swell = 1.15, crook = true,
        bent = listOf(
            Bent(0, SkinRow(A(.63, 104.0, -.005), A(.78, 124.0, -.006))),
            Bent(1, SkinRow(A(.71, 70.0, .008), A(.855, 84.0, .006))),
            Bent(2, SkinRow(O(.41, 56.0, .012), O(.19, 85.0, .006))),
            Bent(3, SkinRow(O(.61, 44.0, .006), O(.5, 96.0, .003))),
        ),
    ),
    // forearms
    Strip(
        Muscle.Forearms, .007, 6,
        SkinRow(F(.44, 156.0, -.002), F(.5, 122.0, -.002)),
        SkinRow(F(.7, 134.0, .004), F(.74, 98.0, .004)),
        SkinRow(F(.94, 108.0, .002), F(.94, 82.0, .002)),
        start = .3, end = .7,
    ),
)
