package com.simplejim.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplejim.tracker.motion.HowToButton
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.ExerciseTemplate
import com.simplejim.tracker.standards.StrengthComparisonDialog
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.browseTemplates
import com.simplejim.tracker.standards.catalogKey
import com.simplejim.tracker.standards.newExerciseName

@Composable
internal fun BrowseExercisesButton(
    catalog: ExerciseCatalog,
    enabled: Boolean,
    onAddPresetExercise: (String) -> Unit,
    dashboard: StrengthDashboard?,
    loggedNames: List<String> = emptyList(),
) {
    if (catalog.templates.isEmpty() && loggedNames.isEmpty()) return
    var browsing by rememberSaveable { mutableStateOf(false) }
    TextButton(
        enabled = enabled,
        onClick = { browsing = true },
        modifier = Modifier.semantics { contentDescription = "Browse exercises" },
    ) {
        Text("Browse", color = MaterialTheme.colorScheme.tertiary)
    }
    if (browsing) {
        var comparison by rememberSaveable { mutableStateOf<String?>(null) }
        ExercisePicker(
            templates = remember(catalog, loggedNames) { browseTemplates(catalog, loggedNames) },
            canAdd = enabled,
            onAdd = onAddPresetExercise,
            onCompare = { comparison = it },
            onDismiss = { browsing = false },
        )
        comparison?.let { name ->
            val exercise = catalog.templates.firstOrNull { it.name == name && it.hasStandards }
            if (exercise != null && dashboard != null) {
                val profile = dashboard.primary
                StrengthComparisonDialog(
                    name, catalog.standards[name].orEmpty(), exercise.load,
                    saved = profile.ratings[name],
                    referenceSex = profile.referenceSex,
                    dashboard = dashboard,
                    initialDimension = profile.dimension,
                ) {
                    comparison = null
                }
            }
        }
    }
}

private val wordBreak = Regex("[^\\p{L}\\p{N}]+")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExercisePicker(
    templates: List<ExerciseTemplate>,
    canAdd: Boolean = true,
    onAdd: (String) -> Unit,
    onCompare: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val canFilter = remember(templates) {
        templates.any { it.hasStandards } && templates.any { !it.hasStandards }
    }
    var filterSelected by rememberSaveable(canFilter) { mutableStateOf(false) }
    val withStandards = canFilter && filterSelected
    val hasHidden = remember(templates) { templates.any { !it.visibleByDefault } }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val words = remember(query) { query.split(wordBreak).filter { it.isNotEmpty() } }
    val includeHidden = showAll || words.isNotEmpty()
    val matches = remember(templates, words, withStandards, includeHidden) {
        templates.filter { exercise ->
            if (!includeHidden && !exercise.visibleByDefault) return@filter false
            if (withStandards && !exercise.hasStandards) return@filter false
            if (words.isEmpty()) return@filter true
            val target = newExerciseName(exercise.name)
            words.all { word ->
                exercise.name.contains(word, ignoreCase = true) || target.contains(word, ignoreCase = true) ||
                    exercise.category.contains(word, ignoreCase = true)
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val focus = LocalFocusManager.current
        Surface(
            modifier = Modifier.systemBarsPadding().imePadding().padding(12.dp)
                .widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp).fillMaxHeight(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Add exercise",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "${matches.size} of ${templates.size} exercises",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { if (it.length <= 256) query = it },
                    label = { Text("Search exercises") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(autoCorrect = false, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    trailingIcon = if (query.isEmpty()) null else {
                        { TextButton(onClick = { query = "" }) { Text("Clear") } }
                    },
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (hasHidden) {
                        FilterChip(
                            selected = includeHidden,
                            enabled = words.isEmpty(),
                            onClick = { showAll = !showAll },
                            label = { Text("Show all") },
                        )
                    }
                    if (canFilter) {
                        FilterChip(
                            selected = withStandards,
                            onClick = { filterSelected = !filterSelected },
                            label = { Text("With standards") },
                        )
                    }
                }
                HorizontalDivider()
                ExerciseList(state = key(query, withStandards, includeHidden) { rememberLazyListState() }) {
                    if (matches.isEmpty()) {
                        item {
                            Text(
                                if (templates.isEmpty()) "No exercises available. Enter a name directly in Track."
                                else if (withStandards) "No matches with standards. Try turning off the filter."
                                else if (!includeHidden && hasHidden) "Search for an exercise or choose Show all."
                                else "No matches. Try fewer words or enter your own exercise name in Track.",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    items(matches, key = { it.name }) { exercise ->
                        ExerciseChoice(
                            exercise = exercise,
                            canAdd = canAdd,
                            onAdd = {
                                onAdd(newExerciseName(exercise.name))
                                onDismiss()
                            },
                            onCompare = {
                                focus.clearFocus()
                                onCompare(exercise.name)
                            },
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExerciseList(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    // A How to dialog belongs to its row. Keep portrait rows composed behind the
    // dialog on rotation, even when the shorter landscape viewport hides them.
    BoxWithConstraints(modifier.clipToBounds()) {
        val height = if (LocalWindowInfo.current.isWindowFocused) maxHeight else maxOf(maxHeight, maxWidth)
        LazyColumn(
            modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true).height(height),
            state = state,
            contentPadding = PaddingValues(padding, padding, padding, padding + (height - maxHeight)),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseChoice(exercise: ExerciseTemplate, canAdd: Boolean, onAdd: () -> Unit, onCompare: () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth()
            .clickable(enabled = canAdd, role = Role.Button, onClickLabel = "Add to workout", onClick = onAdd),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.align(Alignment.CenterVertically)
                .heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            val target = newExerciseName(exercise.name)
            val rename = catalogKey(exercise.name) == "shoulder press"
            Text(if (rename) target else exercise.name, style = MaterialTheme.typography.titleSmall)
            if (target != exercise.name) {
                Text(
                    if (rename) "Listed as ${exercise.name}" else "Logs as $target",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (exercise.category.isNotBlank()) {
                Text(
                    exercise.category,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        // Move both actions below the name together when the row is too narrow.
        FlowRow(Modifier.align(Alignment.CenterVertically).padding(horizontal = 8.dp)) {
            HowToButton(exercise.name)
            if (exercise.hasStandards) {
                TextButton(
                    onClick = onCompare,
                    modifier = Modifier.semantics { contentDescription = "Compare ${exercise.name}" },
                ) {
                    Text("Compare", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
    }
}
