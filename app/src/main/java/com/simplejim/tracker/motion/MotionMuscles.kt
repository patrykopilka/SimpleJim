package com.simplejim.tracker.motion

/** The parts of the body that muscles are laid on. */
internal enum class BodyPart {
    Trunk, Neck,

    /** The upper arm as the shoulder sees it, and as the elbow sees it. */
    ArmTop, Arm,

    /** The bend of the elbow, from 0 on the side of the upper arm to 1 on the side of the forearm. */
    Elbow,
    Forearm, Thigh, Shin,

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

/** A muscle over the upper arm stays [ball] metres away from the bone, down to [down] of its length. */
internal class OverArm(val ball: Double, val down: Double)

/** A muscle round the shoulder joint stays [ball] metres away from it, on the side of the arm at angle [degrees]. */
internal class RoundJoint(val ball: Double, val degrees: Double)

/**
 * A muscle over the front of the hip lies [above] metres above belly and thigh. From a bend of [from] degrees on, the
 * fold swallows it, as far as [down] along the thigh.
 */
internal class HipFold(val above: Double, val from: Double, val down: Double = .5)

/**
 * Fibres pulled tight over the shoulder. They stay [ball] metres away from the joint and pass over the side of the arm
 * at angle [first] to [last]. [short] is how much the shortest way counts next to that. [quarter], [half] and [three]
 * are how much wider the strip is on the way, and [liftFirst] and [liftLast] extra distance from the bone.
 */
internal class Strings(
    val ball: Double, val first: Double, val last: Double, val short: Double,
    quarter: Double, half: Double, three: Double, val liftFirst: Double, val liftLast: Double,
) {
    val wider = doubleArrayOf(0.0, quarter, half, three, 0.0)
}

/**
 * One muscle as a strip of fibres, from where it starts to where it ends. Each row goes from one edge to the other.
 * [height] is how far the belly stands out in metres, and [fibres] how many bundles lie side by side. [pen] is how
 * steeply they slant, where 2 means a feather. [start] and [end] are how much of the strip is tendon.
 */
internal class Strip(
    val muscle: Muscle?, val height: Double, val fibres: Int, vararg val rows: Pair<SkinPoint, SkinPoint>,
    val pen: Double = 0.0, val start: Double = .06, val end: Double = .1,
    /** The limbs that push this muscle out of the way. */
    val yields: List<BodyPart> = emptyList(),
    val balls: List<Ball> = emptyList(),
    /** How much smaller the joint is for the first and for the last row. */
    val tuck: Double = 0.0, val dive: Double = 0.0,
    /** How far the last row but one moves down the thigh when the knee bends. */
    val slide: Double = 0.0,
    /** Its end stays this far above the shoulder joint. */
    val above: Double = 0.0,
    /** The height it keeps over the plain trunk. */
    val ribs: Double = 0.0,
    /** How much it spreads towards a raised arm. */
    val fan: Double = 0.0,
    /** Pulls straight instead of following every hollow. */
    val taut: Boolean = false,
    /** Lies flat under a forearm that rests on it. */
    val pressed: Boolean = false,
    val over: OverArm? = null, val round: RoundJoint? = null, val fold: HipFold? = null, val string: Strings? = null,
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
private fun H(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Thigh, along, degrees, lift)
private fun S(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Shin, along, degrees, lift)
private fun E(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Elbow, along, degrees, lift)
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
        T(.496, -4.0, .002) to T(.496, 7.0, .001),
        T(.465, -4.0, .002) to T(.465, 6.0, .001),
        T(.425, -3.0, .002) to T(.425, 6.0, .001),
        T(.355, -3.0, .001) to T(.355, 7.0, .001),
        T(.276, -3.0) to T(.276, 9.0),
        start = .4, end = .4,
    ),
    // chest
    Strip(
        Muscle.Chest, .02, 24,
        T(.441, 2.0) to T(.306, 8.0),
        T(.442, 25.0) to T(.3, 36.0),
        T(.439, 57.0) to T(.33, 70.0),
        U(.08, 34.0, .01) to U(.19, -30.0, .012),
        U(.14, 60.0, .006) to U(.32, 22.0, .014),
        start = .03, end = .12, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), fan = .32,
        taut = true, over = OverArm(.066, .35),
    ),
    // upperChest
    Strip(
        Muscle.UpperChest, .018, 14,
        T(.486, 6.0) to T(.436, 2.0),
        T(.488, 32.0) to T(.43, 32.0, .002),
        T(.48, 58.0) to T(.42, 62.0, .003),
        U(.08, 60.0, .006) to U(.15, 30.0, .008),
        start = .05, end = .2, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), fan = .32,
        taut = true, over = OverArm(.064, .3),
    ),
    // tendon
    Strip(
        null, .002, 16,
        T(.314, -5.0, .001) to T(.3, 38.0),
        T(.276, -5.0, .001) to T(.268, 39.0),
        T(.236, -5.0, .001) to T(.236, 40.0),
        T(.196, -5.0, .001) to T(.2, 40.0),
        T(.156, -5.0, .001) to T(.156, 38.0),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .002, 16,
        T(.17, -5.0, .001) to T(.17, 38.0),
        T(.125, -5.0, .001) to T(.125, 35.0),
        T(.08, -5.0, .001) to T(.08, 30.0),
        T(.035, -5.0, .001) to T(.035, 21.0),
        T(-.006, -6.0, .001) to T(.002, 11.0),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // core
    Strip(
        Muscle.Core, .011, 9,
        T(.313, 1.8, .002) to T(.313, 33.0, .002),
        T(.2885, 1.8, .003) to T(.2885, 36.5, .003),
        T(.264, 1.8, .002) to T(.264, 36.0, .002),
        start = .12, end = .12, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .011, 9,
        T(.261, 1.8, .002) to T(.261, 37.0, .002),
        T(.23875, 1.8, .003) to T(.23875, 39.0, .003),
        T(.2165, 1.8, .002) to T(.2165, 37.0, .002),
        start = .12, end = .12, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .011, 9,
        T(.2135, 1.8, .002) to T(.2135, 37.0, .002),
        T(.19125, 1.8, .003) to T(.19125, 38.0, .003),
        T(.169, 1.8, .002) to T(.169, 35.0, .002),
        start = .12, end = .12, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .011, 9,
        T(.166, 1.8, .002) to T(.166, 35.0, .002),
        T(.083, 1.8, .003) to T(.083, 23.5, .003),
        T(0.0, 1.8, .002) to T(0.0, 8.0, .002),
        start = .04, end = .12, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh), box = true,
    ),
    // core
    Strip(
        Muscle.Core, .014, 22,
        T(.35, 82.0) to T(.225, 138.0),
        T(.318, 41.0) to T(.15, 128.0),
        T(.2, 35.0) to T(.1, 112.0),
        T(.1, 26.0) to T(.078, 80.0),
        start = .04, end = .14, yields = listOf(BodyPart.Arm, BodyPart.Forearm, BodyPart.Thigh),
    ),
    // sheath
    Strip(
        null, .006, 12,
        T(.15, 27.0) to T(.1, 80.0),
        T(.055, 18.0) to T(.055, 58.0),
        T(0.0, 3.0) to T(-.012, 36.0),
        T(-.045, 2.0, .001) to T(-.045, 42.0, .001),
        T(-.071, 8.0, .002) to T(-.071, 120.0, .002),
        start = 0.0,
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 7,
        T(.404, 122.0) to T(.375, 122.0),
        T(.396, 100.0) to T(.366, 101.0),
        T(.382, 80.0, .001) to T(.359, 82.0, .001),
        T(.36, 60.0) to T(.355, 63.0),
        start = .05, end = .22, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 7,
        T(.375, 122.0, .0015) to T(.346, 122.0, .0015),
        T(.367, 96.0, .0015) to T(.337, 97.0, .0015),
        T(.353, 76.0, .0025) to T(.33, 78.0, .0025),
        T(.331, 56.0, .0015) to T(.326, 59.0, .0015),
        start = .05, end = .22, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 7,
        T(.346, 122.0, .003) to T(.317, 122.0, .003),
        T(.338, 92.0, .003) to T(.308, 93.0, .003),
        T(.324, 72.0, .004) to T(.301, 74.0, .004),
        T(.302, 52.0, .003) to T(.297, 55.0, .003),
        start = .05, end = .22, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 7,
        T(.317, 122.0, .0045) to T(.288, 122.0, .0045),
        T(.309, 88.0, .0045) to T(.279, 89.0, .0045),
        T(.295, 68.0, .0055) to T(.272, 70.0, .0055),
        T(.273, 48.0, .0045) to T(.268, 51.0, .0045),
        start = .05, end = .22, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 7,
        T(.288, 122.0, .006) to T(.259, 122.0, .006),
        T(.28, 84.0, .006) to T(.25, 85.0, .006),
        T(.266, 64.0, .007) to T(.243, 66.0, .007),
        T(.244, 44.0, .006) to T(.239, 47.0, .006),
        start = .05, end = .22, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // serratus
    Strip(
        Muscle.Serratus, .006, 9,
        T(.43, 106.0, .001) to T(.365, 110.0, .001),
        T(.42, 82.0, .001) to T(.352, 86.0, .001),
        T(.405, 62.0, .001) to T(.345, 68.0, .001),
        start = .1,
    ),
    // lower
    Strip(
        Muscle.Lower, .012, 10,
        T(.32, 179.0) to T(.32, 164.0),
        T(.22, 178.6) to T(.21, 153.0),
        T(.11, 178.6) to T(.1, 151.0),
        T(-.005, 179.0, .002) to T(.01, 161.0, .002),
        T(-.066, 179.8, .004) to T(-.062, 172.0, .004),
        start = .1, end = .38, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // back
    Strip(
        Muscle.Back, .02, 28,
        T(.352, 172.0, .002) to T(.065, 164.0),
        T(.37, 140.0, .007) to T(.145, 124.0),
        T(.408, 113.0, .003) to T(.3, 84.0),
        U(.12, 222.0) to U(.28, 270.0),
        start = .09, end = .05, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
        round = RoundJoint(.054, 240.0),
    ),
    // back
    Strip(
        Muscle.Back, .016, 9,
        T(.376, 160.0) to T(.33, 150.0),
        T(.41, 128.0, .004) to T(.35, 118.0, .004),
        U(.1, 180.0, -.004) to U(.17, 212.0, -.004),
        start = .08, end = .15, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm), ribs = .004,
        round = RoundJoint(.053, 200.0),
    ),
    // back
    Strip(
        Muscle.Back, .015, 15,
        T(.446, 162.0) to T(.345, 160.0),
        T(.464, 136.0, -.001) to T(.38, 130.0),
        U(-.02, 140.0, -.002) to U(.12, 178.0, -.004),
        end = .18, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
        balls = listOf(Ball(Anchor.Shoulder, .049)), ribs = .004,
    ),
    // traps
    Strip(
        Muscle.Traps, .012, 18,
        T(.44, 180.0) to T(.25, 180.0),
        T(.45, 162.0, .003) to T(.335, 166.0, .004),
        T(.464, 134.0, .008) to T(.438, 144.0, .01),
        start = .12,
    ),
    // traps
    Strip(
        Muscle.Traps, .014, 12,
        T(.53, 180.0, .002) to T(.43, 180.0),
        T(.508, 136.0, .003) to T(.443, 156.0),
        J(.046, 168.0, .003) to T(.452, 130.0, .002),
        start = .14, above = .053,
    ),
    // traps
    Strip(
        Muscle.Traps, .014, 14,
        N(1.14, 136.0, .002) to N(1.14, 180.0, .002),
        N(.5, 104.0, .008) to N(.25, 180.0, .003),
        T(.516, 66.0, .024) to T(.506, 146.0, .013),
        J(.049, 70.0, .004) to J(.044, 165.0, .004),
        start = .05, above = .053, up = true,
    ),
    // neck
    Strip(
        null, .011, 7,
        N(1.26, 80.0) to N(1.26, 106.0),
        N(.6, 58.0, .006) to N(.6, 92.0, .006),
        T(.52, 20.0, .008) to T(.518, 56.0, .008),
        T(.492, 5.0, .005) to T(.49, 30.0, .006),
        start = .1, end = .14, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // neck
    Strip(
        null, .008, 9,
        N(1.26, 98.0, -.002) to N(1.26, 146.0, -.002),
        N(.6, 78.0) to N(.6, 124.0),
        T(.52, 48.0, .004) to T(.526, 100.0, .004),
        T(.494, 34.0, .002) to T(.506, 82.0, .002),
        start = .04, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
    ),
    // neck
    Strip(
        null, .005, 6,
        N(.8, 5.0) to N(.8, 48.0),
        N(.45, 4.0) to N(.45, 42.0),
        T(.505, 3.0, .003) to T(.508, 26.0, .004),
        start = .1,
    ),
    // glutes
    Strip(
        Muscle.Glutes, .034, 28,
        T(.115, 150.0) to T(-.068, 178.0, .004),
        T(.078, 118.0) to T(-.074, 172.0, .006),
        H(.05, 84.0) to H(.2, 190.0),
        H(.2, 101.0, -.002) to H(.37, 134.0, -.014),
        end = .16, balls = listOf(Ball(Anchor.Hip, .102)),
    ),
    // glutes
    Strip(
        Muscle.Glutes, .016, 16,
        T(.112, 142.0) to T(.094, 67.0),
        T(.06, 124.0) to T(.05, 70.0),
        H(.1, 102.0) to H(.1, 58.0, -.002),
        start = .08, end = .24, yields = listOf(BodyPart.Arm, BodyPart.Thigh, BodyPart.Forearm),
        balls = listOf(Ball(Anchor.Hip, .094)),
    ),
    // hip
    Strip(
        null, .009, 10,
        T(.094, 84.0) to T(.078, 50.0),
        H(.17, 92.0, .002) to H(.15, 48.0, .003),
        H(.45, 107.0, .005) to H(.43, 101.0, .005),
        end = .5, fold = HipFold(.007, 75.0, .75),
    ),
    // hip
    Strip(
        null, .008, 16,
        T(.07, 62.0) to T(0.0, 12.0),
        H(.4, 24.0, -.006) to H(.36, -52.0, -.006),
        start = .04, fold = HipFold(.004, 70.0),
    ),
    // quads
    Strip(
        Muscle.Quads, .022, 15,
        T(.05, 50.0) to T(.035, 38.0),
        H(.18, 20.0, .002) to H(.18, -13.0, .002),
        H(.5, 27.0, .005) to H(.5, -25.0, .005),
        H(.87, 15.0, .008) to H(.87, -15.0, .008),
        P(.022, 16.0, .002) to P(.022, -16.0, .002),
        pen = 2.0, start = .1, end = .24, balls = listOf(Ball(Anchor.Hip, .094), Ball(Anchor.Knee, .059)),
        dive = .007, slide = .034,
    ),
    // quads
    Strip(
        Muscle.Quads, .023, 18,
        H(.03, 104.0, -.002) to H(.025, 28.0, -.004),
        H(.34, 118.0) to H(.32, 14.0),
        H(.69, 104.0) to H(.69, 10.0),
        H(.87, 74.0, .003) to H(.9, 6.0, .006),
        P(.004, 42.0, .002) to P(.016, 4.0, .002),
        pen = .9, start = .12, end = .18, balls = listOf(Ball(Anchor.Knee, .057)), dive = .007, slide = .03,
    ),
    // quads
    Strip(
        Muscle.Quads, .025, 15,
        H(.3, -34.0, -.004) to H(.26, -12.0, -.004),
        H(.5, -64.0) to H(.48, -14.0),
        H(.71, -103.0) to H(.71, -12.0),
        H(.89, -100.0, .003) to H(.9, -6.0, .006),
        P(-.004, -48.0, .002) to P(.016, -4.0, .002),
        pen = -1.0, start = .1, end = .16, balls = listOf(Ball(Anchor.Knee, .057)), dive = .007, slide = .03,
    ),
    // hip
    Strip(
        null, .009, 5,
        T(.082, 58.0) to T(.072, 47.0),
        H(.13, -2.0) to H(.1, -20.0),
        H(.42, -50.0) to H(.39, -64.0),
        H(.8, -100.0, .002) to H(.78, -115.0, .002),
        S(.11, -46.0, -.001) to S(.07, -68.0, -.001),
        end = .14, fold = HipFold(.015, 85.0),
    ),
    // adductors
    Strip(
        Muscle.Adductors, .02, 15,
        T(-.066, 24.0) to T(-.07, 174.0, .002),
        H(.1, -40.0) to H(.12, -140.0),
        H(.52, -56.0) to H(.52, -122.0),
        H(.76, -88.0) to H(.77, -112.0),
        start = .08, end = .2,
    ),
    // adductors
    Strip(
        Muscle.Adductors, .013, 8,
        T(-.045, 10.0) to T(-.005, 30.0),
        H(.24, -64.0) to H(.18, -24.0),
        H(.44, -56.0) to H(.38, -30.0),
        start = .03, end = .2, balls = listOf(Ball(Anchor.Hip, .08)),
    ),
    // adductors
    Strip(
        Muscle.Adductors, .009, 6,
        T(-.068, 60.0, -.01) to T(-.07, 120.0, -.01),
        H(.14, -106.0) to H(.14, -132.0),
        H(.54, -108.0) to H(.54, -128.0),
        H(.82, -106.0) to H(.82, -124.0),
        S(.11, -62.0, -.001) to S(.07, -80.0, -.001),
        end = .42,
    ),
    // hams
    Strip(
        Muscle.Hams, .012, 10,
        H(.4, 172.0) to H(.4, 200.0),
        H(.66, 150.0) to H(.66, 226.0),
        H(.88, 138.0) to H(.88, 230.0),
        S(.06, 146.0) to S(.06, 226.0),
        start = .1, end = .2,
    ),
    // hams
    Strip(
        Muscle.Hams, .022, 14,
        T(-.062, 158.0, .003) to T(-.045, 138.0),
        H(.32, 182.0) to H(.32, 120.0),
        H(.62, 180.0) to H(.62, 112.0),
        H(.85, 146.0) to H(.85, 106.0),
        S(.12, 112.0, -.006) to S(.12, 90.0, -.006),
        pen = .7, start = .08, end = .38,
    ),
    // hams
    Strip(
        Muscle.Hams, .021, 13,
        T(-.062, 156.0, .003) to T(-.068, 176.0, .004),
        H(.32, 178.0) to H(.32, 236.0),
        H(.62, 180.0) to H(.62, 246.0),
        H(.85, 214.0) to H(.85, 254.0),
        S(.15, 266.0, -.002) to S(.17, 294.0, -.002),
        pen = -.5, start = .08, end = .4,
    ),
    // tendon
    Strip(
        null, .005, 7,
        H(.24, 98.0, .006) to H(.3, 124.0),
        H(.55, 107.0, .004) to H(.55, 124.0),
        H(.84, 86.0, .003) to H(.84, 112.0, .003),
        P(.004, 76.0, .006) to P(0.0, 104.0, .006),
        S(.1, 44.0, .003) to S(.1, 66.0, .003),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .004, 11,
        H(.96, 18.0, -.008) to H(.82, 122.0),
        P(.014, 10.0) to P(.014, 128.0, .005),
        P(-.02, 5.0) to P(-.02, 128.0, .004),
        S(.17, 2.0) to S(.13, 116.0, .002),
        start = 0.0, end = 0.0, balls = listOf(Ball(Anchor.Knee, .054)), tuck = .012, tendon = true,
    ),
    // tendon
    Strip(
        null, .004, 11,
        H(.96, -18.0, -.008) to H(.78, -126.0),
        P(.014, -10.0) to P(.014, -126.0, .009),
        P(-.02, -5.0) to P(-.02, -126.0, .009),
        S(.17, -2.0) to S(.16, -118.0, .002),
        start = 0.0, end = 0.0, balls = listOf(Ball(Anchor.Knee, .054)), tuck = .012, tendon = true,
    ),
    // tendon
    Strip(
        null, .006, 7,
        P(-.008, 24.0, -.006) to P(-.008, -24.0, -.006),
        P(-.03, 22.0, .006) to P(-.03, -22.0, .006),
        S(.08, 17.0, .0045) to S(.08, -17.0, .0045),
        S(.19, 12.0, .001) to S(.19, -13.0, .001),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // calves
    Strip(
        Muscle.Calves, .023, 13,
        H(.96, 146.0) to H(.96, 178.0),
        S(.1, 116.0) to S(.1, 181.0),
        S(.24, 106.0) to S(.25, 182.0),
        S(.41, 124.0) to S(.43, 181.0),
        S(.55, 158.0) to S(.56, 181.0),
        pen = .8, start = .08, end = .14,
    ),
    // calves
    Strip(
        Muscle.Calves, .026, 14,
        H(.96, 214.0) to H(.96, 182.0),
        S(.1, 243.0) to S(.1, 179.0),
        S(.26, 256.0) to S(.27, 178.0),
        S(.45, 238.0) to S(.48, 179.0),
        S(.6, 204.0) to S(.61, 179.0),
        pen = -.8, start = .08, end = .12,
    ),
    // calves
    Strip(
        Muscle.Calves, .01, 9,
        S(.07, 92.0) to S(.07, 126.0),
        S(.42, 96.0) to S(.42, 150.0),
        S(.66, 104.0) to S(.66, 174.0),
        S(.97, 128.0, -.004) to S(.97, 178.0, -.004),
        pen = .5, start = .1, end = .36,
    ),
    // calves
    Strip(
        Muscle.Calves, .01, 9,
        S(.1, 284.0) to S(.1, 240.0),
        S(.42, 286.0) to S(.42, 214.0),
        S(.66, 280.0) to S(.66, 186.0),
        S(.97, 236.0, -.004) to S(.97, 182.0, -.004),
        pen = -.5, start = .1, end = .36,
    ),
    // calves
    Strip(
        Muscle.Calves, .007, 6,
        S(.46, 288.0) to S(.46, 262.0),
        S(.66, 294.0) to S(.66, 246.0),
        S(.82, 288.0) to S(.82, 218.0),
        S(.98, 288.0, -.004) to S(.98, 240.0, -.004),
        start = .1, end = .3,
    ),
    // tendon
    Strip(
        null, .006, 6,
        S(.52, 164.0, .004) to S(.52, 196.0, .004),
        S(.74, 168.0, .004) to S(.74, 192.0, .004),
        S(.92, 164.0, .007) to S(.92, 196.0, .007),
        Q(.03, 158.0, .001) to Q(.03, 202.0, .001),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .003, 3,
        S(.05, 0.0, .002) to S(.05, -76.0, .002),
        S(.3, -2.0, .002) to S(.3, -80.0, .002),
        S(.6, -2.0, .002) to S(.6, -72.0, .002),
        S(.98, -10.0, -.002) to S(.98, -78.0, -.002),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // shins
    Strip(
        Muscle.Shins, .012, 9,
        S(.06, 2.0) to S(.06, 36.0),
        S(.26, -6.0) to S(.26, 42.0),
        S(.56, -9.0) to S(.56, 30.0),
        S(.98, -28.0, -.005) to S(.98, 0.0, -.005),
        pen = .5, end = .3,
    ),
    // shins
    Strip(
        Muscle.Shins, .01, 7,
        S(.06, 32.0) to S(.06, 62.0),
        S(.32, 36.0) to S(.32, 74.0),
        S(.62, 24.0) to S(.62, 74.0),
        S(.98, -2.0, -.005) to S(.98, 44.0, -.005),
        pen = .4, start = .08, end = .3,
    ),
    // shins
    Strip(
        Muscle.Shins, .01, 7,
        S(.06, 58.0) to S(.06, 104.0),
        S(.33, 66.0) to S(.33, 106.0),
        S(.64, 62.0) to S(.64, 114.0),
        S(.97, 80.0, -.005) to S(.97, 126.0, -.005),
        pen = .4, start = .08, end = .3,
    ),
    // rearDelt
    Strip(
        Muscle.RearDelt, .022, 14,
        T(.458, 142.0, .002) to J(.046, 138.0, .001),
        U(.53, 105.0, .006) to U(.53, 93.0, .004),
        end = .14, yields = listOf(BodyPart.Arm),
        string = Strings(.058, 184.0, 112.0, .25, .006, .01, .006, .006, .005),
    ),
    // frontDelt
    Strip(
        Muscle.FrontDelt, .023, 14,
        T(.486, 57.0, .006) to G(.046, 45.0),
        U(.53, 71.0, .004) to U(.53, 86.0, .003),
        start = .05, end = .14, yields = listOf(BodyPart.Arm), pressed = true,
        string = Strings(.056, 26.0, 68.0, .7, .006, .01, .004, .004, .003),
    ),
    // sideDelt
    Strip(
        Muscle.SideDelt, .021, 16,
        G(.046, 20.0) to G(.046, 170.0),
        U(.53, 78.0) to U(.53, 100.0),
        pen = 2.0, start = .04, end = .16, yields = listOf(BodyPart.Arm),
        string = Strings(.054, 65.0, 112.0, .5, .006, .01, .006, .003, .003),
    ),
    // armpit
    Strip(
        null, .008, 14,
        T(.38, 68.0) to T(.3, 88.0, -.004),
        U(.5, -78.0) to U(.5, -102.0),
        end = .3, yields = listOf(BodyPart.Arm),
        string = Strings(.052, -15.0, -80.0, .5, .004, .008, .006, 0.0, 0.0),
    ),
    // armpit
    Strip(
        null, .007, 7,
        A(.06, -40.0, -.006) to A(.06, -86.0, -.006),
        A(.24, -50.0, -.006) to A(.24, -108.0, -.006),
        A(.46, -58.0, -.005) to A(.46, -110.0, -.005),
        A(.68, -70.0, -.003) to A(.68, -96.0, -.003),
        end = .25,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .022, 13,
        A(-.03, 190.0, -.01) to A(-.03, 228.0, -.01),
        A(.32, 184.0) to A(.32, 250.0),
        A(.55, 182.0) to A(.55, 250.0),
        A(.78, 182.0) to A(.78, 228.0),
        E(.3, 173.0, .002) to E(.3, 206.0, .001),
        pen = -.6, start = .08, end = .2,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .023, 13,
        A(.14, 172.0, -.002) to A(.16, 138.0, -.003),
        A(.34, 179.0) to A(.37, 112.0, -.005),
        A(.54, 179.0) to A(.58, 106.0),
        A(.78, 179.0) to A(.8, 108.0),
        E(.3, 185.0, .003) to E(.3, 122.0, .001),
        pen = .7, start = .08, end = .22,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .012, 7,
        A(.42, 244.0) to A(.42, 268.0),
        A(.72, 220.0) to A(.72, 282.0),
        E(.3, 200.0) to E(.3, 256.0),
        start = .1, end = .2,
    ),
    // brachialis
    Strip(
        Muscle.Biceps, .013, 7,
        A(.16, 68.0, -.002) to A(.16, 100.0, -.002),
        A(.4, 62.0, -.001) to A(.4, 108.0, -.001),
        A(.64, 50.0) to A(.64, 110.0),
        A(.85, 28.0) to A(.85, 112.0),
        F(.17, 0.0, -.001) to F(.15, 34.0, -.001),
        start = .08, end = .2, deep = true,
    ),
    // brachialis
    Strip(
        Muscle.Biceps, .011, 7,
        A(.32, -56.0) to A(.32, -84.0),
        A(.62, -46.0) to A(.62, -98.0),
        A(.85, -28.0) to A(.85, -110.0),
        F(.14, 2.0, -.002) to F(.12, -30.0, -.002),
        start = .1, end = .2, deep = true,
    ),
    // biceps
    Strip(
        Muscle.Biceps, .024, 11,
        A(.08, -4.0) to A(.08, -26.0),
        A(.34, 1.0) to A(.34, -52.0),
        A(.58, 1.0) to A(.58, -60.0),
        A(.82, 2.0) to A(.82, -36.0),
        F(.1, -4.0) to F(.1, -16.0),
        start = .1, end = .2,
    ),
    // biceps
    Strip(
        Muscle.Biceps, .025, 11,
        A(.06, 24.0) to A(.06, 2.0),
        A(.34, 54.0) to A(.34, 1.0),
        A(.58, 56.0) to A(.58, 1.0),
        A(.82, 34.0) to A(.82, 2.0),
        F(.1, 8.0) to F(.1, -5.0),
        start = .1, end = .2,
    ),
    // tendon
    Strip(
        null, .003, 9,
        A(.78, 174.0, .001) to A(.78, 187.0, .001),
        E(.06, 120.0, .003) to E(.06, 240.0, .003),
        E(.5, 92.0, .004) to E(.5, 268.0, .004),
        E(.94, 132.0, .004) to E(.94, 230.0, .004),
        F(.24, 190.0, .002) to F(.24, 206.0, .002),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .003, 6,
        A(.82, -56.0, .001) to A(.82, -122.0, .001),
        E(.4, -58.0, .001) to E(.4, -116.0, .001),
        F(.1, -36.0, .001) to F(.1, -110.0, .001),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // tendon
    Strip(
        null, .003, 6,
        A(.8, 88.0, .001) to A(.8, 130.0, .001),
        E(.4, 62.0, .001) to E(.4, 122.0, .001),
        F(.1, 50.0, .001) to F(.1, 124.0, .001),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .007, 9,
        F(.14, 16.0, -.004) to F(.14, -26.0, -.004),
        F(.4, 52.0) to F(.4, -24.0),
        F(.7, 78.0) to F(.7, -14.0),
        F(.94, 84.0) to F(.94, -10.0),
        start = .02, end = .3,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        E(.75, -104.0) to E(.75, -150.0),
        F(.2, -92.0) to F(.2, -156.0),
        F(.45, -72.0) to F(.45, -146.0),
        F(.7, -54.0) to F(.7, -124.0),
        F(.94, -52.0) to F(.94, -92.0),
        start = .1, end = .32,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        E(.4, -84.0) to E(.4, -102.0),
        F(.14, -52.0) to F(.14, -100.0),
        F(.38, -34.0) to F(.38, -84.0),
        F(.68, -14.0) to F(.68, -62.0),
        F(.94, -6.0) to F(.94, -50.0),
        start = .1, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 7,
        A(.96, -76.0) to A(.96, -92.0),
        F(.12, -24.0) to F(.12, -62.0),
        F(.35, 0.0) to F(.35, -42.0),
        F(.64, 16.0) to F(.64, -20.0),
        F(.94, 34.0) to F(.94, 6.0),
        start = .1, end = .36,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .011, 6,
        A(.95, -66.0) to A(.97, -86.0),
        F(.09, 2.0, .001) to F(.11, -34.0, .001),
        F(.22, 40.0, .001) to F(.29, 4.0, .001),
        F(.36, 74.0, -.005) to F(.45, 42.0, -.005),
        start = .1, end = .06,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .011, 7,
        E(.8, 140.0) to E(.8, 170.0),
        F(.2, 150.0) to F(.2, 206.0),
        F(.46, 156.0) to F(.46, 212.0),
        F(.7, 174.0) to F(.7, 224.0),
        F(.94, 200.0) to F(.94, 238.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .012, 8,
        E(.5, 104.0) to E(.5, 138.0),
        F(.12, 106.0) to F(.12, 158.0),
        F(.36, 110.0) to F(.36, 162.0),
        F(.66, 122.0) to F(.66, 178.0),
        F(.94, 140.0) to F(.94, 204.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 7,
        E(.3, 82.0) to E(.3, 112.0),
        F(.08, 66.0) to F(.08, 114.0),
        F(.34, 68.0) to F(.34, 116.0),
        F(.64, 82.0) to F(.64, 128.0),
        F(.94, 100.0) to F(.94, 144.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .015, 8,
        A(.56, 90.0, -.007) to A(.58, 100.0, -.007),
        A(.86, 68.0, .003) to A(.84, 104.0, .002),
        F(.14, 21.0, .004) to F(.14, 74.0, .004),
        F(.5, 32.0, .003) to F(.5, 80.0, .003),
        F(.94, 74.0, .001) to F(.94, 98.0, .001),
        start = .1, end = .36,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .007, 6,
        F(.44, 156.0, -.002) to F(.5, 122.0, -.002),
        F(.7, 134.0, .004) to F(.74, 98.0, .004),
        F(.94, 108.0, .002) to F(.94, 82.0, .002),
        start = .3, end = .7,
    ),
)
