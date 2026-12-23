package com.simplejim.tracker.standards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StandardsDataTest {
    private val templates = sequenceOf("Sample\t1\tweight", "Other\t0\t")
    private val unweighted = sequenceOf("Sample\t1\t", "Other\t0\t")
    private val row = "Sample\tF\tkg\tage\t25\t2\t3\t3\t4.5\t5"

    @Test fun readsTemplatesAndDistinctReferenceGroups() {
        val catalog = parseCatalog(templates, sequenceOf(row, row.replace("age\t25", "overall\t")))
        assertEquals(listOf(ExerciseTemplate("Sample", hasStandards = true, load = LoadConvention.TOTAL), ExerciseTemplate("Other")), catalog.templates)
        val rows = catalog.standards.getValue("Sample")
        assertEquals(listOf(25.0, null), rows.map { it.axis })
        assertEquals(listOf(2.0, 3.0, 3.0, 4.5, 5.0), rows.first().levels)
    }

    @Test fun rejectsUnknownOrDuplicateReferencesAndMismatchedIndexes() {
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, emptySequence()) }
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, sequenceOf(row, row)) }
        assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates + "sample\t0\t", sequenceOf(row)) }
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

    @Test fun appliesOnlyTheExplicitEquipmentConventionForAWeightedExercise() {
        val named = sequenceOf("Sample\t1\tdumbbell")
        val record = parseCatalog(named, sequenceOf(row)).templates.single()
        assertEquals(LoadConvention.DUMBBELL, record.load)
        for (bad in listOf("Sample\t1\t", "Sample\t0\tbar", "Sample\t1\tunknown")) {
            assertThrows(IllegalArgumentException::class.java) { parseCatalog(sequenceOf(bad), sequenceOf(row)) }
        }
    }

    @Test fun ratiosAreOverallReferencesOnlyForWeightedLifts() {
        val ratio = "Sample\tF\tratio\toverall\t\t0.00\t0.25\t0.50\t0.75\t1.00"
        val male = ratio.replace("\tF\t", "\tM\t")
        val rows = parseCatalog(templates, sequenceOf(row, ratio, male)).standards.getValue("Sample")
        assertEquals(listOf("F", "M"), rows.filter { it.unit == "ratio" }.map { it.sex })
        assertEquals(listOf(0.0, 0.25, 0.5, 0.75, 1.0), rows.last().levels)
        for (bad in listOf(
            ratio.replace("overall\t", "age\t25"),
            ratio.replace("overall\t", "bodyweight\t70"),
            ratio.replace("overall\t", "overall\t10"),
            ratio.replace("0.00", "-0.01"),
            ratio.replace("0.25", "0.251"),
            ratio.replace("1.00", "10000000000000000.01"),
            ratio.replace("0.00", "<1"),
        )) {
            assertThrows(IllegalArgumentException::class.java) { parseCatalog(templates, sequenceOf(row, male, bad)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(unweighted, sequenceOf(row.replace("kg", "reps").replace("4.5", "4"), ratio, male))
        }
    }

    @Test fun repThresholdsPreserveBoundsAndIndependentBodyweightUnits() {
        val lb = "Sample\tM\treps\tbodyweight\t110\t<1\t<1\t5\t8\t9"
        val kg = lb.replace("reps", "reps-kg").replace("5\t8", "7\t8")
        val rows = parseCatalog(unweighted, sequenceOf(lb, kg)).standards.getValue("Sample")
        assertEquals(listOf("lb", "kg"), rows.map { it.bodyweightUnit })
        assertEquals(listOf(null, null, 5.0, 8.0, 9.0), rows.first().levels)
        assertEquals("Novice", highestBand(comparisonValue("1", "reps"), rows.first().levels))
        assertEquals("Intermediate", highestBand(comparisonValue("5", "reps"), rows.first().levels))
        assertEquals("Novice", highestBand(comparisonValue("5", "reps"), rows.last().levels))
        assertEquals(null, highestBand(comparisonValue("2", "reps"), List(5) { null }))
        for (bad in listOf(lb.replace("5", "2.1"), lb.replace("8", "<1"), lb.replace("reps", "kg"))) {
            assertThrows(IllegalArgumentException::class.java) { parseCatalog(unweighted, sequenceOf(bad)) }
        }
    }

    @Test fun durationInSecondsIsIndependentOfTheBodyweightUnit() {
        val kg = "Sample\tF\tsec-kg\tbodyweight\t65\t1\t3\t5\t7\t9"
        val row = parseCatalog(unweighted, sequenceOf(kg)).standards.getValue("Sample").single()
        assertEquals("sec", row.unit)
        assertEquals("kg", row.bodyweightUnit)
        assertEquals("Intermediate", highestBand(comparisonValue("5.5", row.unit), row.levels))
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(unweighted, sequenceOf(kg.replace("bodyweight", "age")))
        }
    }

    @Test fun assistedAndAddedLoadsHaveIndependentSignedThresholds() {
        val signed = "Sample\tF\tload-kg\tbodyweight\t60\t-10\t-0\t5\t12\t20"
        val row = parseCatalog(unweighted, sequenceOf(signed)).standards.getValue("Sample").single()
        assertEquals("kg", row.bodyweightUnit)
        fun result(input: String) = highestBand(comparisonValue(input, row.unit), row.levels, row.unit.isSignedLoad())
        assertEquals(null, result("-11"))
        assertEquals("Beginner", result("−9,5"))
        assertEquals("Novice", result("0"))
        assertEquals("Intermediate", result("+5"))
        assertEquals(null, result("--2"))
        assertEquals(null, result("+"))
        assertEquals(null, comparisonValue("-10", "kg"))
        assertEquals(null, comparisonValue("0", "lb"))
        assertThrows(IllegalArgumentException::class.java) {
            parseCatalog(templates, sequenceOf(signed.replace("load-kg", "kg")))
        }
    }
}
