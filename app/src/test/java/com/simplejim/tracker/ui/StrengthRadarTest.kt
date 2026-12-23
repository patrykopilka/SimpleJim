package com.simplejim.tracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthRadarTest {
    @Test
    fun unscoredGroupsLeaveGapsAndAnEmptyChartStillIncludesElite() {
        val scale = radarScale(listOf(RadarAxis("Back", null), RadarAxis("Chest", null, null)))
        assertEquals(120.0, scale.maximum, 0.0)
        for (score in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(scale.fraction(score))
        }
        assertEquals(100f / 120f, requireNotNull(scale.fraction(100.0)), 0.0001f)
    }

    @Test
    fun bothDatesUseTheLargerMaximumEvenWhenTheCurrentGroupIsMissing() {
        val now = radarScale(listOf(RadarAxis("Back", 175.0), RadarAxis("Chest", 75.0, 100.0)))
        val earlier = radarScale(listOf(RadarAxis("Back", null, 175.0), RadarAxis("Chest", 100.0, 75.0)))
        assertEquals(now, earlier)
        assertTrue(now.maximum >= 175.0)
        assertEquals(0.75f, requireNotNull(now.fraction(75.0)) / requireNotNull(now.fraction(100.0)), 0.0001f)
    }

    @Test
    fun highScoresExpandTheScaleWithoutUnboundedRingsOrFloatOverflow() {
        for (score in listOf(120.1, 160.1, 190.0, 201.0, 403.5, 1000.0, Double.MAX_VALUE)) {
            val scale = radarScale(listOf(RadarAxis("Chest", score)))
            assertTrue(scale.rings in 1..8)
            assertTrue(scale.maximum >= score)
            assertTrue(requireNotNull(scale.fraction(score)) in 0.5f..1f)
        }
    }
}
