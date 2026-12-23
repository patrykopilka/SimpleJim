package com.simplejim.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftReplacementAction
import com.simplejim.tracker.R
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.isBackdatedWorkout
import com.simplejim.tracker.toWorkoutSetOrNull
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.data.WorkoutExercise
import com.simplejim.tracker.data.WorkoutSession
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LoadConvention
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.scoring.isLegacyBenchName
import com.simplejim.tracker.standards.match
import com.simplejim.tracker.standards.rememberExerciseCatalog
import com.simplejim.tracker.ui.theme.Appearance
import com.simplejim.tracker.ui.theme.AppearanceButton
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

@Composable
internal fun SimpleJimApp(
    viewModel: SimpleJimViewModel,
    cardioViewModel: CardioViewModel,
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
) {
    val catalog = rememberExerciseCatalog()
    val state = viewModel.uiState
    val referenceSex = viewModel.referenceSex
    val lifter = viewModel.lifter
    val tabs = SimpleJimTab.entries
    val selected = state.selectedTab
    var range by rememberSaveable(lifter) { mutableStateOf<StrengthRange?>(null) }
    val strength = viewModel.strengthHistory
    BackHandler(enabled = state.selectedTab == SimpleJimTab.History && strength.isOpen) {
        viewModel.goBackFromStrengthHistory()
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    state.pendingDraftReplacement?.let { action ->
        val repeat = action == DraftReplacementAction.Repeat
        AlertDialog(
            onDismissRequest = viewModel::cancelDraftReplacement,
            title = { Text(if (repeat) "Replace this draft?" else "Clear this draft?") },
            text = {
                Text(
                    if (repeat) "Use the most recent workout’s exercises and sets? This replaces your draft and notes but keeps the workout date you selected."
                    else "Your current draft will be discarded. Saved history will not change.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDraftReplacement) {
                    Text(if (repeat) "Replace draft" else "Clear draft")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelDraftReplacement) { Text("Keep draft") }
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            CompactHeader(appearance, onAppearanceChange)
            TabRow(
                selectedTabIndex = tabs.indexOf(selected),
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                tabs.forEach { tab ->
                    Tab(
                        selected = selected == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(text = tab.name) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (selected) {
                SimpleJimTab.Home -> {
                    val reviews = rememberSetReviews(state.history)
                    var reviewing by rememberSaveable { mutableStateOf(false) }
                    if (reviewing) SetReviewDialog(state.history, reviews, state.legacyBenchSessionIds) { reviewing = false }
                    StrengthHome(
                        modifier = Modifier.weight(1f),
                        timeline = if (state.historyReady) {
                            rememberFoundationalTimeline(
                                state.history, lifter, reviews.confirmations, state.legacyBenchSessionIds,
                            )
                        } else null,
                        selectedRange = range,
                        onRangeChange = { range = it },
                        lifter = lifter,
                        referenceSex = referenceSex,
                        onProfileChange = viewModel::setLifterProfile,
                        hasHistory = state.history.isNotEmpty(),
                        onReview = { reviewing = true },
                        onHistory = {
                            viewModel.selectTab(SimpleJimTab.History)
                            viewModel.openStrengthHistory()
                        },
                        onTrack = { viewModel.selectTab(SimpleJimTab.Track) },
                        onAdd = {
                            viewModel.addPresetExercise(it)
                            viewModel.selectTab(SimpleJimTab.Track)
                        },
                        canAdd = state.draftReady && !state.draftBusy && state.pendingDraftReplacement == null &&
                            state.draftStorageError == null,
                        loadFailed = !state.historyReady && state.draftStorageError != null,
                        draftError = state.draftStorageError != null,
                        hasDraft = state.currentDraft().hasMeaningfulInput(),
                    )
                }
                SimpleJimTab.Track -> TrackScreen(
                    catalog = catalog,
                    dashboard = if (state.historyReady && catalog.standards.isNotEmpty()) {
                        rememberComparisonDashboard(state.history, catalog, referenceSex, lifter)
                    } else null,
                    keyboardVisible = keyboardVisible,
                    modifier = Modifier.weight(1f),
                    state = state,
                    today = remember(rememberClockRevision()) { LocalDate.now() },
                    onDateChange = viewModel::updateWorkoutDate,
                    onNotesChange = viewModel::updateNotes,
                    onExerciseNameChange = viewModel::updateExerciseName,
                    onSetWeightChange = viewModel::updateSetWeight,
                    onSetRepsChange = viewModel::updateSetReps,
                    onAddExercise = viewModel::addExercise,
                    onAddPresetExercise = viewModel::addPresetExercise,
                    onRemoveExercise = viewModel::removeExercise,
                    onAddSet = viewModel::addSet,
                    onCopyLastSet = viewModel::copyLastSet,
                    onRemoveLastSet = viewModel::removeLastSet,
                    onResetDraft = viewModel::requestDraftReset,
                    onRetryDraftStorage = viewModel::retryDraftStorage,
                    onRepeatLastWorkout = viewModel::requestRepeatLastWorkout,
                )

                SimpleJimTab.History -> if (strength.isOpen) {
                    StrengthHistoryScreen(
                        modifier = Modifier.weight(1f),
                        state = strength,
                        onSelectExercise = viewModel::selectStrengthExercise,
                        onRetry = viewModel::reloadStrengthHistory,
                        onBack = viewModel::goBackFromStrengthHistory,
                    )
                } else {
                    HistoryScreen(
                        modifier = Modifier.weight(1f),
                        history = state.history,
                        lastSavedId = state.lastSavedId,
                        onStrengthHistory = viewModel::openStrengthHistory,
                    )
                }

                SimpleJimTab.Cardio -> CardioScreen(Modifier.weight(1f), cardioViewModel)
            }
            if (selected == SimpleJimTab.Track && state.draftReady && !keyboardVisible) {
                SaveBar(date = state.draftDate, onSaveWorkout = viewModel::saveWorkout, enabled = !state.draftBusy)
            }
        }
    }
}

@Composable
private fun CompactHeader(appearance: Appearance, onAppearanceChange: (Appearance) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val showStamp = maxWidth >= 392.dp * scale
        val largeTitle = maxWidth >= (if (showStamp) 446.dp else 340.dp) * scale
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = if (largeTitle) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (showStamp) LiftLogStamp()
            AppearanceButton(appearance, onAppearanceChange)
        }
    }
}

@Composable
private fun LiftLogStamp() {
    val accent = MaterialTheme.colorScheme.tertiary
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.background,
        contentColor = accent,
        border = BorderStroke(1.dp, accent),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(modifier = Modifier.size(5.dp), shape = CircleShape, color = accent) {}
            Text(
                text = "LIFT LOG",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp,
            )
        }
    }
}

@Composable
private fun SaveBar(date: LocalDate?, onSaveWorkout: () -> Unit, enabled: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Button(
                onClick = onSaveWorkout,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                val label = if (date == null) "Save Workout"
                    else "Save Workout · ${date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}"
                Text(label, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun TrackScreen(
    catalog: ExerciseCatalog,
    dashboard: StrengthDashboard?,
    keyboardVisible: Boolean,
    modifier: Modifier,
    state: SimpleJimUiState,
    today: LocalDate,
    onDateChange: (LocalDate?) -> Unit,
    onNotesChange: (String) -> Unit,
    onExerciseNameChange: (Long, String) -> Unit,
    onSetWeightChange: (Long, String, String) -> Unit,
    onSetRepsChange: (Long, String, String) -> Unit,
    onAddExercise: () -> Unit,
    onAddPresetExercise: (String) -> Unit,
    onRemoveExercise: (Long) -> Unit,
    onAddSet: (Long) -> Unit,
    onCopyLastSet: (Long) -> Unit,
    onRemoveLastSet: (Long) -> Unit,
    onResetDraft: () -> Unit,
    onRetryDraftStorage: () -> Unit,
    onRepeatLastWorkout: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Leave the focused field visible on small screens. Restore the warning on dismiss
        // if the user has not edited the draft. Storage failures remain visible.
        state.validationMessage?.takeUnless { keyboardVisible }?.let { message ->
            StatusCard(
                title = "Can't save yet",
                body = message,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp),
            )
        }
        state.draftStorageError?.let { message ->
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                StatusCard(
                    title = "Workout storage",
                    body = message,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(onClick = onRetryDraftStorage, enabled = !state.draftBusy) {
                    Text(if (state.draftReady) "Retry draft save" else "Try loading again")
                }
                if (state.canDiscardUnreadableDraft) {
                    TextButton(onClick = onResetDraft, enabled = !state.draftBusy) {
                        Text("Start fresh without this draft")
                    }
                }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Workout log",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = when {
                            !state.draftReady && state.draftBusy -> "Loading workout draft…"
                            !state.draftReady -> "Workout draft not loaded."
                            state.draftBusy -> "Updating workout…"
                            state.pendingDraftWrites > 0 -> "Saving draft…"
                            state.history.isEmpty() -> "Start with one exercise."
                            else -> "Last session · ${formatSessionDate(state.history.first())}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!state.draftReady) return@LazyColumn

            item {
                WorkoutDateField(
                    date = state.draftDate,
                    today = today,
                    onDateChange = onDateChange,
                    enabled = !state.draftBusy && state.pendingDraftReplacement == null,
                )
            }

            item {
                QuickAddRow(
                    catalog = catalog,
                    dashboard = dashboard,
                    presets = state.quickPresets,
                    loggedNames = remember(state.history) {
                        state.history.flatMap { session -> session.exercises.map { it.name } }.distinct()
                    },
                    enabled = !state.draftBusy && state.pendingDraftReplacement == null,
                    onAddPresetExercise = onAddPresetExercise,
                )
            }

            if (state.canRepeatLastWorkout) {
                item {
                    TextButton(onClick = onRepeatLastWorkout) { Text("Repeat Last Workout") }
                }
            }

            itemsIndexed(
                items = state.draftExercises,
                key = { _, exercise -> exercise.id },
            ) { index, exercise ->
                ExerciseEditorCard(
                    index = index,
                    exercise = exercise,
                    measurementHint = catalog.match(exercise.name)?.let { template ->
                        when (template.load) {
                            LoadConvention.NONE -> {
                                val rows = catalog.standards[template.name].orEmpty()
                                when {
                                    rows.any { it.unit == "reps" } -> "For bodyweight reps, enter 0 lb."
                                    rows.any { it.unit == "sec" } -> "Use Compare for timed exercises."
                                    else -> null
                                }
                            }
                            LoadConvention.DUMBBELL -> "Enter the weight of one dumbbell."
                            LoadConvention.BAR -> "Include the bar in the weight."
                            else -> null
                        }
                    },
                    canRemoveExercise = state.draftExercises.size > 1,
                    onNameChange = { onExerciseNameChange(exercise.id, it) },
                    onWeightChange = { setId, weight -> onSetWeightChange(exercise.id, setId, weight) },
                    onRepsChange = { setId, reps -> onSetRepsChange(exercise.id, setId, reps) },
                    onAddSet = { onAddSet(exercise.id) },
                    onCopyLastSet = { onCopyLastSet(exercise.id) },
                    onRemoveLastSet = { onRemoveLastSet(exercise.id) },
                    onRemoveExercise = { onRemoveExercise(exercise.id) },
                )
            }

            item {
                OutlinedButton(
                    onClick = onAddExercise,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add New Exercise")
                }
            }

            item {
                OutlinedTextField(
                    value = state.draftNotes,
                    onValueChange = onNotesChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Workout notes (optional)") },
                    maxLines = 4,
                    shape = RoundedCornerShape(12.dp),
                )
            }

            item {
                TextButton(onClick = onResetDraft, enabled = !state.draftBusy) { Text("Start Fresh") }
            }
        }
    }
}

@Composable
private fun QuickAddRow(
    catalog: ExerciseCatalog,
    dashboard: StrengthDashboard?,
    enabled: Boolean,
    presets: List<String>,
    loggedNames: List<String>,
    onAddPresetExercise: (String) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Quick add",
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            BrowseExercisesButton(catalog, enabled, onAddPresetExercise, dashboard, loggedNames)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets) { preset ->
                OutlinedButton(enabled = enabled, onClick = { onAddPresetExercise(preset) }) {
                    Text(preset)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseEditorCard(
    index: Int,
    exercise: DraftExercise,
    canRemoveExercise: Boolean,
    onNameChange: (String) -> Unit,
    onWeightChange: (String, String) -> Unit,
    onRepsChange: (String, String) -> Unit,
    onAddSet: () -> Unit,
    onCopyLastSet: () -> Unit,
    onRemoveLastSet: () -> Unit,
    measurementHint: String? = null,
    onRemoveExercise: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Exercise ${index + 1}",
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (canRemoveExercise) {
                    TextButton(
                        onClick = onRemoveExercise,
                        modifier = Modifier.semantics { contentDescription = "Remove exercise ${index + 1}" },
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            OutlinedTextField(
                value = exercise.name,
                onValueChange = onNameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Name (e.g. Squat)") },
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                singleLine = true,
            )
            if (exercise.nameForSave != exercise.name.trim()) {
                Text("Saves as ${exercise.nameForSave}", style = MaterialTheme.typography.bodySmall)
            }
            if (isLegacyBenchName(exercise.name)) {
                Text("For a Chest score, log Paused Bench Press.", style = MaterialTheme.typography.bodySmall)
            }
            if (measurementHint != null) {
                Text(measurementHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            exercise.sets.forEachIndexed { setIndex, set ->
                key(set.id) {
                    SetEditorRow(
                        exerciseNumber = index + 1,
                        setNumber = setIndex + 1,
                        hasNextSet = setIndex < exercise.sets.lastIndex,
                        weight = set.weight,
                        reps = set.reps,
                        onWeightChange = { onWeightChange(set.id, it) },
                        onRepsChange = { onRepsChange(set.id, it) },
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onAddSet) { Text("Add blank set") }
                TextButton(
                    onClick = onCopyLastSet,
                    enabled = exercise.sets.lastOrNull()?.toWorkoutSetOrNull() != null,
                ) { Text("Copy last set") }

                if (exercise.sets.size > 1) {
                    TextButton(onClick = onRemoveLastSet) {
                        Text("Remove last set", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SetEditorRow(
    exerciseNumber: Int,
    setNumber: Int,
    hasNextSet: Boolean,
    weight: String,
    reps: String,
    onWeightChange: (String) -> Unit,
    onRepsChange: (String) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stackFields = maxWidth < 252.dp || LocalDensity.current.fontScale >= 1.25f
        val shape = RoundedCornerShape(10.dp)
        val number: @Composable () -> Unit = {
            Text(
                text = "Set $setNumber",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            )
        }
        val setLabel = "Exercise $exerciseNumber, set $setNumber"
        val weightField: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedTextField(
                value = weight,
                onValueChange = onWeightChange,
                modifier = modifier.semantics { contentDescription = "$setLabel, weight in pounds" },
                label = { Text("Weight (lb)") },
                shape = shape,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                singleLine = true,
            )
        }
        val repsField: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedTextField(
                value = reps,
                onValueChange = onRepsChange,
                modifier = modifier.semantics { contentDescription = "$setLabel, reps" },
                label = { Text("Reps") },
                shape = shape,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = if (hasNextSet) ImeAction.Next else ImeAction.Done,
                ),
                singleLine = true,
            )
        }

        if (stackFields) {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                number()
                weightField(Modifier.fillMaxWidth())
                repsField(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                number()
                weightField(Modifier.weight(1.25f))
                repsField(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun HistoryScreen(
    modifier: Modifier,
    history: List<WorkoutSession>,
    lastSavedId: Long?,
    onStrengthHistory: () -> Unit,
) {
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val savedIndex = if (lastSavedId == null) -1 else history.indexOfFirst { it.id == lastSavedId }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            OutlinedButton(onClick = onStrengthHistory, modifier = Modifier.fillMaxWidth()) {
                Text("Strength history")
            }
        }
        if (history.isEmpty()) {
            item {
                StatusCard(
                    title = "Nothing here yet",
                    body = "Your logged workouts will appear here in reverse chronological order.",
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    aside = "Big lifts. Small paperwork.",
                )
            }
        }

        if (savedIndex >= 0) {
            item {
                val saved = history[savedIndex]
                StatusCard(
                    title = "Workout Saved!",
                    body = "Saved for ${formatSessionDate(saved)}.",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onViewWorkout = if (savedIndex == 0) null else {
                        // The history shortcut and this confirmation precede the workouts.
                        { scope.launch { scroll.scrollToItem(savedIndex + 2) } }
                    },
                )
            }
        }

        items(history, key = { it.id }) { session ->
            HistorySessionCard(session)
        }
    }
}

@Composable
private fun HistorySessionCard(session: WorkoutSession) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = formatSessionDate(session),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (session.notes.isNotEmpty()) {
                Text(
                    text = session.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (session.hasUnreadableDetails) {
                    Text("Some exercise details could not be read. The saved workout is unchanged.")
                }
                session.exercises.forEach { exercise ->
                    ExerciseSummaryRow(exercise)
                }
            }
        }
    }
}

@Composable
private fun ExerciseSummaryRow(exercise: WorkoutExercise) {
    Column {
        Text(
            text = exercise.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = exercise.sets.joinToString("  ·  ") { "${it.weight} lb × ${it.reps}" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusCard(
    title: String,
    body: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    aside: String? = null,
    onViewWorkout: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(text = body, style = MaterialTheme.typography.bodySmall)
            if (onViewWorkout != null) {
                TextButton(onClick = onViewWorkout) {
                    Text("View workout", color = contentColor, fontWeight = FontWeight.Bold)
                }
            }
            if (aside != null) {
                Text(
                    text = aside,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

private fun formatSessionDate(session: WorkoutSession): String {
    val format = if (isBackdatedWorkout(session.id, session.performedAt)) {
        DateFormat.getDateInstance(DateFormat.MEDIUM)
    } else SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
    return format.format(Date(session.performedAt))
}
