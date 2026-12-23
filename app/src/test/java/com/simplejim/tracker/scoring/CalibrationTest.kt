package com.simplejim.tracker.scoring

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalibrationTest {
    private val today = LocalDate.of(2026, 3, 3)
    private val listed = 0.80
    private fun test(daysAgo: Long, kg: Double = 100.0) = TestedMax(today.minusDays(daysAgo), kg)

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
    fun expiresAfterDay180FromTheLaterTestWithoutRecyclingEitherPartner() {
        val base = listOf(test(208))
        val variation = listOf(test(180, 70.0))
        assertCalibration(1, listed, calibrate(base, variation, listed, today))
        assertNull(calibrate(base, variation, listed, today.plusDays(1)))
        val oldPairAndNewerVariation = listOf(test(205, 80.0), test(180, 85.0))
        assertNull(calibrate(base, oldPairAndNewerVariation, listed, today))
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
        val base = listOf(test(180), test(60), test(0))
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
}
