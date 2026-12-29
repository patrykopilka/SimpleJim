package com.simplejim.tracker.scoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupScoresTest {
    // Regional scores are 64, 100 and 80. Their geometric mean is 80.
    private val complete = mapOf(
        Lift.SQUAT to 32.0, Lift.DEADLIFT to 128.0,
        Lift.BENCH to 80.0, Lift.OVERHEAD_PRESS to 125.0,
        Lift.PULL_UP to 64.0, Lift.ROW to 100.0,
        Lift.STRICT_CURL to 45.0, Lift.CLOSE_GRIP_BENCH to 125.0,
    )

    @Test
    fun sixGroupsUseOnlyTheirDesignatedLiftsAndLabelEstimatedBenchmarks() {
        val result = groupScores(complete)
        assertEquals(
            mapOf(
                StrengthGroup.CHEST to GroupScore(80.0, provisional = false, estimated = false),
                StrengthGroup.BACK to GroupScore(80.0, provisional = false, estimated = true),
                StrengthGroup.SHOULDERS to GroupScore(125.0, provisional = false, estimated = true),
                StrengthGroup.ARMS to GroupScore(75.0, provisional = false, estimated = true),
                StrengthGroup.QUADS to GroupScore(32.0, provisional = false, estimated = false),
                StrengthGroup.GLUTES_HAMSTRINGS to GroupScore(128.0, provisional = false, estimated = false),
            ),
            result.groups,
        )
        assertEquals(GroupScore(80.0, provisional = false, estimated = true), result.overall)
    }

    @Test
    fun eitherArmLiftAloneIsProvisionalAndArmsNeverChangeOverall() {
        val baseline = groupScores(complete).overall
        val noArms = complete - Lift.STRICT_CURL - Lift.CLOSE_GRIP_BENCH
        assertNull(groupScores(noArms).groups.getValue(StrengthGroup.ARMS))
        assertEquals(baseline, groupScores(noArms).overall)
        for (lift in listOf(Lift.STRICT_CURL, Lift.CLOSE_GRIP_BENCH)) {
            val result = groupScores(noArms + (lift to 222.5))
            assertEquals(GroupScore(222.5, provisional = true, estimated = true), result.groups[StrengthGroup.ARMS])
            assertEquals(baseline, result.overall)
        }
    }

    @Test
    fun eitherBackLiftCanCarryTheRegionButLosingBothPreventsAnOverallScore() {
        for (lift in listOf(Lift.PULL_UP, Lift.ROW)) {
            val result = groupScores(complete - Lift.PULL_UP - Lift.ROW + (lift to 80.0))
            assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.groups[StrengthGroup.BACK])
            assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.overall)
        }
        val missingPull = groupScores(complete - Lift.PULL_UP - Lift.ROW)
        assertNull(missingPull.groups.getValue(StrengthGroup.BACK))
        assertNull(missingPull.overall)
        assertNull(groupScores(complete - Lift.SQUAT - Lift.DEADLIFT).overall)
        assertNull(groupScores(complete - Lift.BENCH - Lift.OVERHEAD_PRESS).overall)
    }

    @Test
    fun regionsKeepEqualWeightWhenEitherLegsOrPushIsPartial() {
        val partialLegs = groupScores(complete - Lift.SQUAT + (Lift.DEADLIFT to 64.0))
        val partialPush = groupScores(complete - Lift.OVERHEAD_PRESS + (Lift.BENCH to 100.0))
        for (result in listOf(partialLegs, partialPush)) {
            assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.overall)
        }
        assertFalse(requireNotNull(partialPush.groups[StrengthGroup.CHEST]).provisional)
    }

    @Test
    fun onlySubstitutionsInScoredRegionsConsumeTheLimitAndGroupsSurviveIt() {
        val two = setOf(Lift.BENCH, Lift.PULL_UP)
        val result = groupScores(complete, two)
        assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.overall)
        assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.groups[StrengthGroup.CHEST])
        assertEquals(GroupScore(80.0, provisional = true, estimated = true), result.groups[StrengthGroup.BACK])
        val three = groupScores(complete, two + Lift.DEADLIFT)
        assertNull(three.overall)
        assertTrue(three.groups.values.all { it != null })
        assertTrue(requireNotNull(groupScores(complete - Lift.DEADLIFT, two + Lift.DEADLIFT).overall).provisional)
    }

    @Test
    fun missingAndInvalidDataLeaveGaps() {
        val empty = groupScores(emptyMap())
        assertEquals(6, empty.groups.size)
        assertTrue(empty.groups.values.all { it == null })
        assertNull(empty.overall)
        val invalid = mapOf(
            Lift.BENCH to 0.0, Lift.STRICT_CURL to -1.0,
            Lift.ROW to Double.NaN, Lift.PULL_UP to Double.POSITIVE_INFINITY,
        )
        assertEquals(empty, groupScores(invalid))
    }

    @Test
    fun levelsUseInclusiveUnroundedCutoffs() {
        val levels = listOf(
            0.0 to StrengthLevel.BEGINNER,
            50.0 to StrengthLevel.NOVICE,
            70.0 to StrengthLevel.INTERMEDIATE,
            85.0 to StrengthLevel.ADVANCED,
            100.0 to StrengthLevel.COMPETITOR,
            120.0 to StrengthLevel.ELITE,
        )
        for ((index, pair) in levels.withIndex()) {
            val (cutoff, level) = pair
            assertEquals(level, strengthLevel(cutoff))
            if (index > 0) {
                assertEquals(levels[index - 1].second, strengthLevel(Math.nextDown(cutoff)))
                assertEquals(level, requireNotNull(groupScores(complete.mapValues { cutoff }).overall).level)
            }
        }
        assertEquals(StrengthLevel.ELITE, strengthLevel(200.25))
    }

    @Test
    fun finiteScoresDoNotOverflowOrUnderflowWhenCombined() {
        for (factor in listOf(1e-200, 1e200)) {
            val result = groupScores(complete.mapValues { it.value * factor })
            assertEquals(80.0, requireNotNull(result.overall).score / factor, 1e-10)
        }
    }
}
