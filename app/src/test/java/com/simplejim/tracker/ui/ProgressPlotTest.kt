package com.simplejim.tracker.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import com.simplejim.tracker.ChartWorkout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressPlotTest {
    private fun plot(values: List<Double?>, width: Float, page: Int? = null, density: Float = 1f): ProgressPlot {
        val points = values.mapIndexed { index, value ->
            ProgressPoint(ChartWorkout.Strength(index + 1L, 100L), value, "")
        }
        return ProgressPlot(
            ProgressMetric("Weight", "lb", points) { it.toString() },
            ProgressWindow(points.size, page), Size(width, 160f * density), Density(density),
        )
    }

    @Test fun singleRecordUsesTheCenteredMarkerAndDensityAdjustedRadius() {
        val plot = plot(listOf(100.0), width = 600f, density = 2f)
        assertEquals(Offset(300f, 160f), plot.location(0))
        assertEquals(0, plot.hitTest(Offset(330f, 160f), current = 0))
        assertNull(plot.hitTest(Offset(300f, 210f), current = 0))
    }

    @Test fun pagedHitsUseGlobalSessionIndicesIncludingBothEnds() {
        val plot = plot(List(15) { 100.0 }, width = 244f, page = 0)
        assertEquals(3, plot.hitTest(Offset(12f, 80f), current = 14))
        assertEquals(8, plot.hitTest(Offset(112f, 80f), current = 14))
        assertEquals(14, plot.hitTest(Offset(232f, 80f), current = 14))
    }

    @Test fun nearestPointUsesBothAxesButAMissingSlotNeverOpensANeighbor() {
        val line = plot(listOf(0.0, 100.0, 0.0), width = 56f)
        val tap = Offset(26f, 148f)
        assertEquals(1, line.indexAt(tap.x))
        assertEquals(0, line.hitTest(tap, current = 2))
        assertNull(line.hitTest(Offset(28f, 80f), current = 2))

        val gap = plot(listOf(0.0, null, 100.0), width = 56f)
        assertNull(gap.hitTest(tap, current = 2))
    }

    @Test fun denseViewsAllowPreciseTapsWhileGivingVisibleMarkersPriority() {
        val plot = plot(List(41) { 100.0 }, width = 224f)
        assertEquals(20, plot.hitTest(plot.location(20), current = 32))
        assertNull(plot.hitTest(plot.location(20) + Offset(0f, 9f), current = 32))
        assertEquals(0, plot.hitTest(plot.location(1), current = 32))
        assertEquals(32, plot.hitTest(plot.location(33), current = 32))
    }
}
