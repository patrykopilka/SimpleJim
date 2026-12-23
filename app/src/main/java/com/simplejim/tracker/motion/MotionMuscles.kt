package com.simplejim.tracker.motion

/** The parts of the body that muscles are laid on. */
internal enum class BodyPart {
    Trunk, Neck,

    /** The upper arm as the shoulder sees it, and as the elbow sees it. */
    ArmTop, Arm,
    Forearm, Thigh, Shin,

    /** The top of the shoulder blade. Places on it are in metres, upwards. */
    Blade,
}

/** A point on the body: how far along the part it is, the angle round it, and the height above it in metres. */
internal class SkinPoint(val part: BodyPart, val along: Double, degrees: Double, val lift: Double) {
    val angle = degrees * DEGREES
}

/**
 * One muscle as a strip of fibres, from where it starts to where it ends. Each row goes from one edge to the other.
 * [height] is how far the belly stands out in metres, and [fibres] how many bundles lie side by side. [pen] is how
 * steeply they slant, where 2 means a feather. [start] and [end] are how much of the strip is tendon.
 */
internal class Strip(
    val muscle: Muscle?, val height: Double, val fibres: Int, vararg val rows: Pair<SkinPoint, SkinPoint>,
    val pen: Double = 0.0, val start: Double = .06, val end: Double = .1,
    /** The joint the strip slides over, and how large that joint is. */
    val over: Anchor? = null, val ball: Double = 0.0,
    /** A short, blocky muscle, such as the abs. */
    val box: Boolean = false,
    /** Its outside faces up. */
    val up: Boolean = false,
    val tendon: Boolean = false,
    /** Lies mostly under another muscle, so the close-up does not aim at it. */
    val deep: Boolean = false,
)

private fun T(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Trunk, along, degrees, lift)
private fun N(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Neck, along, degrees, lift)
private fun U(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.ArmTop, along, degrees, lift)
private fun A(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Arm, along, degrees, lift)
private fun F(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Forearm, along, degrees, lift)
private fun H(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Thigh, along, degrees, lift)
private fun S(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Shin, along, degrees, lift)
private fun G(along: Double, degrees: Double, lift: Double = 0.0) = SkinPoint(BodyPart.Blade, along, degrees, lift)

/**
 * Every muscle on one side of the body. Angles: 0 is the front, 90 the outside, 180 the back and -90 the inside.
 * Written by tools/muscles.js from the web version's table.
 */
internal val STRIPS: List<Strip> = listOf(
    // chest
    Strip(
        Muscle.Chest, .02, 24,
        T(.44, 2.0) to T(.308, 7.0),
        T(.438, 24.0) to T(.296, 34.0),
        T(.432, 50.0) to T(.312, 68.0),
        T(.42, 70.0) to T(.356, 88.0),
        U(.32, 36.0) to U(.15, 4.0),
        start = .03, end = .16,
    ),
    // upperChest
    Strip(
        Muscle.UpperChest, .018, 14,
        T(.486, 6.0) to T(.436, 2.0),
        T(.488, 32.0) to T(.43, 26.0),
        T(.478, 60.0) to T(.424, 54.0),
        U(.38, 48.0) to U(.28, 28.0),
        start = .05, end = .2,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        T(.306, 2.0) to T(.306, 32.0),
        T(.283, 2.0) to T(.283, 36.0),
        T(.26, 2.0) to T(.26, 36.0),
        start = .05, end = .05, box = true,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        T(.261, 2.0) to T(.261, 36.0),
        T(.2385, 2.0) to T(.2385, 38.0),
        T(.216, 2.0) to T(.216, 36.0),
        start = .05, end = .05, box = true,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        T(.217, 2.0) to T(.217, 36.0),
        T(.1925, 2.0) to T(.1925, 37.0),
        T(.168, 2.0) to T(.168, 34.0),
        start = .05, end = .05, box = true,
    ),
    // core
    Strip(
        Muscle.Core, .012, 9,
        T(.169, 2.0) to T(.169, 34.0),
        T(.0845, 2.0) to T(.0845, 22.5),
        T(0.0, 2.0) to T(0.0, 7.0),
        start = .05, end = .05, box = true,
    ),
    // core
    Strip(
        Muscle.Core, .014, 22,
        T(.34, 84.0) to T(.225, 138.0),
        T(.285, 44.0) to T(.15, 128.0),
        T(.195, 33.0) to T(.1, 112.0),
        T(.1, 26.0) to T(.078, 80.0),
        start = .04, end = .14,
    ),
    // sheath
    Strip(
        null, .006, 9,
        T(.1, 34.0) to T(.08, 72.0),
        T(.04, 14.0) to T(.02, 40.0),
        T(-.02, 4.0) to T(-.04, 14.0),
        start = 0.0, end = 0.0,
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 5,
        T(.37, 108.0) to T(.346, 108.0),
        T(.36, 88.0) to T(.338, 90.0),
        T(.344, 70.0) to T(.334, 74.0),
        start = .1,
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 5,
        T(.343, 108.0) to T(.319, 108.0),
        T(.333, 86.0) to T(.311, 88.0),
        T(.317, 66.0) to T(.307, 70.0),
        start = .1,
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 5,
        T(.316, 108.0) to T(.292, 108.0),
        T(.306, 84.0) to T(.284, 86.0),
        T(.29, 62.0) to T(.28, 66.0),
        start = .1,
    ),
    // serratus
    Strip(
        Muscle.Serratus, .009, 5,
        T(.289, 108.0) to T(.265, 108.0),
        T(.279, 82.0) to T(.257, 84.0),
        T(.263, 58.0) to T(.253, 62.0),
        start = .1,
    ),
    // lower
    Strip(
        Muscle.Lower, .016, 9,
        T(.31, 177.0) to T(.31, 163.0),
        T(.2, 177.0) to T(.2, 153.0),
        T(.1, 177.0) to T(.1, 157.0),
        T(.02, 178.0) to T(.03, 166.0),
        start = .1, end = .12,
    ),
    // back
    Strip(
        Muscle.Back, .02, 28,
        T(.36, 174.0) to T(.065, 164.0),
        T(.384, 150.0) to T(.125, 140.0),
        T(.394, 126.0) to T(.22, 112.0),
        T(.396, 104.0) to T(.315, 92.0),
        U(.1, 200.0) to U(.24, 246.0),
        start = .16, end = .14,
    ),
    // back
    Strip(
        Muscle.Back, .016, 9,
        T(.36, 156.0) to T(.318, 144.0),
        T(.396, 126.0) to T(.354, 116.0),
        U(.06, 184.0) to U(.17, 210.0),
        start = .08, end = .15,
    ),
    // back
    Strip(
        Muscle.Back, .015, 15,
        T(.446, 162.0) to T(.345, 160.0),
        T(.45, 134.0) to T(.38, 128.0),
        U(-.04, 144.0) to U(.08, 174.0),
        end = .18,
    ),
    // traps
    Strip(
        Muscle.Traps, .012, 18,
        T(.44, 180.0) to T(.25, 180.0),
        T(.45, 162.0) to T(.335, 166.0),
        T(.464, 134.0) to T(.438, 144.0),
        start = .12,
    ),
    // traps
    Strip(
        Muscle.Traps, .014, 12,
        T(.52, 180.0) to T(.43, 180.0),
        T(.515, 140.0, .01) to T(.443, 156.0),
        G(.046, 168.0) to T(.452, 130.0),
        start = .14,
    ),
    // traps
    Strip(
        Muscle.Traps, .02, 14,
        N(.98, 138.0, .004) to N(.8, 180.0, .004),
        N(.45, 98.0, .006) to N(.08, 180.0, .012),
        T(.512, 66.0, .022) to T(.5, 146.0, .008),
        G(.049, 80.0) to G(.044, 165.0),
        start = .05, up = true,
    ),
    // neck
    Strip(
        null, .011, 7,
        N(.86, 108.0) to N(.86, 132.0),
        N(.42, 58.0) to N(.42, 86.0),
        T(.492, 5.0) to T(.488, 30.0),
        start = .1, end = .14,
    ),
    // neck
    Strip(
        null, .005, 6,
        N(.7, 6.0) to N(.7, 34.0),
        N(.4, 5.0) to N(.4, 30.0),
        N(.05, 4.0) to N(.05, 18.0),
        start = .1,
    ),
    // glutes
    Strip(
        Muscle.Glutes, .037, 28,
        T(.115, 150.0) to T(-.06, 179.0),
        T(.075, 122.0) to T(-.095, 166.0),
        H(.05, 114.0) to H(.16, 160.0),
        H(.2, 98.0, -.012) to H(.24, 134.0, -.014),
        end = .14, over = Anchor.Hip, ball = .104,
    ),
    // glutes
    Strip(
        Muscle.Glutes, .014, 14,
        T(.112, 134.0) to T(.098, 76.0),
        T(.055, 118.0) to T(.045, 74.0),
        H(.11, 102.0) to H(.11, 88.0),
        start = .08, end = .24, over = Anchor.Hip, ball = .094,
    ),
    // hip
    Strip(
        null, .012, 6,
        T(.092, 70.0) to T(.075, 54.0),
        H(.06, 70.0) to H(.06, 46.0),
        H(.32, 84.0) to H(.3, 66.0),
        end = .3, over = Anchor.Hip, ball = .093,
    ),
    // hip
    Strip(
        null, .012, 9,
        T(.06, 48.0) to T(.02, 20.0),
        H(.04, 24.0) to H(.03, -34.0),
        H(.2, -20.0) to H(.2, -60.0),
        start = .04,
    ),
    // quads
    Strip(
        Muscle.Quads, .022, 15,
        T(.05, 50.0) to T(.035, 38.0),
        H(.14, 22.0) to H(.14, -12.0),
        H(.42, 19.0) to H(.42, -20.0),
        H(.72, 13.0) to H(.72, -15.0),
        H(.97, 9.0) to H(.97, -9.0),
        pen = 2.0, start = .1, end = .2, over = Anchor.Hip, ball = .094,
    ),
    // quads
    Strip(
        Muscle.Quads, .023, 18,
        H(.03, 104.0) to H(.02, 34.0),
        H(.36, 114.0) to H(.36, 21.0),
        H(.64, 100.0) to H(.66, 17.0),
        H(.84, 68.0) to H(.86, 14.0),
        H(.97, 26.0) to H(.98, 10.0),
        pen = .9, start = .1, end = .14,
    ),
    // quads
    Strip(
        Muscle.Quads, .025, 13,
        H(.36, -48.0) to H(.36, -24.0),
        H(.6, -72.0) to H(.6, -19.0),
        H(.78, -88.0) to H(.8, -17.0),
        H(.91, -78.0) to H(.92, -14.0),
        H(.99, -34.0) to H(.99, -10.0),
        pen = -1.0, start = .14, end = .12,
    ),
    // hip
    Strip(
        null, .009, 5,
        T(.082, 58.0) to T(.072, 47.0),
        H(.13, -2.0) to H(.1, -20.0),
        H(.42, -50.0) to H(.39, -64.0),
        H(.78, -100.0) to H(.76, -114.0),
        S(.1, -52.0) to S(.08, -70.0),
        end = .14,
    ),
    // adductors
    Strip(
        Muscle.Adductors, .02, 15,
        H(.02, -44.0) to H(.04, -122.0),
        H(.22, -46.0) to H(.24, -130.0),
        H(.46, -66.0) to H(.5, -120.0),
        H(.72, -92.0) to H(.74, -108.0),
        start = .08, end = .2,
    ),
    // adductors
    Strip(
        Muscle.Adductors, .009, 5,
        H(.02, -116.0) to H(.02, -134.0),
        H(.45, -112.0) to H(.45, -130.0),
        H(.85, -116.0) to H(.85, -128.0),
        S(.09, -66.0) to S(.09, -82.0),
        end = .2,
    ),
    // hams
    Strip(
        Muscle.Hams, .022, 14,
        H(.05, 176.0) to H(.05, 152.0),
        H(.32, 178.0) to H(.32, 122.0),
        H(.62, 172.0) to H(.62, 112.0),
        H(.88, 142.0) to H(.88, 114.0),
        S(.06, 112.0) to S(.07, 96.0),
        pen = .7, start = .08, end = .16,
    ),
    // hams
    Strip(
        Muscle.Hams, .021, 13,
        H(.05, 184.0) to H(.05, 206.0),
        H(.32, 182.0) to H(.32, 230.0),
        H(.62, 188.0) to H(.62, 240.0),
        H(.88, 222.0) to H(.88, 246.0),
        S(.08, 262.0) to S(.08, 280.0),
        pen = -.5, start = .08, end = .2,
    ),
    // calves
    Strip(
        Muscle.Calves, .023, 13,
        H(.93, 150.0) to H(.93, 174.0),
        S(.1, 122.0) to S(.1, 178.0),
        S(.25, 110.0) to S(.26, 178.0),
        S(.4, 126.0) to S(.44, 178.0),
        S(.54, 160.0) to S(.56, 179.0),
        pen = .8, start = .08, end = .14,
    ),
    // calves
    Strip(
        Muscle.Calves, .026, 14,
        H(.93, 210.0) to H(.93, 186.0),
        S(.1, 238.0) to S(.1, 182.0),
        S(.27, 252.0) to S(.28, 182.0),
        S(.45, 236.0) to S(.49, 182.0),
        S(.6, 200.0) to S(.61, 181.0),
        pen = -.8, start = .08, end = .12,
    ),
    // calves
    Strip(
        Muscle.Calves, .01, 9,
        S(.2, 96.0) to S(.2, 112.0),
        S(.45, 96.0) to S(.45, 140.0),
        S(.66, 108.0) to S(.66, 166.0),
        S(.86, 152.0) to S(.86, 178.0),
        pen = .5, start = .1, end = .3,
    ),
    // calves
    Strip(
        Muscle.Calves, .01, 9,
        S(.22, 276.0) to S(.22, 254.0),
        S(.46, 272.0) to S(.46, 226.0),
        S(.67, 256.0) to S(.67, 196.0),
        S(.86, 208.0) to S(.86, 182.0),
        pen = -.5, start = .1, end = .3,
    ),
    // tendon
    Strip(
        null, .006, 6,
        S(.55, 166.0) to S(.55, 194.0),
        S(.75, 170.0) to S(.75, 190.0),
        S(.98, 166.0) to S(.98, 194.0),
        start = 0.0, end = 0.0, tendon = true,
    ),
    // shins
    Strip(
        Muscle.Shins, .012, 9,
        S(.06, 18.0) to S(.07, 48.0),
        S(.28, 12.0) to S(.28, 52.0),
        S(.56, 4.0) to S(.56, 34.0),
        S(.93, -16.0) to S(.93, 4.0),
        pen = .5, end = .3,
    ),
    // shins
    Strip(
        Muscle.Shins, .01, 7,
        S(.07, 60.0) to S(.07, 88.0),
        S(.33, 56.0) to S(.33, 94.0),
        S(.62, 54.0) to S(.62, 90.0),
        S(.95, 88.0) to S(.95, 106.0),
        pen = .4, start = .08, end = .3,
    ),
    // rearDelt
    Strip(
        Muscle.RearDelt, .022, 14,
        T(.462, 134.0) to G(.04, 150.0),
        U(.05, 190.0) to U(.05, 124.0),
        U(.24, 168.0) to U(.2, 112.0),
        U(.5, 108.0) to U(.5, 92.0),
        end = .14, over = Anchor.Shoulder, ball = .05,
    ),
    // frontDelt
    Strip(
        Muscle.FrontDelt, .023, 14,
        T(.5, 62.0, .012) to G(.047, 45.0),
        U(.06, -10.0) to U(.05, 56.0),
        U(.22, 16.0) to U(.2, 66.0),
        U(.5, 70.0) to U(.5, 86.0),
        start = .05, end = .14, over = Anchor.Shoulder, ball = .05,
    ),
    // sideDelt
    Strip(
        Muscle.SideDelt, .021, 16,
        G(.046, 20.0) to G(.046, 170.0),
        U(.05, 42.0) to U(.05, 138.0),
        U(.2, 54.0) to U(.2, 124.0),
        U(.53, 78.0) to U(.53, 100.0),
        pen = 2.0, start = .04, end = .16, over = Anchor.Shoulder, ball = .05,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .022, 13,
        A(.06, 206.0) to A(.06, 232.0),
        A(.32, 184.0) to A(.32, 250.0),
        A(.55, 182.0) to A(.55, 250.0),
        A(.78, 182.0) to A(.78, 222.0),
        A(.98, 180.0) to A(.98, 196.0),
        pen = -.6, start = .08, end = .2,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .023, 13,
        A(.14, 170.0) to A(.18, 134.0),
        A(.34, 179.0) to A(.36, 104.0),
        A(.54, 179.0) to A(.58, 106.0),
        A(.76, 179.0) to A(.78, 138.0),
        A(.98, 180.0) to A(.98, 164.0),
        pen = .7, start = .08, end = .22,
    ),
    // triceps
    Strip(
        Muscle.Triceps, .012, 7,
        A(.56, 236.0) to A(.56, 262.0),
        A(.76, 226.0) to A(.76, 262.0),
        A(.96, 198.0) to A(.96, 232.0),
        start = .1, end = .2,
    ),
    // brachialis
    Strip(
        Muscle.Biceps, .013, 7,
        A(.4, 64.0) to A(.44, 90.0),
        A(.64, 58.0) to A(.64, 94.0),
        A(.86, 42.0) to A(.86, 78.0),
        F(.08, 8.0) to F(.08, 30.0),
        start = .08, end = .2, deep = true,
    ),
    // biceps
    Strip(
        Muscle.Biceps, .024, 11,
        A(.08, -4.0) to A(.08, -26.0),
        A(.34, 1.0) to A(.34, -52.0),
        A(.58, 1.0) to A(.58, -60.0),
        A(.82, 2.0) to A(.82, -36.0),
        F(.1, -6.0) to F(.1, -18.0),
        start = .1, end = .2,
    ),
    // biceps
    Strip(
        Muscle.Biceps, .025, 11,
        A(.06, 24.0) to A(.06, 2.0),
        A(.34, 54.0) to A(.34, 1.0),
        A(.58, 56.0) to A(.58, 1.0),
        A(.82, 34.0) to A(.82, 2.0),
        F(.1, 4.0) to F(.1, -6.0),
        start = .1, end = .2,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        F(0.0, -96.0) to F(0.0, -132.0),
        F(.2, -88.0) to F(.2, -144.0),
        F(.45, -66.0) to F(.45, -130.0),
        F(.7, -46.0) to F(.7, -92.0),
        F(.97, -38.0) to F(.97, -62.0),
        start = .1, end = .32,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .013, 8,
        A(.95, -74.0) to A(.95, -98.0),
        F(.14, -40.0) to F(.14, -88.0),
        F(.35, -20.0) to F(.35, -66.0),
        F(.62, -12.0) to F(.62, -42.0),
        F(.97, -8.0) to F(.97, -24.0),
        start = .1, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .01, 6,
        A(.94, -52.0) to A(.94, -76.0),
        F(.1, -10.0) to F(.13, -44.0),
        F(.3, 18.0) to F(.36, 0.0),
        start = .1, end = .14,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .01, 7,
        F(0.0, 152.0) to F(0.0, 176.0),
        F(.2, 150.0) to F(.2, 190.0),
        F(.48, 138.0) to F(.48, 176.0),
        F(.97, 122.0) to F(.97, 146.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .012, 8,
        A(.95, 110.0) to A(.95, 132.0),
        F(.12, 114.0) to F(.12, 154.0),
        F(.35, 106.0) to F(.35, 150.0),
        F(.64, 98.0) to F(.64, 134.0),
        F(.97, 92.0) to F(.97, 120.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .012, 7,
        A(.88, 90.0) to A(.88, 108.0),
        F(.1, 80.0) to F(.1, 116.0),
        F(.34, 66.0) to F(.34, 108.0),
        F(.64, 66.0) to F(.64, 98.0),
        F(.97, 68.0) to F(.97, 88.0),
        start = .08, end = .34,
    ),
    // forearms
    Strip(
        Muscle.Forearms, .015, 8,
        A(.7, 72.0) to A(.72, 94.0),
        F(.04, 42.0) to F(.04, 84.0),
        F(.28, 20.0) to F(.28, 68.0),
        F(.58, 26.0) to F(.58, 58.0),
        F(.95, 42.0) to F(.95, 58.0),
        end = .34,
    ),
)
