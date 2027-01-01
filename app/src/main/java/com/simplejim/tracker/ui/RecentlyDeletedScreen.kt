package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.simplejim.tracker.R
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.data.DeletedActivity
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Once per foreground, after the recovery check, independently of opening the list. */
@Composable
internal fun ExpiredActivityCleanup(model: RecentlyDeletedViewModel, reviews: ReviewViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, model, reviews) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { reviews.recoveryReady && reviews.canWrite }.first { it }
            model.removeExpired()
        }
    }
}

@Composable
internal fun RecentlyDeletedScreen(
    model: RecentlyDeletedViewModel,
    ready: Boolean,
    idle: Boolean,
    historyFailed: Boolean,
    retryHistory: () -> Unit,
    refreshHistory: () -> Unit,
) {
    val state = model.state
    val available = ready && idle && !historyFailed
    LaunchedEffect(model, state, available) {
        if (available && (state == DeletedState.Waiting || state == DeletedState.Refreshing)) model.load()
    }
    Dialog(
        onDismissRequest = model::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.deleted_title),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = model::close, enabled = !model.busy) {
                        Text(stringResource(R.string.backup_close))
                    }
                }
                if (state == DeletedState.Ready) {
                    DeletedItems(model, ready, idle, refreshHistory)
                } else {
                    val retryRefresh = historyFailed && (state == DeletedState.Refreshing || state == DeletedState.Waiting)
                    val notice = when {
                        retryRefresh -> R.string.deleted_refresh_error
                        state == DeletedState.Refreshing -> R.string.deleted_refreshing
                        state == DeletedState.Restoring -> R.string.deleted_restoring
                        !ready -> R.string.deleted_need_recovery
                        !idle -> R.string.backup_need_idle
                        state == DeletedState.Failed -> R.string.deleted_read_error
                        else -> R.string.deleted_loading
                    }
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                        Text(stringResource(notice), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (retryRefresh) {
                            Button(onClick = retryHistory) { Text(stringResource(R.string.workout_retry)) }
                        } else if (state == DeletedState.Failed && available) {
                            Button(onClick = model::load) { Text(stringResource(R.string.backup_retry)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeletedItems(model: RecentlyDeletedViewModel, ready: Boolean, idle: Boolean, refreshHistory: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val revision = rememberClockRevision()
    var now by remember(model, revision) { mutableLongStateOf(model.now()) }
    // Check when the phone wakes, the clock changes, and at each countdown boundary.
    LaunchedEffect(model, lifecycle, revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = model.now()
                model.checkExpiry(now)
                val day = 86_400_000L
                val next = model.items.minOfOrNull {
                    day - Math.floorMod(now - it.deletedAt, day)
                } ?: break
                delay(next)
            }
        }
    }
    val items = remember(model.items, now) { model.items.filter { it.daysLeft(now) > 0 } }
    val available = ready && idle
    val scroll = rememberLazyListState()
    LaunchedEffect(model.message) { if (model.message != null) scroll.scrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = scroll,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        item {
            Text(stringResource(R.string.deleted_intro))
            val status = when {
                !ready -> R.string.deleted_need_recovery
                !idle -> R.string.backup_need_idle
                else -> model.message
            }
            status?.let {
                Text(
                    stringResource(it), Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (it == R.string.deleted_success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (model.cleanupFailed) {
                Text(stringResource(R.string.deleted_cleanup_error), color = MaterialTheme.colorScheme.error)
            }
        }
        if (items.isEmpty()) {
            item { Text(stringResource(R.string.deleted_empty), style = MaterialTheme.typography.titleMedium) }
        }
        items(items) { entry ->
            val days = entry.daysLeft(now)
            val summary = entry.summary()
            val deletedAt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.deletedAt))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(summary, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.deleted_at, deletedAt, pluralStringResource(R.plurals.deleted_days, days, days)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (entry.workout != null || entry.cardio != null) {
                        val action = stringResource(R.string.deleted_action, summary)
                        Button(
                            onClick = { model.select(entry) },
                            enabled = available,
                            modifier = Modifier.align(Alignment.End).semantics { contentDescription = action },
                        ) {
                            Text(stringResource(R.string.backup_restore))
                        }
                    }
                }
            }
        }
    }
    model.selected?.let { entry ->
        AlertDialog(
            onDismissRequest = model::cancel,
            title = { Text(stringResource(R.string.deleted_confirm)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(entry.summary())
                    Text(stringResource(R.string.deleted_explain))
                }
            },
            confirmButton = {
                TextButton(onClick = { model.confirm(refreshHistory) }, enabled = available) {
                    Text(stringResource(R.string.deleted_restore))
                }
            },
            dismissButton = {
                TextButton(onClick = model::cancel) { Text(stringResource(R.string.backup_cancel)) }
            },
        )
    }
}

@Composable
private fun DeletedActivity.summary(): String {
    val lift = workout
    val activity = cardio
    val missing = stringResource(R.string.deleted_missing)
    return when {
        lift != null -> listOfNotNull(
            stringResource(R.string.deleted_lift), date?.display(), lift.firstExercise?.take(64),
            pluralStringResource(R.plurals.deleted_exercises, lift.exerciseCount, lift.exerciseCount),
            pluralStringResource(R.plurals.deleted_sets, lift.setCount, lift.setCount),
            missing.takeIf { lift.incomplete },
        )
        activity != null -> {
            val kind = CardioKind.entries.firstOrNull { it.name == activity.kind }
            val details = cardioDetails(activity, kind)
            listOfNotNull(
                kind?.label() ?: stringResource(R.string.deleted_cardio), formatCardioDate(activity),
                details?.let { clock(activity.durationSeconds) }, details ?: missing,
            )
        }
        else -> listOf(stringResource(R.string.deleted_unreadable))
    }.joinToString(" · ")
}
