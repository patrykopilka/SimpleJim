package com.simplejim.tracker

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.AppearancePreferences
import com.simplejim.tracker.ui.SimpleJimApp
import com.simplejim.tracker.ui.theme.AppearanceSettings
import com.simplejim.tracker.ui.theme.SimpleJimTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SimpleJimViewModel by viewModels {
        SimpleJimViewModel.factory(application)
    }

    private val cardioViewModel: CardioViewModel by viewModels()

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
                SimpleJimApp(
                    viewModel = viewModel,
                    cardioViewModel = cardioViewModel,
                    appearance = mode,
                    onAppearanceChange = appearance::select,
                    onDesignChange = appearance::selectDesign,
                )
            }
        }
    }
}
