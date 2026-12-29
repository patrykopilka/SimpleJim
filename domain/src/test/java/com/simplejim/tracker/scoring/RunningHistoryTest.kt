package com.simplejim.tracker.scoring

import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.standards.LifterProfile
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunningHistoryTest {
    private val profile = LifterProfile("M", 58, BigDecimal("217.5"), "lb")
    private val zone = ZoneId.of("America/New_York")
    private val now = Instant.parse("2026-03-10T03:30:00Z")
    private val today = now.atZone(zone).toLocalDate()
    private val run = CardioEntryEntity("5k", now.toEpochMilli(), "OUTDOOR_RUN", 1800, 5000, "KILOMETER")

    private fun history(vararg entries: CardioEntryEntity, reviews: Map<String, RunReview> = emptyMap()) =
        RunningHistory(entries.toList(), profile, now, zone, reviews)

    @Test
    fun usesWholeSavedDistanceAndDurationWithoutRoundingPaceOrMiles() {
        fun result(amount: Long, unit: String = "KILOMETER") =
            history(run.copy(distanceThousandths = amount, distanceUnit = unit)).runs.singleOrNull()

        assertNull(result(1608))
        assertTrue(requireNotNull(result(1609)).lowConfidence)
        assertNull(result(999, "MILE"))
        assertEquals(1.609344, requireNotNull(result(1000, "MILE")).km, 0.0)
        assertEquals(1.985930496, requireNotNull(result(1234, "MILE")).km, 0.0)
        assertTrue(requireNotNull(result(2999)).lowConfidence)
        assertFalse(requireNotNull(result(3000)).lowConfidence)
        for (amount in listOf(21097L, 21098L, 43000L)) {
            assertEquals(equivalent5kSeconds(1800, amount / 1000.0), requireNotNull(result(amount)).t5Seconds, 0.0)
        }
        assertNull(result(43001))
        assertNull(result(27000, "MILE"))
        val mile = history(run.copy(durationSeconds = 480, distanceThousandths = 1000, distanceUnit = "MILE"))
            .bestAsOf().allTime!!
        assertTrue(mile.lowConfidence)
        assertEquals(102.5, mile.rating!!.score, 0.1)
        assertEquals(StrengthLevel.COMPETITOR, mile.rating.level)
    }

    @Test
    fun rejectsWalksStairsAndInvalidMeasurementsAndIgnoresPositiveIncline() {
        val treadmill = run.copy(kind = "TREADMILL")
        val invalid = listOf(
            run.copy(kind = "OUTDOOR_WALK", durationSeconds = 1), run.copy(kind = "STAIRS"), run.copy(kind = "?"),
            treadmill.copy(inclineThousandths = -1), run.copy(distanceUnit = null), run.copy(distanceUnit = "?"),
            run.copy(distanceThousandths = null), run.copy(distanceThousandths = Long.MAX_VALUE),
            run.copy(durationSeconds = 0), run.copy(recordedAt = 0), run.copy(id = ""),
        )
        assertTrue(history(*invalid.toTypedArray()).runs.isEmpty())
        val outdoor = history(run).runs.single()
        assertFalse(outdoor.treadmill)
        for (incline in listOf(null, 0L, 7500L)) {
            val indoor = history(treadmill.copy(inclineThousandths = incline)).runs.single()
            assertTrue(indoor.treadmill)
            assertEquals(outdoor.rating, indoor.rating)
        }
    }

    @Test
    fun missingAndJuniorProfilesKeepTimesOnlyAndCurrentProfileRescoresPastRuns() {
        val older = run.copy(recordedAt = today.minusYears(5).atStartOfDay(zone).toInstant().toEpochMilli())
        fun log(person: LifterProfile?) = RunningHistory(listOf(older), person, now, zone)
        for (person in listOf(null, profile.copy(age = 17))) {
            val noScore = log(person)
            assertEquals(1800.0, noScore.runs.single().t5Seconds, 0.0)
            assertNull(noScore.runs.single().ageGrade)
            assertNull(noScore.bestAsOf().allTime)
        }
        val first = log(profile).bestAsOf(today.minusYears(5)).allTime!!
        assertEquals(88.10767383, first.rating!!.score, 1e-8)
        assertEquals(StrengthLevel.ADVANCED, first.rating.level)
        assertTrue(log(profile.copy(age = 60)).bestAsOf().allTime!!.rating!!.score > first.rating.score)
    }

    @Test
    fun aGradeThatDisplaysAsEightyStillNeedsConfirmationWhenAboveTheLimit() {
        val borderline = history(run.copy(durationSeconds = 1170)).runs.single()
        assertEquals(80.00790715, borderline.ageGrade!!, 1e-8)
        assertTrue(borderline.needsConfirmation)
        assertNull(borderline.rating)
        assertFalse(history(run.copy(durationSeconds = 1171)).runs.single().needsConfirmation)
    }

    @Test
    fun ageGradeHoldRequiresConfirmationAndExclusionAlwaysWins() {
        val typo = run.copy(id = "typo", distanceThousandths = 5000, distanceUnit = "MILE", durationSeconds = 1680)
        fun log(review: RunReview) = history(run, typo, reviews = mapOf(typo.id to review))
        val held = log(RunReview(allOut = true))
        val suspect = held.runs.last()
        assertEquals(92.7, suspect.ageGrade!!, 0.1)
        assertTrue(suspect.needsConfirmation)
        assertFalse(suspect.checkImprovement)
        assertNull(suspect.rating)
        assertEquals(run, held.bestAsOf().allTime!!.entry)
        val confirmed = log(RunReview(confirmed = true)).bestAsOf().allTime!!
        assertEquals(typo, confirmed.entry)
        assertTrue(confirmed.atLeast)
        val excluded = log(RunReview(confirmed = true, excluded = true))
        assertTrue(excluded.runs.last().review.excluded)
        assertEquals(run, excluded.bestAsOf().recent!!.entry)
        assertTrue(log(RunReview()).runs.last().needsConfirmation)
    }

    @Test
    fun improvementUsesPreviousCountedBestInChronologicalOrderAndNeverBlocksTheScore() {
        fun earlier(id: String, seconds: Long, offset: Long) =
            run.copy(id = id, recordedAt = run.recordedAt - offset, durationSeconds = seconds)
        val baseline = earlier("baseline", 2000, 4)
        val held = earlier("held", 900, 3)
        val typo = earlier("typo", 1400, 2)
        val slower = earlier("easy", 2400, 1)
        fun latest(seconds: Long, choice: RunReview = RunReview()) = history(
            run.copy(durationSeconds = seconds), slower, typo, held, baseline,
            reviews = mapOf(typo.id to RunReview(excluded = true), run.id to choice),
        ).bestAsOf().allTime!!
        assertFalse(latest(1700).checkImprovement)
        val faster = latest(1699, RunReview(allOut = true))
        assertTrue(faster.checkImprovement)
        assertFalse(faster.atLeast)
        assertEquals(1699.0, faster.t5Seconds, 0.0)
        assertFalse(latest(1699, RunReview(confirmed = true)).checkImprovement)
        val longer = run.copy(distanceThousandths = 10000, durationSeconds = 3400)
        assertTrue(history(longer, baseline).runs.last().checkImprovement)
    }

    @Test
    fun exactFifteenPercentAfterDistanceConversionDoesNotTriggerAWarning() {
        val half = run.copy(distanceThousandths = 21098, durationSeconds = 12000)
        val previous = half.copy(id = "previous", recordedAt = run.recordedAt - 1)
        val current = half.copy(durationSeconds = 10200)
        val log = history(current, previous)
        assertEquals(current, log.bestAsOf().allTime!!.entry)
        assertFalse(log.runs.last().checkImprovement)
    }

    @Test
    fun recentUsesLocalCalendarDaysAndASlowerRunCannotLowerTheAllTimeLevel() {
        fun daysAgo(days: Long) = today.minusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
        val old = run.copy(recordedAt = daysAgo(91))
        val easy = run.copy(
            id = "easy", recordedAt = daysAgo(90), distanceThousandths = 3000, distanceUnit = "MILE",
            durationSeconds = 2340,
        )
        val future = run.copy(id = "future", recordedAt = now.toEpochMilli() + 1, durationSeconds = 1500)
        val log = history(future, easy, old)
        assertEquals(future.recordedAt, log.nextEntryAt)
        assertNull(log.bestAsOf(today.minusDays(92)).allTime)
        assertEquals(old, log.bestAsOf(today.minusDays(91)).recent!!.entry)
        val scores = log.bestAsOf()
        assertEquals(old, scores.allTime!!.entry)
        assertEquals(88.1, scores.allTime.rating!!.score, 0.1)
        assertEquals(56.2, scores.recent!!.rating!!.score, 0.1)
        assertNull(history(old).bestAsOf().recent)
    }

    @Test
    fun elapsedRunAheadOfLocalDateScoresImmediatelyButFutureTimestampWaits() {
        val away = run.copy(localDate = today.plusDays(1), zoneId = "Asia/Tokyo")
        val pending = run.copy(id = "later", recordedAt = run.recordedAt + 1, localDate = today, zoneId = zone.id)
        val result = history(away, pending)
        assertEquals(away, result.runs.single().entry)
        assertEquals(pending.recordedAt, result.nextEntryAt)
        assertEquals(away.localDate, result.bestAsOf().recent?.day)
        assertEquals(away, result.bestAsOf().allTime?.entry)
        assertNull(result.bestAsOf(today.minusDays(1)).allTime)
    }
}
