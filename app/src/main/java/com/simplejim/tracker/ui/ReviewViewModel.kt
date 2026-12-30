package com.simplejim.tracker.ui

import androidx.compose.foundation.layout.padding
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
import com.simplejim.tracker.data.ReviewSnapshot
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.scoring.Confirmation
import com.simplejim.tracker.scoring.RunReview
import com.simplejim.tracker.scoring.SetKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** One owner across tab changes. Publish only committed choices and do not cancel a save on dialog dismissal. */
internal class ReviewViewModel(private val store: ReviewStore) : ViewModel() {
    var snapshot by mutableStateOf<ReviewSnapshot?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var busy by mutableStateOf(false)
    val canWrite: Boolean get() = !busy && !failed && snapshot != null

    init {
        refresh()
    }

    fun refresh() = commit {}

    fun updateSet(session: Long, setId: String, choice: Confirmation) {
        if (canWrite) commit { store.updateSet(session, setId, choice) }
    }

    fun updateRun(id: String, choice: RunReview) {
        if (canWrite) commit { store.updateRun(id, choice) }
    }

    private fun commit(write: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try {
                write()
                snapshot = store.read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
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
    val message = when {
        reviews.failed -> R.string.review_failed
        saved == null -> return
        (showSets || showHistory) && saved.setWarning || (showRuns || showHistory) && saved.runWarning ->
            R.string.review_incomplete
        showHistory && saved.historyWarning -> R.string.history_incomplete
        else -> return
    }
    Text(
        stringResource(message), modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
    )
    if (reviews.failed) {
        TextButton(onClick = reviews::refresh) { Text(stringResource(R.string.review_retry)) }
    }
}
