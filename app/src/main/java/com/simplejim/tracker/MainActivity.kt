package com.simplejim.tracker

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.data.WorkoutStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.AppearancePreferences
import com.simplejim.tracker.data.ReviewStore
import com.simplejim.tracker.ui.ReviewViewModel
import com.simplejim.tracker.ui.SimpleJimApp
import com.simplejim.tracker.ui.theme.AppearanceSettings
import com.simplejim.tracker.ui.theme.SimpleJimTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SimpleJimViewModel by viewModels {
        SimpleJimViewModel.factory(application)
    }

    private val cardioViewModel: CardioViewModel by viewModels()
    private val reviews: ReviewViewModel by viewModels {
        viewModelFactory { initializer { ReviewViewModel(ReviewStore(application)) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appearance = AppearanceSettings(AppearancePreferences(this))
        // Let the app's own background show through even in three-button navigation.
        val transparent = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        val bars = WindowCompat.getInsetsController(window, window.decorView)

        setContent {
            val mode = appearance.current
            val dark = mode.isDark(isSystemInDarkTheme())
            SideEffect {
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
            SimpleJimTheme(darkTheme = dark, design = appearance.design) {
                val unavailable by WorkoutStorage.unavailable.collectAsState()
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
                        } catch (_: Exception) {
                            false
                        }
                    }
                }
                if (unavailable || ready != true) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                        Text(stringResource(when {
                            unavailable -> R.string.storage_blocked
                            ready == false -> R.string.open_failed
                            else -> R.string.opening_history
                        }))
                        if (ready == false && !unavailable) {
                            Button(onClick = { ready = null }) { Text(stringResource(R.string.storage_retry)) }
                        }
                    }
                    return@SimpleJimTheme
                }
                SimpleJimApp(
                    viewModel = viewModel,
                    cardioViewModel = cardioViewModel,
                    reviews = reviews,
                    appearance = mode,
                    onAppearanceChange = appearance::select,
                    onDesignChange = appearance::selectDesign,
                )
            }
        }
    }
}
