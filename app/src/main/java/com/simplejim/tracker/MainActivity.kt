package com.simplejim.tracker

import android.content.Intent
import android.widget.Toast
import android.database.sqlite.SQLiteFullException
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.ReviewInputFailure
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.data.WorkoutStorage
import com.simplejim.tracker.ui.BackupViewModel
import com.simplejim.tracker.ui.RecentlyDeletedViewModel
import com.simplejim.tracker.ui.ReviewViewModel
import com.simplejim.tracker.ui.SimpleJimApp
import com.simplejim.tracker.ui.SpreadsheetExportViewModel
import com.simplejim.tracker.ui.theme.SimpleJimTheme
import com.simplejim.tracker.ui.theme.appearance
import com.simplejim.tracker.ui.theme.design
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val viewModel: SimpleJimViewModel by viewModels {
        SimpleJimViewModel.factory(application)
    }

    private val backups: BackupViewModel by viewModels()
    private val spreadsheets: SpreadsheetExportViewModel by viewModels()
    private val deleted: RecentlyDeletedViewModel by viewModels()
    private val cardioViewModel: CardioViewModel by viewModels()
    private val reviews: ReviewViewModel by viewModels {
        viewModelFactory {
            initializer {
                // Reviews survive rotation. Capture the models without retaining this activity.
                val workouts = viewModel
                val cardio = cardioViewModel
                ReviewViewModel(ReviewStore(application)) {
                    workouts.reloadRecoveredHistory()
                    cardio.reloadRecoveredHistory()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = WorkoutStorage.settings(application)
        // Let the app's own background show through even in three-button navigation.
        val transparent = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        val bars = WindowCompat.getInsetsController(window, window.decorView)

        setContent {
            val choices by settings.values.collectAsState()
            val mode = choices.appearance
            val dark = mode.isDark(isSystemInDarkTheme())
            SideEffect {
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            SimpleJimTheme(darkTheme = dark, design = choices.design) {
                val unavailable by WorkoutStorage.unavailable.collectAsState()
                var failureMessage by remember { mutableStateOf(R.string.open_failed) }
                var ready by remember { mutableStateOf<Boolean?>(null) }
                LaunchedEffect(ready, unavailable) {
                    if (unavailable) {
                        withContext(Dispatchers.IO) { WorkoutStorage.close(application) }
                    } else if (ready == null) {
                        ready = try {
                            withContext(Dispatchers.IO) {
                                WorkoutStorage.prepare(application)
                            }
                            true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            failureMessage = openFailureMessage(failure)
                            false
                        }
                    }
                }
                if (unavailable || ready != true) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        Text(stringResource(when {
                            unavailable -> R.string.storage_blocked
                            ready == false -> failureMessage
                            else -> R.string.opening_history
                        }))
                        if (ready == false && !unavailable) {
                            Button(onClick = { ready = null }) { Text(stringResource(R.string.storage_retry)) }
                        }
                    }
                    return@SimpleJimTheme
                }
                val saveFailed by settings.saveFailed.collectAsState()
                if (saveFailed) {
                    AlertDialog(
                        onDismissRequest = {},
                        text = { Text(stringResource(R.string.settings_save_failed)) },
                        confirmButton = {
                            Button(onClick = settings::retry) { Text(stringResource(R.string.storage_retry)) }
                        },
                    )
                }
                if (backups.restored) {
                    // Discard every pre-restore editor, retry ID, Undo and saved navigation state.
                    LaunchedEffect(Unit) {
                        Toast.makeText(application, R.string.backup_done, Toast.LENGTH_SHORT).show()
                        startActivity(Intent.makeRestartActivityTask(componentName))
                    }
                    return@SimpleJimTheme
                }
                SimpleJimApp(
                    backups = backups,
                    spreadsheets = spreadsheets,
                    deleted = deleted,
                    viewModel = viewModel,
                    cardioViewModel = cardioViewModel,
                    reviews = reviews,
                    appearance = mode,
                    onAppearanceChange = { settings.saveTheme(it.key) },
                    onDesignChange = { settings.saveDesign(it.key) },
                )
            }
        }
    }
}

internal fun openFailureMessage(failure: Exception): Int {
    val causes = generateSequence<Throwable>(failure) { it.cause }
    return when {
        causes.any { it is SQLiteFullException } -> R.string.storage_full
        causes.any { it is ReviewInputFailure } -> R.string.review_input_failed
        else -> R.string.open_failed
    }
}
