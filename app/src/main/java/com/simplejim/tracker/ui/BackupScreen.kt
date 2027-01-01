package com.simplejim.tracker.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.simplejim.tracker.R
import com.simplejim.tracker.data.BackupProblem
import com.simplejim.tracker.data.BackupSummary
import java.text.DateFormat
import java.util.Date

@Composable
internal fun MoreButton(show: () -> Unit, export: (() -> Unit)? = null, deleted: (() -> Unit)? = null) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.backup_more))
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.backup_title)) },
                onClick = {
                    expanded = false
                    show()
                },
            )
            if (export != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.export_title)) },
                    onClick = {
                        expanded = false
                        export()
                    },
                )
            }
            if (deleted != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.deleted_title)) },
                    onClick = {
                        expanded = false
                        deleted()
                    },
                )
            }
        }
    }
}

@Composable
internal fun BackupNotice(model: BackupViewModel, ready: Boolean) {
    val failed = model.status.problem != null
    if (!failed && (!model.status.cloudAvailable || model.status.lastBackup != null)) return
    val notice = when {
        model.status.problem == BackupProblem.Cleanup -> R.string.backup_cleanup
        failed -> R.string.backup_home_error
        else -> R.string.backup_cloud_notice
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(notice),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(
            enabled = ready && !model.busy,
            onClick = {
                model.show()
                if (failed && model.status.folder != null) model.backUp()
            },
        ) { Text(stringResource(if (failed) R.string.backup_retry else R.string.backup_check)) }
    }
}

private fun date(value: Long): String = DateFormat.getDateTimeInstance().format(Date(value))

private fun BackupProblem.message() = when (this) {
    BackupProblem.InvalidFile -> R.string.backup_invalid
    BackupProblem.Password -> R.string.backup_key_error
    BackupProblem.PasswordRequired -> R.string.backup_need_secret
    BackupProblem.Recovery -> R.string.backup_need_recovery
    BackupProblem.SafetyCopy -> R.string.backup_safety_error
    BackupProblem.Changed -> R.string.backup_changed
    BackupProblem.Cleanup -> R.string.backup_cleanup
    BackupProblem.Access -> R.string.backup_access
    BackupProblem.Folder -> R.string.backup_need_folder
    BackupProblem.Write -> R.string.backup_error
}

@Composable
internal fun BackupScreen(model: BackupViewModel, ready: Boolean, idle: Boolean, unsavedCardio: Boolean) {
    val context = LocalContext.current
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) model.chooseFolder(it)
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.open(it)
    }
    val send = model.fileToSend
    LaunchedEffect(send) {
        if (send == null) return@LaunchedEffect
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".copies", send)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(send.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, null))
        } catch (_: Exception) {
            model.inaccessible()
        } finally {
            model.sent()
        }
    }
    Dialog(
        onDismissRequest = model::cancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
                val preview = model.preview
                val locked = model.lockedFile != null
                val available = ready && idle && !model.busy
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.backup_title),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = model::cancel, enabled = !model.busy) {
                        Text(stringResource(if (preview == null && !locked) R.string.backup_close else R.string.backup_cancel))
                    }
                }
                val problem = when {
                    !ready -> R.string.backup_need_recovery
                    !idle -> R.string.backup_need_idle
                    else -> (model.problem ?: model.status.problem)?.message()
                }
                if (problem != null) {
                    Text(stringResource(problem), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                }
                if (model.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.backup_wait))
                }
                val scroll = androidx.compose.runtime.key(locked, preview) { rememberScrollState() }
                Column(
                    Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        locked -> PasswordForm(false, available, model::unlock)
                        preview != null -> {
                            Summary(stringResource(R.string.backup_incoming, date(preview.incoming.createdAt)), preview.incoming)
                            HorizontalDivider()
                            Summary(stringResource(R.string.backup_current), preview.current)
                            Text(stringResource(R.string.backup_consequence))
                            Button(onClick = model::confirm, enabled = available && !unsavedCardio) {
                                Text(stringResource(R.string.backup_confirm))
                            }
                        }
                        else -> Options(
                            model, available, unsavedCardio,
                            choose = { runCatching { tree.launch(null) }.onFailure { model.inaccessible() } },
                            open = { runCatching { file.launch(arrayOf("*/*")) }.onFailure { model.inaccessible() } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(title: String, summary: BackupSummary) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.backup_count, summary.workouts, summary.cardio))
    Text(stringResource(if (summary.hasDraft) R.string.backup_draft else R.string.backup_empty))
    if (summary.recoveryParts > 0) Text(stringResource(R.string.backup_recovery_rows))
}

@Composable
private fun Options(
    model: BackupViewModel, enabled: Boolean, unsavedCardio: Boolean, choose: () -> Unit, open: () -> Unit,
) {
    val status = model.status
    val folder = status.folder
    var settingPassword by remember { mutableStateOf(false) }
    var removingPassword by remember { mutableStateOf(false) }
    Text(
        status.lastBackup?.let { stringResource(R.string.backup_last, date(it)) }
            ?: stringResource(R.string.backup_none),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(stringResource(if (status.protected) R.string.backup_encrypted else R.string.backup_private))
    OutlinedButton(onClick = { settingPassword = true }, enabled = enabled) {
        Text(stringResource(if (status.protected) R.string.backup_change_password else R.string.backup_set))
    }
    if (status.protected) {
        TextButton(onClick = { removingPassword = true }, enabled = enabled) { Text(stringResource(R.string.backup_remove)) }
    }
    if (settingPassword || removingPassword) {
        fun dismiss() {
            settingPassword = false
            removingPassword = false
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (settingPassword) {
                        PasswordForm(true, enabled) {
                            model.password(it)
                            dismiss()
                        }
                    } else Text(stringResource(R.string.backup_remove_warn))
                }
            },
            confirmButton = {
                if (removingPassword) {
                    TextButton(onClick = { model.password(null); dismiss() }, enabled = enabled) {
                        Text(stringResource(R.string.backup_remove))
                    }
                }
            },
            dismissButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.backup_cancel)) } },
        )
    }
    HorizontalDivider()
    Text(stringResource(R.string.backup_intro))
    if (folder != null) Text(stringResource(R.string.backup_folder, folder.lastPathSegment ?: folder.authority.orEmpty()))
    OutlinedButton(onClick = choose, enabled = enabled) {
        Text(stringResource(if (folder == null) R.string.backup_choose else R.string.backup_change))
    }
    if (folder != null) {
        Row(
            Modifier.fillMaxWidth().toggleable(status.automatic, enabled, Role.Switch, onValueChange = model::automatic),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.backup_auto), Modifier.weight(1f))
            Switch(status.automatic, null, enabled = enabled)
        }
        Text(stringResource(R.string.backup_auto_explain), style = MaterialTheme.typography.bodySmall)
        Button(onClick = model::backUp, enabled = enabled) { Text(stringResource(R.string.backup_now)) }
        OutlinedButton(onClick = model::share,
            enabled = enabled && status.lastBackup != null && status.lastProtected == status.protected) {
            Text(stringResource(R.string.backup_share))
        }
    }
    HorizontalDivider()
    Text(stringResource(R.string.backup_restore), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(if (unsavedCardio) R.string.backup_cardio else R.string.backup_restore_help))
    val canRestore = enabled && !unsavedCardio && folder != null
    if (status.cloudAvailable) {
        OutlinedButton(onClick = { model.open(null) }, enabled = canRestore) { Text(stringResource(R.string.backup_cloud)) }
    }
    OutlinedButton(onClick = open, enabled = canRestore) { Text(stringResource(R.string.backup_open)) }
}

@Composable
private fun PasswordForm(setting: Boolean, enabled: Boolean, submit: (String) -> Unit) {
    // Deliberately exclude passwords from saved Activity state.
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    Text(stringResource(if (setting) R.string.backup_warn else R.string.backup_unlock))
    @Composable
    fun field(value: String, label: Int, change: (String) -> Unit) {
        OutlinedTextField(
            value, { if (it.length <= 1024) change(it) }, singleLine = true,
            label = { Text(stringResource(label)) }, enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
    }
    field(password, R.string.backup_password) { password = it }
    if (setting) {
        field(repeat, R.string.backup_repeat) { repeat = it }
        if (repeat.isNotEmpty() && password != repeat) {
            Text(stringResource(R.string.backup_mismatch), color = MaterialTheme.colorScheme.error)
        }
    }
    Button(
        onClick = { submit(password); password = ""; repeat = "" },
        enabled = enabled && password.isNotEmpty() && (!setting || password == repeat),
    ) { Text(stringResource(if (setting) R.string.backup_set else R.string.backup_check)) }
}
