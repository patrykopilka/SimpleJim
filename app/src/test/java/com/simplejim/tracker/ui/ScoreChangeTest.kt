package com.simplejim.tracker.ui

import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.Conversion
import com.simplejim.tracker.scoring.GroupScore
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.LiftScore
import com.simplejim.tracker.scoring.MatchedProgress
import com.simplejim.tracker.scoring.Performance
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.Variation
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScoreChangeTest {
    private val cutoff = LocalDate.of(2026, 11, 22)
    private val today = cutoff.plusMonths(1)
    private val earlier = Performance(
        SetKey(1, 0, 0), "Paused Bench Press", cutoff.minusDays(10), Lift.BENCH, 100.0, 215.0, 8, Confirmation(),
    )
    private val latest = earlier.copy(key = SetKey(2, 0, 0), day = today, maxKg = 105.0, loggedLb = 225.0)
    private val bench = LiftScore(Lift.BENCH, earlier, 125.0, 100.0, null, true)
    private val updated = bench.copy(source = latest, maxKg = 105.0)
    private val row = bench.copy(
        lift = Lift.ROW, source = earlier.copy(key = SetKey(1, 1, 0), name = "Pendlay Row", movement = Lift.ROW),
    )

    private fun reading(day: LocalDate, vararg lifts: LiftScore) = GroupReading(
        day, GroupScore(lifts.first().score, false, false), lifts.toList(),
    )

    private fun change(now: LiftScore, before: LiftScore = bench) =
        requireNotNull(scoreChange(reading(cutoff, before), reading(today, now)))

    @Test
    fun sameSourcesAndDisplayPrecisionAreDistinctFromProgress() {
        assertEquals("carried forward", change(bench).summary)
        assertEquals("unchanged", change(updated.copy(maxKg = 100.01)).summary)
        assertEquals(ScoreChange("higher", "Earlier · 80  (+4)"), change(updated))
        assertEquals("lower", change(updated.copy(maxKg = 95.0)).summary)
        assertEquals("higher", change(updated.copy(source = latest.copy(name = " PAUSED-bench  press"))).summary)
        assertEquals("Effort unknown", reading(cutoff, bench).flags)
        assertEquals("Effort unknown · Bench-based target", reading(cutoff, row).flags)
        assertEquals("Effort unknown · Includes bench-based targets", reading(cutoff, bench, row).flags)
        assertEquals("80", reading(cutoff, bench).value)
    }

    @Test
    fun missingAndChangedComponentsKeepTheirSnapshotsWithoutADelta() {
        assertNull(scoreChange(null, null))
        val first = reading(cutoff, bench, row)
        val second = reading(today, updated)
        assertEquals("earlier only", scoreChange(first, null)?.summary)
        assertEquals("new", scoreChange(null, second)?.summary)
        assertEquals("Earlier · 80 · Different lifts", scoreChange(first, second)?.label)
        assertEquals("not compared", scoreChange(reading(cutoff, row), second)?.summary)
        assertEquals("higher", scoreChange(first, reading(today, updated, row))?.summary)
        val oldRow = row.copy(source = row.source.copy(day = today.minusDays(91)))
        assertEquals("not compared", scoreChange(reading(cutoff, bench, oldRow), reading(today, updated, oldRow))?.summary)
    }

    @Test
    fun anOlderRecordRemainsVisibleWithoutImplyingRecentProgress() {
        val old = bench.copy(source = earlier.copy(day = cutoff.minusDays(91)))
        assertEquals("not compared", change(updated, old).summary)
        assertEquals("carried forward", change(old, old).summary)
        assertEquals("higher", change(updated, bench.copy(source = earlier.copy(day = cutoff.minusDays(90)))).summary)
        assertEquals("not compared", scoreChange(reading(cutoff, bench), reading(today.plusDays(91), updated))?.summary)
        assertEquals("not compared", change(updated.copy(source = latest.copy(day = cutoff))).summary)
        assertEquals("not compared", change(updated.copy(source = latest.copy(day = cutoff.minusDays(5)))).summary)
    }

    @Test
    fun suppressChangesInExerciseRepsReviewReferenceOrTransfer() {
        val dumbbells = latest.copy(name = "Dumbbell Bench Press", movement = Variation.DUMBBELL_BENCH)
        val converted = updated.copy(source = dumbbells, conversion = Conversion(0.84, 0))
        val first = converted.copy(source = dumbbells.copy(key = earlier.key, day = earlier.day))
        for (different in listOf(
            updated.copy(source = latest.copy(reps = 5)),
            updated.copy(source = latest.copy(confirmation = Confirmation(true))),
            updated.copy(source = latest.copy(confirmation = Confirmation(true, true))),
            updated.copy(source = latest.copy(name = "Bench Press")),
            updated.copy(expectedKg = 125.1),
            converted,
        )) assertEquals("not compared", change(different).summary)
        assertEquals("unchanged", change(converted, first).summary)
        assertEquals("not compared", change(converted.copy(conversion = Conversion(0.80, 2)), first).summary)
    }

    @Test
    fun matchedLoadUsesEnteredUnitsAndHandlesZeroAddedWeightAndDecimalDifferences() {
        assertEquals("+10 lb (+4.65%)", MatchedProgress(earlier, latest).loadChange())
        val pull = earlier.copy(movement = Lift.PULL_UP, loggedLb = 0.0)
        val weighted = pull.copy(loggedLb = 10.0)
        assertEquals("+10 lb added", MatchedProgress(pull, weighted).loadChange())
        assertEquals("-10 lb added (-100%)", MatchedProgress(weighted, pull).loadChange())
        assertEquals("Same load", MatchedProgress(pull, pull).loadChange())
        val press = earlier.copy(movement = Variation.DUMBBELL_BENCH, loggedLb = 80.1)
        assertEquals("+0.1 lb each (+0.12%)", MatchedProgress(press, press.copy(loggedLb = 80.2)).loadChange())
    }
}
