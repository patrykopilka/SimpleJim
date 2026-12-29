package com.simplejim.tracker.scoring

import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.standards.LifterProfile
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Vo2ProjectionTest {
    private val profile = LifterProfile("M", 58, "217.5".toBigDecimal(), "lb")
    private val athlete = requireNotNull(profile.adultAthlete())
    private val strength = GroupScore(90.0, provisional = false, estimated = false)
    private val now = Instant.parse("2026-03-10T03:30:00Z")
    private val zone = ZoneId.of("America/New_York")
    private val run = CardioEntryEntity("test", now.toEpochMilli(), "OUTDOOR_RUN", 720, 2400, "KILOMETER")
    private val allOut = RunReview(allOut = true)

    private fun history(entry: CardioEntryEntity, review: RunReview = allOut, person: LifterProfile? = profile) =
        RunningHistory(listOf(entry), person, now, zone, mapOf(entry.id to review))

    @Test
    fun manualProjectionUsesFullPrecisionAndNeverCreatesARun() {
        val result = requireNotNull(projectVo2(athlete, 42.0, strength))
        assertEquals(42.0, result.vo2Max, 0.0)
        assertEquals(1590.36456187, result.t5Seconds, 1e-8)
        assertEquals(104.02034877, result.running.score, 1e-8)
        val rating = requireNotNull(result.athlete)
        assertEquals(96.75655734, rating.score, 1e-8)
        assertTrue(rating.provisional)
        assertNull(result.run)
    }

    @Test
    fun manualBoundsAreInclusiveAndMissingStrengthOnlySuppressesTheCombinedRating() {
        for (value in listOf(25.0, 60.0)) assertNull(requireNotNull(projectVo2(athlete, value, null)).athlete)
        for (value in listOf(24.999, 60.001, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(projectVo2(athlete, value, strength))
        }
        assertNull(projectVo2(athlete.copy(age = 17), 42.0, strength))
    }

    @Test
    fun newestEligibleTestUsesItsActualTimeAndLeavesTheFasterRecordInPlace() {
        val faster = run.copy(id = "faster", recordedAt = run.recordedAt - 1, distanceThousandths = 2700)
        val future = run.copy(id = "future", recordedAt = run.recordedAt + 1)
        val entries = listOf(future, run, faster)
        val reviews = entries.associate { it.id to allOut }
        val log = RunningHistory(entries, profile, now, zone, reviews)
        val result = requireNotNull(log.latestVo2Run(strength))
        assertEquals(run, result.run?.entry)
        assertEquals(42.35578638, result.vo2Max, 1e-8)
        assertEquals(1579.08087070, result.t5Seconds, 1e-8)
        assertEquals(log.runs.last().rating, result.running)
        assertEquals(97.10164026, requireNotNull(result.athlete).score, 1e-8)
        assertEquals(faster, log.bestAsOf().allTime?.entry)
        assertEquals(faster, log.bestAsOf().recent?.entry)
        val reset = RunningHistory(entries, profile, now, zone, reviews - run.id)
        assertEquals(faster, reset.latestVo2Run(strength)?.run?.entry)
    }

    @Test
    fun onlyRatedAllOutOutdoorTestsOfExactlyTwelveMinutesQualify() {
        for (entry in listOf(
            run.copy(kind = "TREADMILL"), run.copy(durationSeconds = 719), run.copy(durationSeconds = 721),
            run.copy(distanceThousandths = 1609), run.copy(distanceThousandths = 3219),
        )) assertNull(history(entry, allOut.copy(confirmed = true)).latestVo2Run(strength))
        assertNull(history(run, RunReview(confirmed = true)).latestVo2Run(strength))
        assertNull(history(run, allOut.copy(excluded = true)).latestVo2Run(strength))
        assertNull(history(run, person = null).latestVo2Run(strength))
        assertNull(history(run, person = profile.copy(age = 17)).latestVo2Run(strength))
    }

    @Test
    fun exactMileLimitsRespectConfirmationAndTheInclusiveLocalDateCutoff() {
        fun daysAgo(days: Long) = now.atZone(zone).toLocalDate().minusDays(days).atStartOfDay(zone)
            .toInstant().toEpochMilli()
        val mile = run.copy(distanceUnit = "MILE", distanceThousandths = 1000, recordedAt = daysAgo(90))
        val one = requireNotNull(history(mile).latestVo2Run(null))
        assertEquals(24.68345324, one.vo2Max, 1e-8)
        assertNull(one.athlete)
        assertNull(history(mile.copy(recordedAt = daysAgo(91))).latestVo2Run(strength))
        val two = mile.copy(distanceThousandths = 2000)
        assertTrue(history(two).runs.single().needsConfirmation)
        assertNull(history(two).latestVo2Run(strength))
        val confirmed = requireNotNull(history(two, allOut.copy(confirmed = true)).latestVo2Run(strength))
        assertEquals(60.65467626, confirmed.vo2Max, 1e-8)
    }
}
