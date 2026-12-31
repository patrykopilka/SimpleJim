package com.simplejim.tracker.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioEditingTest {
    @Test fun allFormsRoundTripWithoutRoundingOrFillingOptionalValues() {
        for (kind in CardioKind.entries) {
            for (unit in DistanceUnit.entries) {
                for (optional in listOf("", "0", "0.001", "19.999")) {
                    val fields = CardioDraft("12:34:56", "1.005", unit, optional, "123.456", optional)
                    val saved = (fields.toCardioEntry(kind) as CardioInputResult.Valid).entry
                    val draft = saved.toCardioDraft()
                    assertEquals(fields.duration, draft.duration)
                    if (kind == CardioKind.STAIRS) {
                        assertEquals(fields.floors, draft.floors)
                        assertEquals(optional, draft.level)
                    } else {
                        assertEquals(unit, draft.unit)
                        assertEquals("1.005", draft.distance)
                        if (kind == CardioKind.TREADMILL) assertEquals(optional, draft.incline)
                    }
                    assertEquals(CardioInputResult.Valid(saved), draft.toCardioEntry(kind))
                }
            }
        }
    }

    @Test fun negativeGradesAreExactAndUnknownUnitsRequireCorrection() {
        val entry = CardioEntry("", 0, "TREADMILL", 59, 125, "KILOMETER", -1)
        assertEquals("-0.001", entry.toCardioDraft().incline)
        assertEquals("0:59", entry.toCardioDraft().duration)
        assertEquals(CardioInputResult.Valid(entry), entry.toCardioDraft().toCardioEntry(CardioKind.TREADMILL))
        val damaged = entry.copy(distanceUnit = "unknown", detailsIncomplete = true)
        assertTrue(damaged.toCardioDraft().toCardioEntry(CardioKind.TREADMILL) is CardioInputResult.Invalid)
    }
}
