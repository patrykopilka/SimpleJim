package com.simplejim.tracker.standards

import com.simplejim.tracker.strength.strengthExerciseKey

// Only for new entries. Rating lookups and personal records use the original saved name.
internal fun newExerciseName(name: String): String = when (strengthExerciseKey(name)) {
    "military press", "shoulder press" -> "Overhead Press"
    "one arm pulldown" -> "One Arm Lat Pulldown"
    "single leg squat" -> "Pistol Squat"
    else -> name
}

/** Keep the entire catalog searchable, including hidden rows with their original Compare tables. */
internal fun browseTemplates(catalog: ExerciseCatalog, loggedNames: List<String>): List<ExerciseTemplate> {
    val logged = loggedNames.filter(String::isNotBlank).associateBy(::strengthExerciseKey)
    val matched = logged.values.mapNotNull { catalog.match(it)?.name }.toSet()
    val templates = catalog.templates.map { template ->
        val visible = catalog.browseNames == null || template.name in catalog.browseNames || template.name in matched
        template.copy(visibleByDefault = visible)
    }
    val represented = templates.mapTo(mutableSetOf()) { strengthExerciseKey(it.name) }
    // The picker displays the Shoulder Press template as Overhead Press.
    if ("shoulder press" in represented) represented.add("overhead press")
    val custom = logged.filterKeys { it !in represented }.values.map { ExerciseTemplate(it) }
    return templates + custom
}
