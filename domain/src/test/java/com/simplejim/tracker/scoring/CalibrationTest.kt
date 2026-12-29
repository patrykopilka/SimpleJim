package com.simplejim.tracker.scoring

import com.simplejim.tracker.strength.EnteredLoad
import com.simplejim.tracker.strength.LoadUnit
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalibrationTest {
    private val today = LocalDate.of(2026, 3, 3)
    private val listed = 0.80
    private fun test(daysAgo: Long, kg: Double = 100.0) = TestedMax(today.minusDays(daysAgo), kg)

    private fun fromPounds(daysAgo: Long, pounds: Double, reps: Int): TestedMax {
        val kg = EnteredLoad(pounds, LoadUnit.Pounds).toKilograms()
        return TestedMax(today.minusDays(daysAgo), requireNotNull(setMaxKg(kg, reps)), reps)
    }

    private fun calibrateDays(vararg variations: Double): Calibration? = calibrate(
        variations.indices.map { test(it.toLong()) },
        variations.mapIndexed { i, kg -> test(i.toLong(), kg) },
        listed,
        today,
    )

    private fun assertCalibration(pairs: Int, ratio: Double, result: Calibration?) {
        assertEquals(pairs, requireNotNull(result).pairs)
        assertEquals(ratio, result.ratio, 1e-12)
    }

    @Test
    fun pairWindowIsInclusiveInEitherOrderAndOnePairUnlocksOnlyListedRatio() {
        for (gap in listOf(28L, 29L)) {
            val expected = if (gap == 28L) Calibration(listed, 1) else null
            assertEquals(expected, calibrate(listOf(test(gap)), listOf(test(0, 95.0)), listed, today))
            assertEquals(expected, calibrate(listOf(test(0)), listOf(test(gap, 95.0)), listed, today))
        }
    }

    @Test
    fun expiresAfterDay365FromTheLaterTestWithoutRecyclingEitherPartner() {
        val base = listOf(test(393))
        val variation = listOf(test(365, 70.0))
        assertCalibration(1, listed, calibrate(base, variation, listed, today))
        assertNull(calibrate(base, variation, listed, today.plusDays(1)))
        val oldPairAndNewerVariation = listOf(test(390, 80.0), test(365, 85.0))
        assertNull(calibrate(base, oldPairAndNewerVariation, listed, today))
        val reversed = listOf(test(393, 70.0))
        assertCalibration(1, listed, calibrate(listOf(test(365)), reversed, listed, today))
        assertNull(calibrate(listOf(test(365)), reversed, listed, today.plusDays(1)))
    }

    @Test
    fun dailyTestsShareTheInclusiveShortSetCutoffOnBothSidesOfTheRatio() {
        // A second 0.8 pair makes the selected first ratio visible in the median.
        val long = fromPounds(1, 120.0, 7) // Estimate 146 lb.
        fun withSingle(single: Double) = listOf(long, fromPounds(1, single, 1))
        val direct = listOf(fromPounds(1, 180.0, 1), test(0))
        val variation = listOf(fromPounds(1, 110.0, 1), test(0, 80.0))
        for ((single, expected) in listOf(138.70 to 138.70, 138.69 to 146.0)) {
            val bases = withSingle(single) + test(0)
            val alternatives = withSingle(single) + test(0, 80.0)
            assertCalibration(2, (110.0 / expected + listed) / 2, calibrate(bases, variation, listed, today))
            assertCalibration(2, (expected / 180.0 + listed) / 2, calibrate(direct, alternatives, listed, today))
        }
    }

    @Test
    fun eachDailyBestCanVoteOnlyOnceEvenWithUnsortedOverlappingTests() {
        val base = listOf(test(0, 120.0), test(14, 90.0), test(14), test(0, 110.0))
        val variation = listOf(test(0, 84.0), test(7, 110.0), test(8, 60.0), test(8, 70.0))
        // First pair 70 / 100, second pair 110 / 120. The last variation has no partner.
        val median = (0.70 + 110.0 / 120) / 2
        assertCalibration(2, median, calibrate(base, variation, listed, today))
        assertCalibration(2, median, calibrate(base.reversed(), variation.reversed(), listed, today))
        assertCalibration(1, listed, calibrate(base, listOf(test(0, 80.0)), listed, today))
    }

    @Test
    fun pastSnapshotsKnowOnlyTestsOnOrBeforeThatDay() {
        val base = listOf(test(9), test(3))
        val variation = listOf(test(7, 70.0), test(0, 78.0))
        assertNull(calibrate(base, variation, listed, today.minusDays(8)))
        assertCalibration(1, listed, calibrate(base, variation, listed, today.minusDays(1)))
        assertCalibration(2, 0.74, calibrate(base, variation, listed, today))
    }

    @Test
    fun medianUsesVariationOverDirectAndIncludesExactly25PercentDeviations() {
        assertCalibration(2, 0.80, calibrateDays(60.0, 100.0))
        assertCalibration(3, 0.87, calibrateDays(95.0, 60.0, 87.0))
        assertCalibration(4, 0.81125, calibrateDays(94.0, 83.25, 70.0, 79.0))
    }

    @Test
    fun frontSquatAtExactly25PercentBelowListedRatioSurvivesMaxCalculation() {
        fun pair(frontLb: Double) = calibrate(
            listOf(fromPounds(12, 275.0, 3)), listOf(fromPounds(1, frontLb, 3)), 0.80, today,
        )
        assertNull(pair(164.99))
        assertCalibration(1, 0.80, pair(165.0))
        assertCalibration(1, 0.80, pair(165.01))
    }

    @Test
    fun smithBenchAtExactly25PercentAboveListedRatioSurvivesMaxCalculation() {
        fun pair(smithLb: Double) = calibrate(
            listOf(fromPounds(12, 200.0, 2)), listOf(fromPounds(1, smithLb, 2)), 0.97, today,
        )
        assertCalibration(1, 0.97, pair(242.49))
        assertCalibration(1, 0.97, pair(242.5))
        assertNull(pair(242.51))
    }

    @Test
    fun threeOutliersAllowExactly25PercentSpreadAfterMaxCalculation() {
        val direct = (0L..2L).map { fromPounds(it, 275.0, 5) }
        fun pairs(largestLb: Double) = calibrate(
            direct,
            listOf(fromPounds(2, 100.0, 5), fromPounds(1, 110.0, 5), fromPounds(0, largestLb, 5)),
            listed,
            today,
        )
        assertCalibration(3, 0.40, pairs(124.99))
        assertCalibration(3, 0.40, pairs(125.0))
        assertNull(pairs(125.01))
    }

    @Test
    fun outliersNeedThreeConsistentIndependentPairsOnTheSameSide() {
        assertNull(calibrateDays(59.99, 57.0, 100.01, 111.0))
        assertNull(calibrateDays(110.0, 120.0, 137.51))
        assertCalibration(1, listed, calibrateDays(55.0, 53.0, 90.0))
        assertCalibration(3, 0.53, calibrateDays(55.0, 53.0, 52.0, 18.0))
        assertCalibration(3, 1.20, calibrateDays(110.0, 120.0, 137.5))
        assertCalibration(4, 1.10, calibrateDays(110.0, 110.0, 110.0, 115.0))
    }

    @Test
    fun expiredPairCannotConfirmAnOutlier() {
        val base = listOf(test(365), test(60), test(0))
        val variation = base.map { it.copy(kg = 50.0) }
        assertCalibration(3, 0.5, calibrate(base, variation, listed, today))
        assertNull(calibrate(base, variation, listed, today.plusDays(1)))
    }

    @Test
    fun invalidInputCannotUnlockAnEstimateOrCrowdOutAValidTest() {
        val base = listOf(test(0))
        val variation = listOf(test(0, 85.0))
        assertNull(calibrateDays())
        for (bad in listOf(-1.0, 0.0, Double.POSITIVE_INFINITY, Double.NaN)) {
            assertNull(calibrate(base, variation, bad, today))
            assertNull(calibrate(listOf(test(0, bad)), variation, listed, today))
            assertNull(calibrate(base, listOf(test(0, bad)), listed, today))
            assertCalibration(1, listed, calibrate(base + test(0, bad), variation, listed, today))
        }
    }

    @Test
    fun elapsedAheadOfLocalDateTestsKeepTheirRealDayForPairingAndDailyBests() {
        val away = test(-1, 80.0)
        fun current(gap: Long) = calibrate(listOf(test(gap)), listOf(away), listed, today, LocalDate.MAX)
        assertCalibration(1, listed, current(27)) // 28 days apart.
        assertNull(current(28))
        assertNull(calibrate(listOf(test(27)), listOf(away), listed, today))
        val twoDays = calibrate(
            listOf(test(0), test(-1)), listOf(test(0, 80.0), away), listed, today, LocalDate.MAX,
        )
        assertCalibration(2, listed, twoDays)
    }
}
