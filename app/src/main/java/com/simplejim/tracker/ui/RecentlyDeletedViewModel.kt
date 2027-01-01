package com.simplejim.tracker.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.R
import com.simplejim.tracker.data.DeletedActivity
import com.simplejim.tracker.data.RecentlyDeleted
import com.simplejim.tracker.data.WorkoutRevisionConflict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class DeletedState { Closed, Waiting, Loading, Failed, Ready, Restoring, Refreshing }

internal class RecentlyDeletedViewModel(
    app: Application,
    private val entries: suspend () -> List<DeletedActivity>,
    private val restore: suspend (DeletedActivity) -> Unit,
    private val cleanup: suspend () -> Int,
    val now: () -> Long = System::currentTimeMillis,
) : AndroidViewModel(app) {
    constructor(app: Application, store: RecentlyDeleted) : this(app, store::entries, store::restore, store::cleanup)
    constructor(app: Application) : this(app, RecentlyDeleted(app))

    var state by mutableStateOf(DeletedState.Closed)
        private set
    var items by mutableStateOf(emptyList<DeletedActivity>())
        private set
    var selected by mutableStateOf<DeletedActivity?>(null)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    var cleanupFailed by mutableStateOf(false)
        private set
    val visible get() = state != DeletedState.Closed
    // History refresh belongs to ReviewViewModel. Closing this list cannot cancel it or
    // drop its pending retry, even when the read keeps failing after a successful write.
    val busy get() = state == DeletedState.Restoring || state == DeletedState.Loading

    suspend fun removeExpired() {
        cleanupFailed = try {
            check(cleanup() >= 0)
            false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // An interrupted cleanup can retry on the next foreground. Restores check expiry independently.
            true
        }
    }

    fun show() {
        if (!visible) state = DeletedState.Waiting
    }

    fun close() {
        if (busy) return
        selected = null
        items = emptyList()
        message = null
        state = DeletedState.Closed
    }

    fun load() {
        if (state != DeletedState.Waiting && state != DeletedState.Failed && state != DeletedState.Refreshing) return
        state = DeletedState.Loading
        viewModelScope.launch {
            try {
                items = entries()
                state = DeletedState.Ready
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                state = DeletedState.Failed
            }
        }
    }

    fun select(item: DeletedActivity) {
        if (state != DeletedState.Ready || selected != null || item !in items) return
        if (item.workout == null && item.cardio == null) return
        message = null
        selected = item
        checkExpiry(now())
    }

    fun cancel() {
        selected = null
    }

    fun checkExpiry(time: Long) {
        selected?.let {
            if (it.daysLeft(time) == 0) {
                selected = null
                message = R.string.deleted_expired
            }
        }
    }

    fun confirm(refreshHistory: () -> Unit) {
        checkExpiry(now())
        val item = selected ?: return
        selected = null
        state = DeletedState.Restoring
        viewModelScope.launch {
            message = try {
                restore(item)
                R.string.deleted_success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: WorkoutRevisionConflict) {
                R.string.deleted_changed
            } catch (_: Exception) {
                state = DeletedState.Ready
                message = R.string.deleted_failed
                return@launch
            }
            // Drop the write request before reloading. A failed read can only retry the refresh.
            items = emptyList()
            state = DeletedState.Refreshing
            refreshHistory()
        }
    }
}
