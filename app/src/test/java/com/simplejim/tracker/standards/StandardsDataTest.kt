package com.simplejim.tracker.standards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StandardsDataTest {
    private val templates = sequenceOf("Sample\t1", "Other\t0")
    private val row = "Sample\tF\tkg\tage\t25\t2\t3\t3\t4.5\t5"

    @Test fun readsTemplatesAndDistinctReferenceGroups() {
        val catalog = parseCatalog(templates, sequenceOf(row, row.replace("age\t25", "overall\t")))
        assertEquals(listOf(ExerciseTemplate("Sample", hasStandards = true), ExerciseTemplate("Other")), catalog.templates)
        val rows = catalog.standards.getValue("Sample")
        assertEquals(listOf(25.0, null), rows.map { it.axis })
        assertEquals(listOf(2.0, 3.0, 3.0, 4.5, 5.0), rows.first().levels)
    }

    @Test fun rejectsUnknownOrDuplicateReferencesAndMismatchedIndexes() {
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, emptySequence()) }
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, sequenceOf(row, row)) }
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates + "sample\t0", sequenceOf(row)) }
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(templates, sequenceOf(row.replace("Sample", "Other")))
        }
    }

    @Test fun rejectsBadUnitsDimensionsAndUnreliableThresholds() {
        for ((a, b) in listOf(
            "F" to "X", "kg" to "st", "age" to "overall", "age" to "height", "25" to "0", "25" to "",
            "4.5" to "NaN", "4.5" to "3\t4", "4.5" to "1", "4.5" to "-4", "4.5" to "4e-1",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                parseCatalog(templates, sequenceOf(row.replace(a, b)))
            }
        }
    }

    @Test fun repThresholdsPreserveBoundsAndIndependentBodyweightUnits() {
        val lb = "Sample\tM\treps\tbodyweight\t110\t<1\t<1\t5\t8\t9"
        val kg = lb.replace("reps", "reps-kg").replace("5\t8", "7\t8")
        val rows = parseCatalog(templates, sequenceOf(lb, kg)).standards.getValue("Sample")
        assertEquals(listOf("lb", "kg"), rows.map { it.bodyweightUnit })
        assertEquals(listOf(null, null, 5.0, 8.0, 9.0), rows.first().levels)
        assertEquals("Novice", highestBand(comparisonValue("1", "reps"), rows.first().levels))
        assertEquals("Intermediate", highestBand(comparisonValue("5", "reps"), rows.first().levels))
        assertEquals("Novice", highestBand(comparisonValue("5", "reps"), rows.last().levels))
        assertEquals(null, highestBand(comparisonValue("2", "reps"), List(5) { null }))
        for (bad in listOf(lb.replace("5", "2.1"), lb.replace("8", "<1"), lb.replace("reps", "kg"))) {
            assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, sequenceOf(bad)) }
        }
    }

    @Test fun durationInSecondsIsIndependentOfTheBodyweightUnit() {
        val kg = "Sample\tF\tsec-kg\tbodyweight\t65\t1\t3\t5\t7\t9"
        val row = parseCatalog(templates, sequenceOf(kg)).standards.getValue("Sample").single()
        assertEquals("sec", row.unit)
        assertEquals("kg", row.bodyweightUnit)
        assertEquals("Intermediate", highestBand(comparisonValue("5.5", row.unit), row.levels))
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(templates, sequenceOf(kg.replace("bodyweight", "age")))
        }
    }
}
