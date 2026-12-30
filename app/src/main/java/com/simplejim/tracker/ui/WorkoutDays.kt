package com.simplejim.tracker.ui

import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.motion.MotionCatalog
import com.simplejim.tracker.motion.Muscle
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.Variation
import com.simplejim.tracker.scoring.scoringMovement
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.Muscle as TemplateMuscle
import com.simplejim.tracker.standards.canonicalCatalogKey
import com.simplejim.tracker.standards.match
import com.simplejim.tracker.standards.newExerciseName
import java.time.LocalDate
import java.time.ZoneId

internal enum class WorkoutGroup(val label: String) {
    CHEST("Chest"), BACK("Back"), SHOULDERS("Shoulders"), ARMS("Arms"),
    LEGS("Legs"), CORE("Core"), CARDIO("Cardio"), OTHER("Other"),
}

internal data class WorkoutDay(
    val sessions: List<WorkoutSession>,
    val cardio: List<CardioEntry>,
    val groups: List<WorkoutGroup>,
) {
    val workoutCount get() = sessions.size + cardio.size

    fun indexOfWorkout(workout: ChartWorkout?): Int? = when (workout) {
        is ChartWorkout.Strength -> sessions.indexOfFirst { it.id == workout.id }.takeIf { it >= 0 }
        is ChartWorkout.Cardio -> cardio.indexOfFirst { it.id == workout.id }.takeIf { it >= 0 }?.plus(sessions.size)
        null -> null
    }
}

/** Keep History's session order. A repeated exercise or a second session adds no duplicate dots. */
internal fun workoutDays(
    history: List<WorkoutSession>,
    zone: ZoneId,
    motions: MotionCatalog?,
    catalog: ExerciseCatalog,
    cardio: List<CardioEntry> = emptyList(),
): Map<LocalDate, WorkoutDay> {
    val lifts = history.groupBy { it.day(zone) }
    val activities = cardio.groupBy { it.day(zone) }
    val byName = mutableMapOf<String, List<WorkoutGroup>>()
    return (lifts.keys + activities.keys).associateWith { date ->
        val sessions = lifts[date].orEmpty()
        val entries = activities[date].orEmpty()
        val groups = mutableSetOf<WorkoutGroup>()
        if (entries.isNotEmpty()) groups.add(WorkoutGroup.CARDIO)
        for (session in sessions) {
            if (session.exercises.isEmpty()) groups.add(WorkoutGroup.OTHER)
            for (exercise in session.exercises) {
                groups.addAll(byName.getOrPut(exercise.name) { mainGroups(exercise.name, motions, catalog) })
            }
        }
        WorkoutDay(sessions, entries, groups.sorted())
    }
}

private fun mainGroups(name: String, motions: MotionCatalog?, catalog: ExerciseCatalog): List<WorkoutGroup> {
    val key = canonicalCatalogKey(newExerciseName(name))
    val guide = motions?.find(key)
    if (guide != null) return guide.main.map { muscle ->
        when (muscle) {
            Muscle.Chest, Muscle.UpperChest -> WorkoutGroup.CHEST
            Muscle.Back, Muscle.Lower, Muscle.Traps -> WorkoutGroup.BACK
            Muscle.FrontDelt, Muscle.SideDelt, Muscle.RearDelt -> WorkoutGroup.SHOULDERS
            Muscle.Biceps, Muscle.Triceps, Muscle.Forearms -> WorkoutGroup.ARMS
            Muscle.Quads, Muscle.Glutes, Muscle.Hams, Muscle.Adductors, Muscle.Calves, Muscle.Shins -> WorkoutGroup.LEGS
            Muscle.Core, Muscle.Serratus -> WorkoutGroup.CORE
        }
    }
    val group = when (catalog.match(name)?.muscle) {
        TemplateMuscle.CHEST -> WorkoutGroup.CHEST
        TemplateMuscle.BACK -> WorkoutGroup.BACK
        TemplateMuscle.SHOULDERS -> WorkoutGroup.SHOULDERS
        TemplateMuscle.BICEPS, TemplateMuscle.TRICEPS -> WorkoutGroup.ARMS
        TemplateMuscle.QUADS, TemplateMuscle.GLUTES, TemplateMuscle.HAMSTRINGS, TemplateMuscle.CALVES -> WorkoutGroup.LEGS
        TemplateMuscle.CORE -> WorkoutGroup.CORE
        TemplateMuscle.OTHER, null -> namedGroup(key)
    }
    return listOf(group)
}

// Some saved variants have known names but no exercise guide. No rating or profile is needed.
private fun namedGroup(key: String): WorkoutGroup {
    when (key) {
        "pistol squat", "hex bar deadlift" -> return WorkoutGroup.LEGS
        "one arm lat pulldown" -> return WorkoutGroup.BACK
    }
    val lift = when (val move = scoringMovement(key, standardMet = true, legacyBench = true)) {
        is Lift -> move
        is Variation -> move.target
        null -> return WorkoutGroup.OTHER
    }
    return when (lift) {
        Lift.BENCH -> WorkoutGroup.CHEST
        Lift.ROW, Lift.PULL_UP -> WorkoutGroup.BACK
        Lift.OVERHEAD_PRESS -> WorkoutGroup.SHOULDERS
        Lift.STRICT_CURL, Lift.CLOSE_GRIP_BENCH -> WorkoutGroup.ARMS
        Lift.SQUAT, Lift.DEADLIFT -> WorkoutGroup.LEGS
    }
}

/** Keep focus on the last save (including a backdate) until a newer activity. */
internal fun calendarStart(
    lastSaved: WorkoutSession?,
    latestWorkout: WorkoutSession?,
    latestCardio: CardioEntry?,
    zone: ZoneId,
): LocalDate? = when {
    lastSaved != null && (latestCardio == null || lastSaved.savedAt >= latestCardio.recordedAt) -> lastSaved.day(zone)
    latestCardio == null -> latestWorkout?.day(zone)
    latestWorkout == null || latestCardio.recordedAt > latestWorkout.performedAt -> latestCardio.day(zone)
    else -> latestWorkout.day(zone)
}
