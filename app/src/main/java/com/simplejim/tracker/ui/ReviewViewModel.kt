package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.R
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.data.RecoveryStatus
import com.simplejim.tracker.data.ReviewIssue
import com.simplejim.tracker.data.ReviewObservation
import com.simplejim.tracker.data.ReviewSnapshot
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.RunObservation
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunPerformance
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** One owner across tab changes. Publish only committed choices and do not cancel a save on dialog dismissal. */
internal class ReviewViewModel(
    private val store: ReviewStore,
    private val reloadHistory: suspend () -> Unit,
) : ViewModel() {
    var snapshot by mutableStateOf<ReviewSnapshot?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var busy by mutableStateOf(false)
    val canWrite: Boolean get() = !busy && !failed && snapshot != null

    val recoveryReady get() = !failed && snapshot?.recovery == RecoveryStatus.Ready
    private var reloadRequested = false
    private var historyReloadPending = false

    init {
        retryRecovery()
    }

    fun retryRecovery() = commit { store.retryRecovery() }

    fun dismiss(issue: ReviewIssue) {
        if (canWrite) commit { store.dismiss(issue) }
    }

    fun refreshAfterRestore() {
        // Read both histories before publishing the restored reviews. Keep this obligation on retry.
        historyReloadPending = true
        refresh()
    }

    fun refresh() {
        // A saved workout may now contain different values with the same set IDs.
        // Invalidate old confirmations before publishing new scores, even during a write.
        snapshot = null
        if (busy) reloadRequested = true else commit {}
    }

    fun updateSet(row: ReviewSet, current: Confirmation, choice: Confirmation) {
        if (canWrite) commit {
            val observed = ReviewObservation(row.name, row.set, row.movement, row.performedAt, current)
            store.updateSet(row.key.sessionId, requireNotNull(row.set.setId), choice, observed)
        }
    }

    fun updateRun(run: RunPerformance, choice: RunReview, reload: suspend (CardioEntry, Boolean) -> Unit) {
        if (canWrite) commit {
            var committed = false
            try {
                store.updateRun(run.entry.id, choice, RunObservation(run.entry, run.review))
                committed = true
            } finally {
                // A conflict also needs a fresh copy before another review.
                reload(run.entry, committed)
            }
        }
    }

    private fun commit(write: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try {
                write()
                val result = store.read()
                // Once we have shown unverified history, every path back to Ready must
                // refresh it first. Keep the obligation across a failed read and refresh().
                if (result.recovery != RecoveryStatus.Ready) {
                    historyReloadPending = true
                } else if (historyReloadPending) {
                    reloadHistory()
                    historyReloadPending = false
                }
                if (!reloadRequested) snapshot = result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
                if (reloadRequested) {
                    reloadRequested = false
                    refresh()
                }
            }
        }
    }
}

@Composable
internal fun ReviewViewModel.confirmations(history: List<WorkoutSession>): Map<SetKey, Confirmation> {
    val saved = snapshot
    return remember(saved, history) { saved?.confirmations(history).orEmpty() }
}

@Composable
internal fun ReviewNotice(
    reviews: ReviewViewModel,
    showHistory: Boolean = false,
    showSets: Boolean = false,
    showRuns: Boolean = false,
) {
    val saved = reviews.snapshot
    if (reviews.failed) {
        NoticeText(R.string.review_failed)
        TextButton(onClick = reviews::refresh) { Text(stringResource(R.string.review_retry)) }
        return
    }
    if (saved == null) return
    if (showHistory) {
        when (saved.recovery) {
            RecoveryStatus.Ready -> Unit
            RecoveryStatus.Reopen -> NoticeText(R.string.cleanup_reopen)
            RecoveryStatus.Retry -> {
                NoticeText(R.string.cleanup_warning)
                TextButton(onClick = reviews::retryRecovery, enabled = reviews.canWrite) {
                    Text(stringResource(R.string.cleanup_retry))
                }
            }
        }
    }
    val issues = saved.issues.filter { issue ->
        showHistory || if (issue == ReviewIssue.Runs) showRuns else showSets
    }
    if (issues.isNotEmpty()) {
        NoticeText(R.string.review_incomplete)
        var opened by remember { mutableStateOf(false) }
        TextButton(onClick = { opened = true }) { Text(stringResource(R.string.review_issues)) }
        if (opened) RecoveryIssues(issues, reviews) { opened = false }
    } else if (showHistory && saved.historyWarning) {
        NoticeText(R.string.history_incomplete)
    }
}

@Composable
private fun NoticeText(message: Int) {
    Text(
        stringResource(message), modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun RecoveryIssues(issues: List<ReviewIssue>, reviews: ReviewViewModel, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.review_issues)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.review_preserved))
                for (issue in issues) {
                    val (message, action) = when (issue) {
                        ReviewIssue.Sets -> R.string.issue_sets to R.string.dismiss_sets
                        ReviewIssue.Bench -> R.string.issue_bench to R.string.dismiss_bench
                        ReviewIssue.Runs -> R.string.issue_runs to R.string.dismiss_runs
                    }
                    Text(stringResource(message), Modifier.padding(top = 16.dp))
                    TextButton(onClick = { reviews.dismiss(issue) }, enabled = reviews.canWrite) {
                        Text(stringResource(action))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.review_close)) } },
    )
}
