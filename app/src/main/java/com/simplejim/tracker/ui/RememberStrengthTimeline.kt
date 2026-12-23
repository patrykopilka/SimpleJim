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
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthTimeline
import com.simplejim.tracker.standards.strengthTimeline
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** A tab switch, range change or draft keystroke can reuse the same seven snapshots. */
@Composable
internal fun rememberStrengthTimeline(
    history: List<WorkoutSession>,
    catalog: ExerciseCatalog,
    referenceSex: String,
    lifter: LifterProfile?,
): StrengthTimeline? {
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

    var timeline by remember(history, catalog, referenceSex, lifter) { mutableStateOf<StrengthTimeline?>(null) }
    LaunchedEffect(history, catalog, referenceSex, lifter, clockChanges) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        timeline = withContext(Dispatchers.Default) {
            strengthTimeline(history, catalog, referenceSex, lifter, now, zone)
        }
        // A clock correction can leave a saved set temporarily in the future.
        timeline?.nextSessionAt?.let { next ->
            delay((next - System.currentTimeMillis()).coerceAtLeast(1L))
            clockChanges++
        }
    }
    return timeline
}
