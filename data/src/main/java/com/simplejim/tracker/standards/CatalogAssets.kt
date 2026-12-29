package com.simplejim.tracker.standards

import android.content.res.AssetManager
import java.io.IOException

fun AssetManager.readCatalog(): ExerciseCatalog = try {
    val catalog = open("private-standards/templates.tsv").bufferedReader().useLines { names ->
        open("private-standards/standards.tsv").bufferedReader().useLines { rows ->
            parseCatalog(names, rows)
        }
    }
    try {
        open("private-standards/browse.txt").bufferedReader().use { catalog.withBrowseList(it.readLines()) }
    } catch (_: IOException) {
        catalog
    }
} catch (_: IOException) {
    // Local reference files are optional. Normal workout entry always remains available.
    ExerciseCatalog()
} catch (_: IllegalArgumentException) {
    ExerciseCatalog()
}
