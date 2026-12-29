package com.simplejim.tracker.scoring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunningLevelTest {
    private val male = Athlete(Sex.MALE, 58, 217.5 * 0.45359237)
    private val mileKm = 1.609344

    private fun level(athlete: Athlete, t5: Double) = requireNotNull(runningLevel(athlete, t5))

    @Test
    fun fiveKilometresKeepsTheLoggedTimeAndUsesAnUnadjustedAgeGrade() {
        assertEquals(1800.0, equivalent5kSeconds(1800, 5.0), 0.0)
        val run = level(male, 1800.0)
        assertEquals(1654.30276396, run.targetSeconds, 1e-8)
        assertEquals(88.10767383, run.score, 1e-8)
        assertEquals(52.00513965, run.ageGrade, 1e-8)
        assertEquals(run.ageGrade, level(male.copy(bodyweightKg = 75.0), 1800.0).ageGrade, 0.0)
    }

    @Test
    fun scoresUseUnroundedEquivalentTimesFromOneMileToAMarathon() {
        fun run(seconds: Long, km: Double) = level(male, equivalent5kSeconds(seconds, km))
        assertEquals(1829.06495624, equivalent5kSeconds(3840, 10.0), 1e-8)
        assertEquals(86.0, run(3840, 10.0).score, 0.1)
        assertEquals(102.5, run(480, mileKm).score, 0.1)
        assertEquals(56.2, run(2340, 3 * mileKm).score, 0.1)
        assertEquals(92.7, run(1680, 5 * mileKm).ageGrade, 0.1)
        assertEquals(88.11451494, run(8400, 21.0975).score, 1e-8)
        assertEquals(91.9, run(18000, 42.195).score, 0.1)
    }

    @Test
    fun distanceExponentChangesOnlyBeyondTheHalfMarathon() {
        assertEquals(1799.91596068, equivalent5kSeconds(8400, 21.0974), 1e-8)
        assertEquals(1799.90683207, equivalent5kSeconds(8400, 21.0975), 1e-8)
        assertEquals(1799.89710635, equivalent5kSeconds(8400, 21.0976), 1e-8)
    }

    @Test
    fun onlyScoresBelowTargetUseThePowerCurve() {
        val target = level(male, 1800.0).targetSeconds
        assertEquals(100.0, level(male, target).score, 0.0)
        assertEquals(110.0, level(male, target / 1.1).score, 1e-9)
        assertEquals(72.9, level(male, target / 0.81).score, 1e-9)
    }

    @Test
    fun benchmarksUseSexAndInterpolatedAge() {
        val female = Athlete(Sex.FEMALE, 28, 65.0)
        assertEquals(102.8, level(female, 1440.0).score, 0.1)
        assertEquals(103.5, level(female.copy(age = 45), equivalent5kSeconds(3300, 10.0)).score, 0.1)
        assertEquals(114.9, level(Athlete(Sex.MALE, 30, 75.0), 1080.0).score, 0.1)
    }

    @Test
    fun scoringStartsAtEighteenAndHoldsTheAgeNinetyFactor() {
        assertNull(runningLevel(male.copy(age = 17), 1800.0))
        fun grade(age: Int) = level(male.copy(age = age), 1800.0).ageGrade
        assertEquals(100 * 769.0 / 0.9995 / 1800, grade(18), 1e-9)
        assertEquals(100 * 769.0 / 0.99975 / 1800, grade(19), 1e-9)
        assertEquals(100 * 769.0 / 0.4429 / 1800, grade(90), 1e-9)
        assertEquals(grade(90), grade(99), 0.0)
    }

    @Test
    fun bodyweightIsClampedAtSexSpecificLimits() {
        fun target(sex: Sex, kg: Double) = level(Athlete(sex, 25, kg), 1800.0).targetSeconds
        assertEquals(1118.49777801, target(Sex.MALE, 40.0), 1e-8)
        assertEquals(1409.21889477, target(Sex.MALE, 130.0), 1e-8)
        assertEquals(1306.44704692, target(Sex.FEMALE, 40.0), 1e-8)
        assertEquals(1646.02013498, target(Sex.FEMALE, 130.0), 1e-8)
    }
}
