package com.simplejim.tracker.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthChartTest {
    private fun set(id: Int, reps: Int, amount: Double = 100.0, unit: LoadUnit = LoadUnit.Kilograms) =
        SavedStrengthSet(id.toLong(), id.toLong(), "Squat", EnteredLoad(amount, unit), reps)

    private fun chart(vararg sets: SavedStrengthSet) = strengthChart(
        calculateStrengthHistory(sets.toList()).getValue("squat"),
    )

    @Test fun preservesMissingEstimateSlotAndOriginalMixedUnitSource() {
        val pounds = set(3, 5, 200.0, LoadUnit.Pounds)
        val result = chart(pounds, set(1, 5), set(2, 1))
        assertEquals(1..3, result.ordinals)
        assertEquals(listOf(1, 2, 3), result.observed.map { it.ordinal })
        assertEquals(listOf(1, 3), result.estimated.map { it.ordinal })
        assertEquals(.5f, result.xFraction(2))
        assertSame(pounds, result.estimated.last().sourceSet)
        assertEquals(90.718474, result.observed.last().kilograms, 1e-9)
        assertEquals(0f, result.yFraction(result.maximumKg))
    }

    @Test fun backdatedKilogramSingleBeatsPoundRecordWithoutDisplacingRecentSessions() {
        val recent = (2..13).map { set(it, 1, 220.0, LoadUnit.Pounds) }
        val before = calculateStrengthHistory(recent).getValue("squat")
        assertEquals(recent.first(), before.heaviestSingle)

        // The highest ID arrived last but predates all twelve sessions on the chart.
        val older = set(14, 1, 100.0, LoadUnit.Kilograms).copy(performedAt = 1L)
        val history = calculateStrengthHistory(recent + older).getValue("squat")
        assertEquals(older, history.heaviestActual)
        assertEquals(older, history.heaviestSingle)
        assertTrue(sourceSetLabel(history.heaviestActual).startsWith("100 kg,"))

        val result = strengthChart(history)
        assertEquals(2..13, result.ordinals)
        assertEquals(recent, result.observed.map { it.sourceSet })
        assertTrue(sourceSetLabel(result.observed.last().sourceSet).startsWith("220 lb,"))
        assertEquals(99.7903214, result.maximumKg, 1e-9)
    }

    @Test fun olderPagesPreserveSlotsAndUseASharedScaleAcrossWindows() {
        val recent = (2..24).map { set(it, 1, 90.0) }
        val backfilled = set(40, 6, 100.0).copy(performedAt = 1)
        val history = calculateStrengthHistory(recent + backfilled).getValue("squat")
        val pages = StrengthChartPages(history)
        val newest = pages.chart(0)
        val middle = pages.chart(1)
        val oldest = pages.chart(pages.lastPage)
        assertEquals(2, pages.lastPage)
        assertEquals(13..24, newest.ordinals)
        assertEquals(2..13, middle.ordinals)
        assertEquals(1..2, oldest.ordinals)
        assertTrue(newest.estimated.isEmpty() && middle.estimated.isEmpty())
        assertSame(backfilled, oldest.estimated.single().sourceSet)
        assertEquals(1, oldest.estimated.single().ordinal)
        assertEquals(middle.observed.first(), oldest.observed.last())
        assertEquals(newest.observed.first(), middle.observed.last())
        assertEquals(120.0, newest.maximumKg, 1e-9)
        assertEquals(newest.maximumKg, oldest.maximumKg, 0.0)
        assertEquals(newest.yFraction(90.0), middle.yFraction(90.0))
    }

    @Test fun pagingIncludesEverySessionAndKeepsSmallChartsUnchanged() {
        for (count in 1..60) {
            val history = calculateStrengthHistory((1..count).map { set(it, 3, 0.0) }).getValue("squat")
            val pages = StrengthChartPages(history)
            val windows = (pages.lastPage downTo 0).map(pages::chart)
            if (count <= 12) assertEquals(strengthChart(history), windows.single())
            assertEquals((1..count).toList(), windows.flatMap { it.ordinals }.distinct())
            assertTrue(windows.all { it.maximumKg == 0.0 && it.estimated.isEmpty() })
            if (count > 1) assertTrue(windows.all { it.observed.size in 2..12 })
        }
    }

    @Test fun usesRecentWindowWithStableOrdinalsAndSharedZeroScale() {
        val result = chart(*(1..14).map { set(it, 3, 0.0) }.toTypedArray())
        assertEquals(3..14, result.ordinals)
        assertEquals(12, result.observed.size)
        assertTrue(result.estimated.isEmpty())
        assertEquals(0f, result.xFraction(3))
        assertEquals(1f, result.xFraction(14))
        assertEquals(1f, result.yFraction(0.0))
    }

    @Test fun equalTimestampsKeepDistinctSlotsOrderedBySessionId() {
        val earlierId = set(1, 1).copy(performedAt = 50)
        val laterId = set(2, 5).copy(performedAt = 50)
        val result = chart(laterId, earlierId)
        assertEquals(listOf(earlierId, laterId), result.observed.map { it.sourceSet })
        assertEquals(listOf(2), result.estimated.map { it.ordinal })
        assertEquals(0f, result.xFraction(1))
        assertEquals(1f, result.xFraction(2))
    }

    @Test fun centersSingleZeroOnTheBaselineWithoutInventingAnEstimate() {
        val result = chart(set(1, 5, 0.0))
        assertEquals(.5f, result.xFraction(result.observed.single().ordinal))
        assertEquals(0.0, result.maximumKg, 0.0)
        assertEquals(1f, result.yFraction(result.observed.single().kilograms))
        assertTrue(result.estimated.isEmpty())
    }

    @Test fun centersOneSessionAndKeepsDifferentObservedAndEstimateSources() {
        val heavy = set(1, 1, 100.0)
        val estimate = set(1, 8, 90.0)
        val result = chart(heavy, estimate)
        assertEquals(.5f, result.xFraction(1))
        assertSame(heavy, result.observed.single().sourceSet)
        assertSame(estimate, result.estimated.single().sourceSet)
        assertTrue(result.maximumKg > 100.0)
    }
}
