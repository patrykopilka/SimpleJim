package com.simplejim.tracker.standards

import android.content.res.AssetManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class LoadConvention(val code: String) {
    NONE(""), TOTAL("weight"), BAR("bar"), DUMBBELL("dumbbell"), CARRY("carry"),
}

internal data class ExerciseTemplate(
    val name: String,
    val category: String = "",
    val hasStandards: Boolean = false,
    val load: LoadConvention = LoadConvention.NONE,
    val muscle: Muscle = Muscle.OTHER,
    val visibleByDefault: Boolean = true,
)

internal data class StandardRow(
    val sex: String,
    val unit: String,
    val dimension: String,
    val axis: Double?,
    // A null threshold is the literal "<1" used for reps, never missing data.
    val levels: List<Double?>,
    val bodyweightUnit: String = if (unit == "kg" || unit == "load-kg") "kg" else "lb",
)

internal val sexes = listOf("M", "F")
internal val units = listOf("lb", "kg", "ratio", "reps", "sec", "load-lb", "load-kg")
internal val dimensions = listOf("overall", "bodyweight", "age")

internal fun StandardRow.isUsable(): Boolean {
    if (sex !in sexes || unit !in units || !usableThresholds(levels)) return false
    if (unit == "ratio") {
        return dimension == "overall" && axis == null &&
            levels.all { it != null && it >= 0 && BigDecimal.valueOf(it).scale() <= 2 }
    }
    if (unit != "reps" && levels.any { it == null }) return false
    if (unit == "reps" && levels.filterNotNull().any { it < 1 || it % 1 != 0.0 }) return false
    return when (dimension) {
        "overall" -> axis == null
        "bodyweight", "age" -> axis != null && axis.isFinite() && axis > 0
        else -> false
    }
}

internal data class ExerciseCatalog(
    val templates: List<ExerciseTemplate> = emptyList(),
    val standards: Map<String, List<StandardRow>> = emptyMap(),
    val loading: Boolean = false,
    val browseNames: Set<String>? = null,
) {
    val byKey = templates.associateBy { catalogKey(it.name) }
}

private data class RowKey(
    val name: String,
    val sex: String,
    val unit: String,
    val dimension: String,
    val bodyweightUnit: String,
    val axis: Double?,
)

private val unsignedDecimal = Regex("[0-9]+(?:\\.[0-9]+)?")
private fun String.measurement(): Double {
    require(unsignedDecimal.matches(this))
    return toDouble().also { require(it.isFinite()) }
}

internal fun parseCatalog(names: Sequence<String>, records: Sequence<String>): ExerciseCatalog {
    val templates = names.map { line ->
        val pair = line.split('\t')
        require(pair.size in 3..4 && pair[0].isNotBlank() && pair[0].trim() == pair[0])
        require(pair[1] == "0" || pair[1] == "1")
        val load = requireNotNull(LoadConvention.entries.singleOrNull { it.code == pair[2] })
        val muscle = pair.getOrNull(3)?.let { Muscle.valueOf(it) } ?: Muscle.OTHER
        ExerciseTemplate(
            pair[0], category = if (pair.size == 4) muscle.label else "",
            hasStandards = pair[1] == "1", load = load, muscle = muscle,
        )
    }.toList()
    require(templates.distinctBy { catalogKey(it.name) }.size == templates.size)

    // Never substitute another lift, cohort, unit or nearby age for an absent row.
    val rows = mutableMapOf<String, MutableList<StandardRow>>()
    // The same printed numbers recur across thousands of rows. Parse each token once.
    val numbers = mutableMapOf<String, Double>()
    fun number(token: String) = numbers.getOrPut(token) { token.measurement() }
    val seen = mutableSetOf<RowKey>()
    for (line in records) {
        val cells = line.split('\t')
        require(cells.size == 10)
        val axis = cells[4].takeIf { it.isNotEmpty() }?.let(::number)
        val metricAxis = cells[2] == "reps-kg" || cells[2] == "sec-kg"
        require(!metricAxis || cells[3] == "bodyweight")
        val unit = if (metricAxis) cells[2].removeSuffix("-kg") else cells[2]
        val levels = cells.drop(5).map {
            when {
                unit == "reps" && it == "<1" -> null
                unit.isSignedLoad() && it.startsWith('-') -> -number(it.drop(1))
                unit == "ratio" -> number(it).also { value ->
                    val published = it.toBigDecimal()
                    require(published.scale() <= 2 && published.compareTo(BigDecimal.valueOf(value)) == 0)
                }
                else -> number(it)
            }
        }
        val row = StandardRow(
            cells[1], unit, cells[3], axis, levels,
            bodyweightUnit = if (metricAxis || unit == "kg" || unit == "load-kg") "kg" else "lb",
        )
        require(row.isUsable())
        require(seen.add(RowKey(cells[0], row.sex, row.unit, row.dimension, row.bodyweightUnit, row.axis)))
        rows.getOrPut(cells[0]) { mutableListOf() }.add(row)
    }
    require(rows.keys == templates.filter { it.hasStandards }.map { it.name }.toSet())
    for (template in templates) {
        val references = rows[template.name].orEmpty()
        val hasWeight = references.any { it.unit == "lb" || it.unit == "kg" }
        require(hasWeight == (template.load != LoadConvention.NONE))
        require(hasWeight || references.none { it.unit == "ratio" })
    }
    return ExerciseCatalog(templates, rows)
}

// A missing or inconsistent Browse list must never prevent the comparison tables from loading.
internal fun ExerciseCatalog.withBrowseList(names: List<String>): ExerciseCatalog {
    val available = templates.mapTo(mutableSetOf()) { it.name }
    val requested = names.toSet()
    if (requested.isEmpty() || requested.size != names.size || !available.containsAll(requested)) return this
    return copy(browseNames = requested)
}

private fun AssetManager.readCatalog(): ExerciseCatalog = try {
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

@Composable
internal fun rememberExerciseCatalog(): ExerciseCatalog {
    val assets = LocalContext.current.applicationContext.assets
    return produceState(ExerciseCatalog(loading = true), assets) {
        value = withContext(Dispatchers.IO) { assets.readCatalog() }
    }.value
}
