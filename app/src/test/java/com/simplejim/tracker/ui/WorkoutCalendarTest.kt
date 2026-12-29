package com.simplejim.tracker.ui

import androidx.compose.ui.graphics.luminance
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.cardio.CardioEntry as CardioEntryEntity
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.motion.Machine
import com.simplejim.tracker.motion.MotionCatalog
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.ExerciseTemplate
import com.simplejim.tracker.standards.Muscle
import com.simplejim.tracker.ui.theme.Design
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutCalendarTest {
    private val zone = ZoneId.of("America/New_York")
    private val midnight = Instant.parse("2024-03-01T05:00:00Z").toEpochMilli()

    private fun session(time: Long, vararg names: String) = WorkoutSession(
        time, time, "", names.map { WorkoutExercise(it, listOf(WorkoutSet(95.0, 5))) },
    )

    @Test
    fun travelKeepsEachSavedDayAndAFutureNumericKeyDoesNotOverrideANewerActivity() {
        val time = Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
        val dec = LocalDate.of(2026, 12, 31)
        val jan = dec.plusDays(1)
        val away = session(time, "Squat").copy(id = time + 10, localDate = jan, zoneId = "Asia/Tokyo")
        val home = session(time - 1, "Squat").copy(localDate = dec, zoneId = zone.id)
        val run = CardioEntryEntity("run", time + 1, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
            .copy(localDate = dec, zoneId = zone.id)
        val awayRun = run.copy(id = "away", recordedAt = time - 2, localDate = jan, zoneId = "Asia/Tokyo")
        val days = workoutDays(listOf(away, home), zone, motions, ExerciseCatalog(), listOf(run, awayRun))
        assertEquals(setOf(dec, jan), days.keys)
        assertEquals(listOf(away), days.getValue(jan).sessions)
        assertEquals(listOf(awayRun), days.getValue(jan).cardio)
        assertEquals(dec, calendarStart(away, away, run, zone))
        assertEquals(jan, calendarStart(away, home, awayRun, zone))
        assertEquals(jan, calendarStart(null, away, null, zone))
        assertEquals(jan, calendarStart(null, null, awayRun, zone))
        val metric = cardioProgressMetrics(listOf(awayRun), CardioKind.OUTDOOR_RUN).first()
        assertEquals(jan, metric.points.single().workout.localDate)
    }

    @Test
    fun localDayUsesPerformanceTimeAndKeepsAllSessionsInHistoryOrder() {
        val today = session(midnight, "Plank")
        val late = session(midnight - 1, "Squat", "Paused Bench Press")
        val noon = Instant.parse("2024-02-29T17:00:00Z").toEpochMilli()
        val backdated = session(noon, "Squat").copy(id = midnight + 1)
        val days = workoutDays(listOf(today, late, backdated), zone, motions, ExerciseCatalog())

        val leapDay = days.getValue(LocalDate.of(2024, 2, 29))
        assertEquals(listOf(late, backdated), leapDay.sessions)
        assertEquals(listOf(WorkoutGroup.CHEST, WorkoutGroup.LEGS), leapDay.groups)
        assertEquals(listOf(WorkoutGroup.CORE), days.getValue(LocalDate.of(2024, 3, 1)).groups)
    }

    @Test
    fun cardioUsesLocalRecordingDayAndCountsEveryActivityWithOneDot() {
        val run = CardioEntryEntity("run", midnight - 1, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
        val walk = run.copy(id = "walk", kind = "OUTDOOR_WALK", recordedAt = midnight)
        val stairs = CardioEntryEntity("stairs", midnight + 1, "STAIRS", 300, floorThousandths = 12000)
        val days = workoutDays(
            listOf(session(midnight, "Squat")), zone, motions, ExerciseCatalog(), listOf(stairs, walk, run),
        )
        val cardioOnly = days.getValue(LocalDate.of(2024, 2, 29))
        assertEquals(listOf(WorkoutGroup.CARDIO), cardioOnly.groups)
        assertEquals(listOf(run), cardioOnly.cardio)
        assertEquals(1, cardioOnly.workoutCount)
        val mixed = days.getValue(LocalDate.of(2024, 3, 1))
        assertEquals(listOf(WorkoutGroup.LEGS, WorkoutGroup.CARDIO), mixed.groups)
        assertEquals(listOf(stairs, walk), mixed.cardio)
        assertEquals(3, mixed.workoutCount)
    }

    @Test
    fun chartFocusMatchesTheSavedIdEvenWhenTimesAndIdsOverlapAcrossWorkoutTypes() {
        val strength = session(midnight, "Squat").copy(id = 12L)
        val run = CardioEntryEntity("12", midnight, "OUTDOOR_RUN", 900, 3000, "KILOMETER")
        val day = workoutDays(
            listOf(strength.copy(id = 20L), strength), zone, motions, ExerciseCatalog(), listOf(run, run.copy(id = "10")),
        ).values.single()
        assertEquals(1, day.indexOfWorkout(ChartWorkout.Strength(12, midnight)))
        assertEquals(2, day.indexOfWorkout(ChartWorkout.Cardio("12", midnight)))
        assertEquals(3, day.indexOfWorkout(ChartWorkout.Cardio("10", midnight)))
        assertNull(day.indexOfWorkout(ChartWorkout.Strength(10, midnight)))
        assertNull(day.indexOfWorkout(ChartWorkout.Cardio("20", midnight)))
    }

    @Test
    fun compoundLiftsShowEachMainGroupOnceEvenWithSingleGroupTemplates() {
        val catalog = ExerciseCatalog(listOf(ExerciseTemplate("Dips", muscle = Muscle.CHEST)))
        val workout = session(midnight, "Deadlift", "Dips")
        val day = workoutDays(listOf(workout), zone, motions, catalog).values.single()
        assertEquals(listOf(WorkoutGroup.CHEST, WorkoutGroup.BACK, WorkoutGroup.ARMS, WorkoutGroup.LEGS), day.groups)
    }

    @Test
    fun legacyNamesAndCustomLiftsWorkWithoutOptionalTemplates() {
        val workout = session(midnight, "  Barbell   ROW ", "Military Press", "Push-up", "My custom lift")
        val day = workoutDays(listOf(workout), zone, motions, ExerciseCatalog()).values.single()
        assertEquals(listOf(WorkoutGroup.CHEST, WorkoutGroup.BACK, WorkoutGroup.SHOULDERS, WorkoutGroup.OTHER), day.groups)
    }

    @Test
    fun templatesAndUnreadableWorkoutsRemainVisibleWithoutGuides() {
        val catalog = ExerciseCatalog(listOf(ExerciseTemplate("My curl", muscle = Muscle.BICEPS)))
        val workout = session(midnight, "My curl")
        val unreadable = session(midnight - 1).copy(hasUnreadableDetails = true)
        val days = workoutDays(listOf(workout, unreadable), zone, null, catalog)
        assertEquals(listOf(WorkoutGroup.ARMS), days.getValue(LocalDate.of(2024, 3, 1)).groups)
        assertEquals(listOf(WorkoutGroup.OTHER), days.getValue(LocalDate.of(2024, 2, 29)).groups)
    }

    @Test
    fun eachGuideHasAtLeastOneKnownGroup() {
        val catalog = ExerciseCatalog()
        for (guide in motions.motions) {
            val day = workoutDays(listOf(session(midnight, guide.name)), zone, motions, catalog).values.single()
            assertTrue(guide.name, day.groups.isNotEmpty() && WorkoutGroup.OTHER !in day.groups)
        }
    }

    @Test
    fun dotsAreDistinctAndContrastWithEveryCalendarSurface() {
        for (dark in listOf(false, true)) {
            val dots = WorkoutGroup.entries.map { it.color(dark) }
            assertEquals(dots.size, dots.distinct().size)
            for (design in Design.entries) {
                val background = design.colors(dark).surface.luminance()
                for (dot in dots) {
                    val foreground = dot.luminance()
                    val contrast = (maxOf(background, foreground) + 0.05) / (minOf(background, foreground) + 0.05)
                    assertTrue("$design $dot contrast was $contrast", contrast >= 3)
                }
            }
        }
    }

    private companion object {
        val motions = MotionCatalog.parse(
            File("src/main/assets/${MotionCatalog.ASSET}").readText(), File("src/main/assets/${Machine.ASSET}").readBytes(),
        )
    }
}
