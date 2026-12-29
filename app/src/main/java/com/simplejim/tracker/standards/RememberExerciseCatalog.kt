package com.simplejim.tracker.standards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberExerciseCatalog(): ExerciseCatalog {
    val assets = LocalContext.current.applicationContext.assets
    return produceState(ExerciseCatalog(loading = true), assets) {
        value = withContext(Dispatchers.IO) { assets.readCatalog() }
    }.value
}
