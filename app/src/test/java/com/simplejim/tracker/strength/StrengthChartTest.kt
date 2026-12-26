package com.simplejim.tracker.strength

import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.ui.ProgressWindow
import com.simplejim.tracker.ui.lastProgressPage
import com.simplejim.tracker.ui.strengthMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthChartTest {
    private fun set(id: Int, reps: Int, amount: Double = 100.0, unit: LoadUnit = LoadUnit.Kilograms) =
        SavedStrengthSet(id.toLong(), id.toLong(), "Squat", EnteredLoad(amount, unit), reps)

    private fun history(sets: List<SavedStrengthSet>) = calculateStrengthHistory(sets).getValue("squat")

    @Test fun usesLatestUnitForBothLoadMetricsWhileKeepingOriginalSourcesAndMissingSlots() {
        val pounds = set(3, 5, 200.0, LoadUnit.Pounds)
        val history = history(listOf(pounds, set(1, 5), set(2, 1)))
        val (weight, reps, estimate) = strengthMetrics(history)
        assertEquals(listOf("lb", "reps", "lb"), listOf(weight.unit, reps.unit, estimate.unit))
        assertEquals(listOf(1L, 2L, 3L), weight.points.map { it.timestamp })
        assertEquals(220.46226218, weight.points.first().value!!, 1e-8)
        assertEquals("100 kg × 5", weight.points.first().detail)
        assertEquals(200.0, weight.points.last().value!!, 1e-9)
        assertEquals("From 200 lb × 5", estimate.points.last().detail)
        assertSame(pounds, history.sessions.last().bestEstimate?.sourceSet)
        assertEquals(200.0 * 35 / 30, estimate.points.last().value!!, 1e-9)
        assertNull(estimate.points[1].value)
        assertEquals(listOf(0..0, 2..2), estimate.segments(0..2))
        assertEquals(.5f, ProgressWindow(3, null).xFraction(1))
    }

    @Test fun backdatedKilogramSingleBeatsPoundRecordWithoutDisplacingRecentSessions() {
        val recent = (2..13).map { set(it, 1, 220.0, LoadUnit.Pounds) }
        assertSame(recent.first(), history(recent).heaviestSingle)

        // The highest ID arrived last but predates all twelve sessions on the chart.
        val older = set(14, 1, 100.0).copy(performedAt = 1L)
        val history = history(recent + older)
        assertSame(older, history.heaviestActual)
        assertSame(older, history.heaviestSingle)
        val metrics = strengthMetrics(history)
        assertEquals(listOf("Weight", "Reps"), metrics.map { it.label })
        val weight = metrics.first()
        val newest = ProgressWindow(weight.points.size, 0)
        assertEquals(1..12, newest.indices)
        assertEquals(recent.map { it.performedAt }, newest.indices.map { weight.points[it].timestamp })
        assertEquals("220 lb × 1", weight.points.last().detail)
        assertEquals(0, weight.recordIndex)
        assertEquals("100 kg × 1", weight.points[weight.recordIndex].detail)
        assertEquals(220.46226218, weight.points[weight.recordIndex].value!!, 1e-8)
    }

    @Test fun olderPagesKeepMissingSlotsAndAnIndependentGlobalScalePerMetric() {
        val recent = (2..24).map { set(it, 1, 90.0) }
        val backfilled = set(40, 6, 100.0).copy(performedAt = 1)
        val (weight, _, estimate) = strengthMetrics(history(recent + backfilled))
        val size = weight.points.size
        assertEquals(2, lastProgressPage(size))
        val newest = ProgressWindow(size, 0).indices
        val middle = ProgressWindow(size, 1).indices
        val oldest = ProgressWindow(size, lastProgressPage(size)).indices
        assertEquals(12..23, newest)
        assertEquals(1..12, middle)
        assertEquals(0..1, oldest)
        assertTrue(estimate.segments(newest).isEmpty() && estimate.segments(middle).isEmpty())
        assertEquals(listOf(0..0), estimate.segments(oldest))
        assertEquals(0, estimate.latestIndex)
        assertEquals(120.0, estimate.points.first().value!!, 1e-9)
        assertEquals(0f, weight.scale.yFraction(100.0))
        assertTrue(weight.scale.yFraction(90.0) > weight.scale.yFraction(100.0))
        assertTrue(weight.scale.ticks.last() < estimate.scale.ticks.last())
        assertTrue(120.0 in estimate.scale.ticks)
    }

    @Test fun allSessionsAndOverlappingPagesCoverEveryPointAndUseGlobalTapIndices() {
        for (count in 1..60) {
            val all = ProgressWindow(count, null)
            val pages = (lastProgressPage(count) downTo 0).map { ProgressWindow(count, it) }
            assertEquals(0 until count, all.indices)
            if (count <= 12) assertEquals(all.indices, pages.single().indices)
            if (count > 1) assertTrue(pages.all { it.indices.count() in 2..12 })
            assertEquals(all.indices.toList(), pages.flatMap { it.indices }.distinct())
            pages.zipWithNext { older, newer -> assertEquals(older.indices.last, newer.indices.first) }
            for (window in pages + all) {
                assertEquals(window.indices.first, window.indexAt(-.5f))
                assertEquals(window.indices.last, window.indexAt(1.5f))
                for (index in window.indices) assertEquals(index, window.indexAt(window.xFraction(index)))
            }
        }
        val recent = ProgressWindow(14, 0)
        assertEquals(2..13, recent.indices)
        assertEquals(0f, recent.xFraction(2))
        assertEquals(1f, recent.xFraction(13))
        assertEquals(7, recent.indexAt(.49f))
        assertEquals(8, recent.indexAt(.51f))
    }

    @Test fun bodyweightOnlyDefaultsToRepsAndCentersTheFirstSession() {
        val first = set(1, 1, 0.0)
        val solo = strengthMetrics(history(listOf(first))).single()
        assertEquals("Reps", solo.label)
        assertEquals("1 rep", solo.display(solo.points.single().value!!))
        assertEquals(.5f, ProgressWindow(1, 0).xFraction(0))
        assertEquals(listOf(0..0), solo.segments(0..0))
        assertEquals(0, solo.recordIndex)
        val reps = strengthMetrics(history(listOf(first, set(2, 15, 0.0), set(3, 12, 0.0)))).single()
        assertEquals(listOf(1.0, 15.0, 12.0), reps.points.map { it.value })
        assertEquals(1, reps.recordIndex)
        assertEquals(2, reps.latestIndex)
        assertTrue(reps.scale.ticks.all { it % 1 == 0.0 })
    }

    @Test fun zeroIsAnObservedLoadInMixedHistoryButCannotSupplyAnEstimate() {
        val (weight, _, estimate) = strengthMetrics(history(listOf(set(1, 5), set(2, 8, 0.0))))
        assertEquals(listOf(100.0, 0.0), weight.points.map { it.value })
        assertEquals(listOf(0..1), weight.segments(0..1))
        assertEquals(1f, weight.scale.yFraction(0.0))
        assertNull(estimate.points.last().value)
        assertEquals(0, estimate.latestIndex)
    }

    @Test fun equalTimestampsKeepDistinctSlotsOrderedBySessionId() {
        val earlierId = set(1, 1).copy(performedAt = 50)
        val laterId = set(2, 5).copy(performedAt = 50)
        val (weight, reps, estimate) = strengthMetrics(history(listOf(laterId, earlierId)))
        for (metric in listOf(weight, reps, estimate)) {
            assertEquals(
                listOf(ChartWorkout.Strength(1, 50), ChartWorkout.Strength(2, 50)),
                metric.points.map { it.workout },
            )
        }
        assertEquals(listOf("100 kg × 1", "100 kg × 5"), weight.points.map { it.detail })
        assertEquals(listOf(1..1), estimate.segments(0..1))
        assertEquals(0, weight.recordIndex)
        assertEquals(1, weight.latestIndex)
    }

    @Test fun oneSessionRetainsDifferentSourcesForWeightRepsAndEstimatedMax() {
        val heavy = set(1, 1, 100.0)
        val source = set(1, 8, 90.0)
        val longest = set(1, 12, 70.0)
        val history = history(listOf(heavy, source, longest))
        val (weight, reps, estimate) = strengthMetrics(history)
        assertSame(source, history.sessions.single().bestEstimate?.sourceSet)
        assertSame(longest, history.sessions.single().mostReps)
        assertEquals("100 kg × 1", weight.points.single().detail)
        assertEquals("70 kg × 12", reps.points.single().detail)
        assertEquals("From 90 kg × 8", estimate.points.single().detail)
        assertEquals(114.0, estimate.points.single().value!!, 1e-9)
    }

    @Test fun eachRepCountKeepsItsHeaviestSetIncludingTiesAndHighRepSets() {
        val single = set(2, 1, 110.0)
        val five = set(1, 5, 100.0)
        val twelve = set(3, 12, 60.0)
        val history = history(listOf(
            set(3, 5, 100.0), twelve, single, set(2, 5, 220.0, LoadUnit.Pounds),
            five, set(1, 12, 40.0), set(3, 12, 55.0),
        ))
        assertEquals(listOf(1, 5, 12), history.recordsByReps.keys.toList())
        assertSame(single, history.recordsByReps[1])
        assertSame(five, history.recordsByReps[5])
        assertSame(twelve, history.recordsByReps[12])
        val (_, reps, estimate) = strengthMetrics(history)
        assertEquals(0, reps.recordIndex)
        assertEquals(0, estimate.recordIndex)
        assertEquals(2, estimate.latestIndex)
    }

    @Test fun estimateLineBreaksAtMissingRunsIncludingPageEdges() {
        val sets = listOf(1, 5, 5, 1, 11, 6, 1, 7, 8, 1).mapIndexed { i, reps -> set(i + 1, reps) }
        val estimate = strengthMetrics(history(sets)).last()
        assertEquals(listOf(1..2, 5..5, 7..8), estimate.segments(0..9))
        assertEquals(listOf(2..2, 5..5, 7..7), estimate.segments(2..7))
        assertTrue(estimate.segments(3..4).isEmpty())
        assertEquals(8, estimate.recordIndex)
        assertEquals(8, estimate.latestIndex)
    }

    @Test fun tinyPositiveLoadsAndEstimatesRemainDistinctFromBodyweight() {
        val (weight, _, estimate) = strengthMetrics(history(listOf(set(1, 6, 1e-10))))
        for (metric in listOf(weight, estimate)) {
            val point = metric.points.single()
            assertNotEquals("0 kg", metric.display(point.value!!))
            assertNotEquals("0 kg × 6", point.detail.removePrefix("From "))
        }
    }

    @Test fun finiteWeightsAlwaysHaveDistinctFiniteAxisBounds() {
        for (value in listOf(Double.MIN_VALUE, 3.963e-320, 1e-10, 0.125, 200.0, Double.MAX_VALUE)) {
            val metric = strengthMetrics(history(listOf(set(1, 1, value)))).first()
            val axis = metric.scale
            assertTrue(axis.ticks.size >= 2)
            assertTrue(axis.ticks.all { it.isFinite() })
            assertTrue(axis.ticks.zipWithNext().all { (a, b) -> a < b })
            assertTrue(axis.yFraction(value) in 0f..1f)
        }
    }

    @Test fun overflowInPoundEstimateSwitchesBothMassAxesToKilograms() {
        val (weight, _, estimate) = strengthMetrics(history(listOf(set(1, 10, Double.MAX_VALUE, LoadUnit.Pounds))))
        for (metric in listOf(weight, estimate)) {
            assertEquals("kg", metric.unit)
            val value = metric.points.single().value!!
            assertTrue(value.isFinite())
            assertTrue(metric.scale.yFraction(value).isFinite())
            assertTrue(metric.points.single().detail.contains("lb"))
        }
    }
}
