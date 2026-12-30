package com.simplejim.tracker.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.AthleteTimeline
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.FoundationalTimeline
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.RunningHistory
import com.simplejim.tracker.scoring.SetKey
import com.simplejim.tracker.scoring.foundationalTimeline
import com.simplejim.tracker.scoring.nextRefreshAt
import com.simplejim.tracker.scoring.nextSessionAfter
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.strengthDashboard
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class HomeTimeline(
    val strength: FoundationalTimeline,
    val running: RunningHistory?,
    val runReviews: Map<String, RunReview>,
    val cardio: List<CardioEntry>? = null,
) {
    val athlete = running?.let { AthleteTimeline(strength, it) }
}

@Composable
internal fun rememberHomeTimeline(
    history: List<WorkoutSession>,
    lifter: LifterProfile?,
    confirmations: Map<SetKey, Confirmation>,
    legacyBenchSessionIds: Set<Long>,
    cardio: List<CardioEntry>? = null,
    runReviews: Map<String, RunReview> = emptyMap(),
): HomeTimeline? {
    // A review changes only the revision. Recalculate without disposing the open
    // dialog and its scroll position. A changed performance still retires old scores.
    val measurements = remember(cardio) {
        cardio?.map { if (it.revision == 0L) it else it.copy(revision = 0) }
    }
    return rememberProjection(
        history, lifter, confirmations, legacyBenchSessionIds, measurements, refresh = cardio to runReviews,
    ) { now, zone ->
        val strength = foundationalTimeline(history, lifter, confirmations, now, zone, legacyBenchSessionIds)
        val runs = cardio?.let { RunningHistory(it, lifter, now, zone, runReviews) }
        val home = HomeTimeline(strength, runs, runReviews, cardio)
        home to (home.athlete?.nextActivityAt ?: strength.nextSessionAt)
    }
}

/** The optional Compare dialog keeps its own table bands and all-time best sets. */
@Composable
internal fun rememberComparisonDashboard(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile?,
): StrengthDashboard? = rememberProjection(history, catalog, referenceSex, lifter) { now, _ ->
    val next = history.nextSessionAfter(now)
    val saved = if (next == null) history else history.filter { it.performedAt < next }
    strengthDashboard(saved, catalog, referenceSex, lifter) to next
}

@Composable
private fun <T : Any> rememberProjection(
    vararg inputs: Any?,
    refresh: Any? = null,
    load: (Instant, ZoneId) -> Pair<T, Long?>,
): T? {
    val revision = rememberClockRevision()
    var clockChanges by remember(revision) { mutableIntStateOf(0) }
    var result by remember(*inputs, revision, clockChanges) { mutableStateOf<T?>(null) }
    // Keep the open review list and its scroll position while recomputing a choice.
    LaunchedEffect(*inputs, revision, clockChanges, refresh) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val (snapshot, nextSessionAt) = withContext(Dispatchers.Default) { load(now, zone) }
        result = snapshot
        val next = nextRefreshAt(now, zone, nextSessionAt)
        delay((next - System.currentTimeMillis()).coerceAtLeast(1L))
        clockChanges++
    }
    return result
}

/** Refresh local dates after clock or time-zone changes. */
@Composable
internal fun rememberClockRevision(): Int {
    val context = LocalContext.current
    var clockChanges by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { clockChanges++ }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return clockChanges
}
