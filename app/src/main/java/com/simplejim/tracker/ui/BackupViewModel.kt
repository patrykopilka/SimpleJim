package com.simplejim.tracker.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplejim.tracker.data.BackupFailure
import com.simplejim.tracker.data.BackupInput
import com.simplejim.tracker.data.BackupProblem
import com.simplejim.tracker.data.BackupRepository
import com.simplejim.tracker.data.BackupStatus
import com.simplejim.tracker.data.RestorePreview
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class BackupViewModel(
    application: Application,
    private val store: BackupRepository,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, BackupRepository(application))

    var status by mutableStateOf(BackupStatus())
        private set
    var visible by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<BackupProblem?>(null)
        private set
    var fileToSend by mutableStateOf<File?>(null)
        private set
    var lockedFile by mutableStateOf<BackupInput?>(null)
        private set
    var preview by mutableStateOf<RestorePreview?>(null)
        private set
    var restored by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            refresh()
            store.observe {
                try {
                    store.automaticIfDue()
                    refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if ((failure as? BackupFailure)?.problem != BackupProblem.Recovery) {
                        refresh(BackupProblem.Write)
                    }
                }
            }
        }
    }

    private suspend fun refresh(fallback: BackupProblem? = null) {
        status = try {
            val current = store.status()
            current.copy(problem = current.problem ?: fallback)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status.copy(problem = BackupProblem.Write)
        }
    }

    private fun runOperation(error: BackupProblem = BackupProblem.Write, action: suspend () -> Unit) {
        if (busy || restored) return
        busy = true
        problem = null
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = (failure as? BackupFailure)?.problem ?: error
            } finally {
                if (!restored) {
                    refresh(problem.takeIf { error == BackupProblem.Write })
                    busy = false
                }
            }
        }
    }

    fun show() { visible = true }

    fun cancel() {
        if (busy) return
        problem = null
        if (preview == null && lockedFile == null) visible = false
        preview?.close()
        preview = null
        lockedFile?.close()
        lockedFile = null
    }

    fun chooseFolder(uri: Uri) = runOperation { store.chooseFolder(uri) }
    fun automatic(enabled: Boolean) = runOperation { store.setAutomatic(enabled) }
    fun backUp() = runOperation { store.backUpNow() }
    fun password(value: String?) = runOperation {
        val password = value?.toCharArray()
        try {
            store.setPassword(password)
        } finally {
            password?.fill('\u0000')
        }
    }

    fun share() = runOperation(BackupProblem.Access) { fileToSend = store.shareFile() }
    fun sent() { fileToSend = null }
    fun inaccessible() { problem = BackupProblem.Access }

    fun open(uri: Uri?) = runOperation(BackupProblem.InvalidFile) {
        val selected = store.open(uri)
        if (selected.encrypted) lockedFile = selected else {
            try {
                preview = store.preview(selected)
            } catch (error: Exception) {
                selected.close()
                throw error
            }
        }
    }

    fun unlock(value: String) = runOperation(BackupProblem.InvalidFile) {
        val password = value.toCharArray()
        try {
            preview = store.preview(checkNotNull(lockedFile), password)
            lockedFile = null
        } finally {
            password.fill('\u0000')
        }
    }

    fun confirm() = runOperation(BackupProblem.Changed) {
        store.restore(checkNotNull(preview))
        restored = true
    }

    override fun onCleared() {
        preview?.close()
        lockedFile?.close()
    }
}
