package com.simplejim.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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
import com.simplejim.tracker.ChartWorkout
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftReplacementAction
import com.simplejim.tracker.R
import com.simplejim.tracker.SavedWorkoutEditor
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.SimpleJimViewModel
import com.simplejim.tracker.WorkoutAction
import com.simplejim.tracker.WorkoutInputs
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.CardioState
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.motion.HowToButton
import com.simplejim.tracker.scoring.isLegacyBenchName
import com.simplejim.tracker.standards.ExerciseCatalog
import com.simplejim.tracker.standards.LoadConvention
import com.simplejim.tracker.standards.StrengthDashboard
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.standards.match
import com.simplejim.tracker.standards.rememberExerciseCatalog
import com.simplejim.tracker.toWorkoutSetOrNull
import com.simplejim.tracker.ui.theme.AppTabs
import com.simplejim.tracker.ui.theme.Appearance
import com.simplejim.tracker.ui.theme.AppearanceButton
import com.simplejim.tracker.ui.theme.Design
import com.simplejim.tracker.ui.theme.ExerciseHeading
import com.simplejim.tracker.ui.theme.LocalDesign
import com.simplejim.tracker.ui.theme.LogRule
import com.simplejim.tracker.ui.theme.Masthead
import com.simplejim.tracker.ui.theme.SetLine
import com.simplejim.tracker.ui.theme.logBorder
import com.simplejim.tracker.ui.theme.logEdge
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

@Composable
internal fun SimpleJimApp(
    viewModel: SimpleJimViewModel,
    cardioViewModel: CardioViewModel,
    reviews: ReviewViewModel,
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    onDesignChange: (Design) -> Unit,
    backups: BackupViewModel? = null,
    spreadsheets: SpreadsheetExportViewModel? = null,
    deleted: RecentlyDeletedViewModel? = null,
) {
    val catalog = rememberExerciseCatalog()
    val state = viewModel.uiState
    val referenceSex = viewModel.referenceSex
    val lifter = viewModel.lifter
    val selected = state.selectedTab
    var range by rememberSaveable(lifter) { mutableStateOf<StrengthRange?>(null) }
    val strength = viewModel.strengthHistory
    val editor = viewModel.editing
    val cardioReady = reviews.recoveryReady && reviews.canWrite && cardioViewModel.state.historyReady &&
        !cardioViewModel.state.saving && !cardioViewModel.changeBusy && !viewModel.changeBusy && !state.draftBusy
    val onCardioChange: ((CardioEntry, WorkoutAction) -> Unit)? = if (cardioReady) {
        { entry, action -> cardioViewModel.beginChange(entry, action == WorkoutAction.Delete) }
    } else null
    // The calendar shows one Undo, for the latest change across both types of workout.
    fun cardioChanged() {
        viewModel.dismissUndo()
        reviews.refresh()
    }
    fun workoutChanged() {
        cardioViewModel.dismissUndo()
        reviews.refresh()
    }
    val cardioUndo: @Composable () -> Unit = {
        cardioViewModel.undo?.let { change ->
            UndoBar(
                stringResource(if (change.deletion) R.string.cardio_deleted else R.string.cardio_updated),
                undo = { cardioViewModel.undoChange(reviews::refresh) },
                dismiss = cardioViewModel::dismissUndo,
                enabled = cardioReady,
            )
        }
    }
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

    if (deleted != null) ExpiredActivityCleanup(deleted, reviews)
    if (backups?.visible == true || spreadsheets?.visible == true || deleted?.visible == true) {
        val draftSaved = state.pendingDraftWrites == 0 && !state.draftBusy &&
            (state.canDiscardUnreadableDraft || state.draftReady && state.draftStorageError == null)
        val idle = reviews.canWrite && !viewModel.changeBusy && !cardioViewModel.changeBusy &&
            !cardioViewModel.state.saving && editor == null && cardioViewModel.editing == null &&
            viewModel.deleting == null && cardioViewModel.deleting == null && state.pendingDraftReplacement == null
        if (backups?.visible == true) {
            val unsavedCardio = cardioViewModel.state.fieldValues.values.any {
                listOf(it.distance, it.duration, it.floors, it.incline, it.level).any(String::isNotEmpty)
            }
            BackupScreen(backups, reviews.recoveryReady, idle && draftSaved, unsavedCardio)
        } else if (spreadsheets?.visible == true) {
            SpreadsheetExportScreen(spreadsheets, reviews.recoveryReady, idle && draftSaved)
        } else if (deleted != null) {
            RecentlyDeletedScreen(
                deleted, reviews.recoveryReady, idle && draftSaved, reviews.failed, reviews::refresh,
            ) {
                // As with a new save, retire the single immediate Undo across both tabs.
                viewModel.dismissUndo()
                cardioViewModel.dismissUndo()
                reviews.refreshAfterRestore()
            }
        }
    }
    val actions: @Composable () -> Unit = {
        Row {
            AppearanceButton(appearance, onDesignChange, onAppearanceChange)
            if (backups != null) MoreButton(backups::show, spreadsheets?.let { it::show }, deleted?.let { it::show })
        }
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
            if (editor != null) {
                EditWorkoutHeader(editor, viewModel::cancelChange)
            } else if (LocalDesign.current != Design.Classic) {
                Masthead(selected, keyboardVisible, viewModel::selectTab, actions)
            } else {
                CompactHeader(actions)
                AppTabs(selected, viewModel::selectTab)
            }

            when (selected) {
                SimpleJimTab.Home -> {
                    if (backups != null) BackupNotice(backups, reviews.recoveryReady)
                    ReviewNotice(reviews, showHistory = true)
                    var reviewing by rememberSaveable { mutableStateOf(false) }
                    if (reviewing && reviews.snapshot != null) SetReviewDialog(state.history, reviews, state.legacyBenchSessionIds) { reviewing = false }
                    StrengthHome(
                        modifier = Modifier.weight(1f),
                        timeline = if (state.historyReady && reviews.snapshot != null) {
                            rememberHomeTimeline(
                                state.history, lifter, reviews.confirmations(state.history), state.legacyBenchSessionIds,
                            )?.strength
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
                            viewModel.draftInputs.addPresetExercise(it)
                            viewModel.selectTab(SimpleJimTab.Track)
                        },
                        canAdd = state.draftReady && !state.draftBusy && state.pendingDraftReplacement == null &&
                            state.draftStorageError == null,
                        loadFailed = state.historyLoadFailed,
                        draftError = state.draftStorageError != null,
                        hasDraft = state.currentDraft().hasMeaningfulInput(),
                    )
                }
                SimpleJimTab.Athlete -> AthleteScreen(
                    reviews = reviews,
                    modifier = Modifier.weight(1f),
                    state = state,
                    lifter = lifter,
                    vo2Reading = viewModel.vo2Reading,
                    onSaveVo2 = viewModel::saveVo2Reading,
                    cardioViewModel = cardioViewModel,
                    range = range,
                    onRangeChange = { range = it },
                    onNavigate = viewModel::selectTab,
                )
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
                    inputs = viewModel.draftInputs,
                    onResetDraft = viewModel::requestDraftReset,
                    onRetryDraftStorage = viewModel::retryDraftStorage,
                    onRetryHistory = viewModel::retryInitialHistory,
                    onRepeatLastWorkout = viewModel::requestRepeatLastWorkout,
                )

                SimpleJimTab.History -> {
                    val historyState = rememberSaveableStateHolder()
                    LaunchedEffect(cardioViewModel) { cardioViewModel.refresh() }
                    if (editor != null) {
                        TrackScreen(
                            catalog = catalog,
                            dashboard = if (catalog.standards.isNotEmpty()) {
                                rememberComparisonDashboard(state.history, catalog, referenceSex, lifter)
                            } else null,
                            keyboardVisible = keyboardVisible,
                            modifier = Modifier.weight(1f),
                            state = editor.state,
                            today = remember(editor, rememberClockRevision()) { LocalDate.now(editor.zone) },
                            onDateChange = editor::selectDate,
                            inputs = editor.inputs,
                            editor = editor,
                        )
                        if (!keyboardVisible) {
                            SaveBar(
                                date = null,
                                onSaveWorkout = { viewModel.saveChanges(::workoutChanged) },
                                enabled = !viewModel.changeBusy && !editor.stale && editor.changed && reviews.recoveryReady,
                                editing = true,
                            )
                        }
                    } else if (strength.isOpen) {
                        StrengthHistoryScreen(
                            modifier = Modifier.weight(1f),
                            state = strength,
                            onSelectExercise = viewModel::selectStrengthExercise,
                            onRetry = viewModel::reloadStrengthHistory,
                            onBack = viewModel::goBackFromStrengthHistory,
                            onOpenWorkout = viewModel::openCalendarWorkout,
                        )
                    } else historyState.SaveableStateProvider("workouts") {
                        if (!reviews.recoveryReady) ReviewNotice(reviews, showHistory = true)
                        HistoryScreen(
                            modifier = Modifier.weight(1f),
                            history = state.history,
                            lastSavedId = state.lastSavedId,
                            cardio = cardioViewModel.state,
                            onRetryCardio = cardioViewModel::refresh,
                            onStrengthHistory = viewModel::openStrengthHistory,
                            pendingWorkout = viewModel.pendingCalendarWorkout ?: cardioViewModel.focusEntry?.let {
                                ChartWorkout.Cardio(it.id, it.recordedAt, it.localDate)
                            },
                            onWorkoutOpened = {
                                cardioViewModel.entryFocused()
                                viewModel.calendarWorkoutOpened()
                                viewModel.workoutFocused()
                            },
                            onChange = if (state.historyReady && reviews.recoveryReady &&
                                !state.draftBusy && !viewModel.changeBusy
                            ) {
                                viewModel::requestChange
                            } else null,
                            onCardioChange = onCardioChange,
                            focusWorkoutId = viewModel.focusWorkoutId.takeUnless { viewModel.changeBusy },
                            undoBar = {
                                cardioUndo()
                                viewModel.change?.let { change ->
                                    UndoBar(
                                        stringResource(if (change.deleted) R.string.workout_deleted else R.string.workout_updated),
                                        undo = { viewModel.undoChanges(reviews::refresh) },
                                        dismiss = viewModel::dismissUndo,
                                    )
                                }
                            },
                            catalog = catalog,
                            historyStatus = when {
                                state.historyReady -> null
                                state.historyLoadFailed -> "Could not load workouts. Open Track to retry."
                                else -> "Loading workouts…"
                            },
                        )
                    }
                }

                SimpleJimTab.Cardio -> {
                    if (!reviews.recoveryReady) ReviewNotice(reviews, showHistory = true)
                    CardioScreen(
                        Modifier.weight(1f), cardioViewModel, viewModel::openCalendarWorkout, onCardioChange, cardioUndo,
                    )
                }
            }
            WorkoutChangeDialogs(viewModel, ::workoutChanged)
            CardioChangeDialogs(cardioViewModel, cardioReady, ::cardioChanged)
            if (selected == SimpleJimTab.Track && state.draftReady && !keyboardVisible) {
                SaveBar(date = state.draftDate, onSaveWorkout = viewModel::saveWorkout, enabled = !state.draftBusy)
            }
        }
    }
}

@Composable
private fun CompactHeader(actions: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val showStamp = maxWidth >= 440.dp * scale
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
            actions()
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
private fun SaveBar(date: LocalDate?, onSaveWorkout: () -> Unit, enabled: Boolean, editing: Boolean = false) {
    val classic = LocalDesign.current == Design.Classic
    Surface(color = if (classic) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Button(
                onClick = onSaveWorkout,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .heightIn(min = if (classic) 0.dp else 52.dp),
                shape = if (classic) RoundedCornerShape(12.dp) else MaterialTheme.shapes.medium,
            ) {
                val label = when {
                    editing -> stringResource(R.string.workout_save_changes)
                    date == null -> "Save Workout"
                    else -> "Save Workout · ${date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}"
                }
                val design = LocalDesign.current
                val standard = MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold)
                val style = if (date != null && !classic) standard else when (design) {
                    Design.Classic -> MaterialTheme.typography.labelLarge
                    Design.Bro -> design.display(25)
                    else -> standard
                }
                Text(label, modifier = Modifier.padding(vertical = 2.dp), style = style)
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
    inputs: WorkoutInputs,
    editor: SavedWorkoutEditor? = null,
    onResetDraft: () -> Unit = {},
    onRetryDraftStorage: () -> Unit = {},
    onRetryHistory: () -> Unit = {},
    onRepeatLastWorkout: () -> Unit = {},
) {
    val classic = LocalDesign.current == Design.Classic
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
        if (state.historyLoadFailed) {
            TextButton(onClick = onRetryHistory) { Text(stringResource(R.string.workout_history_retry)) }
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
        ExerciseList(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            padding = 16.dp,
            verticalArrangement = Arrangement.spacedBy(if (classic) 12.dp else 9.dp),
        ) {
            if (editor != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(if (editor.stale) R.string.workout_conflict else R.string.workout_edit_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (editor.stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (editor.original.incomplete) {
                            Text(stringResource(R.string.workout_edit_incomplete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            } else item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Workout log",
                            style = if (classic) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = when {
                                !state.draftReady && state.draftBusy -> "Loading workout draft…"
                                !state.draftReady -> "Workout draft not loaded."
                                state.draftBusy -> "Updating workout…"
                                state.pendingDraftWrites > 0 -> "Saving draft…"
                                !classic -> {
                                    val exercises = state.draftExercises.count { it.hasInput() }
                                    val sets = state.draftExercises.sumOf { ex -> ex.sets.count { it.toWorkoutSetOrNull() != null } }
                                    if (exercises == 0) "Start with one exercise."
                                    else "$exercises " + (if (exercises == 1) "exercise" else "exercises") +
                                        "  ·  $sets " + (if (sets == 1) "set" else "sets")
                                }
                                state.history.isEmpty() -> "Start with one exercise."
                                else -> "Last session · ${formatSessionDate(state.history.first())}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!classic && state.draftReady && state.canRepeatLastWorkout) {
                        TextButton(
                            onClick = onRepeatLastWorkout,
                            enabled = !state.draftBusy && state.pendingDraftReplacement == null,
                        ) { Text("Repeat last") }
                    }
                }
            }

            if (!state.draftReady) return@ExerciseList

            item {
                WorkoutDateField(
                    date = state.draftDate ?: editor?.original?.localDate,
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
                    onAddPresetExercise = inputs::addPresetExercise,
                )
            }

            if (editor == null && classic && state.canRepeatLastWorkout) {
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
                    onNameChange = { inputs.updateExerciseName(exercise.id, it) },
                    onWeightChange = { setId, weight -> inputs.updateSetWeight(exercise.id, setId, weight) },
                    onRepsChange = { setId, reps -> inputs.updateSetReps(exercise.id, setId, reps) },
                    onAddSet = { inputs.addSet(exercise.id) },
                    onCopyLastSet = { inputs.copyLastSet(exercise.id) },
                    onRemoveLastSet = { inputs.removeLastSet(exercise.id) },
                    onRemoveExercise = { inputs.removeExercise(exercise.id) },
                    onRemoveSet = if (editor != null) { setId -> inputs.removeSet(exercise.id, setId) } else null,
                )
            }

            item {
                OutlinedButton(
                    onClick = inputs::addExercise,
                    shape = if (classic) CircleShape else MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (classic) "Add New Exercise" else "Add exercise")
                }
            }

            item {
                OutlinedTextField(
                    value = state.draftNotes,
                    onValueChange = inputs::updateNotes,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Workout notes (optional)") },
                    maxLines = 4,
                    shape = if (classic) RoundedCornerShape(12.dp) else MaterialTheme.shapes.small,
                )
            }

            if (editor == null) item {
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
        val design = LocalDesign.current
        val classic = design == Design.Classic
        val scroll = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val forward = scroll.canScrollForward
        val c = MaterialTheme.colorScheme
        val filled = design == Design.Rat || design == Design.Kilo
        Box(Modifier.fillMaxWidth()) {
            LazyRow(
                state = scroll,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = if (classic) 0.dp else 48.dp),
            ) {
                items(presets) { preset ->
                    OutlinedButton(
                        enabled = enabled,
                        onClick = { onAddPresetExercise(preset) },
                        shape = if (classic) CircleShape else MaterialTheme.shapes.small,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (filled) c.primaryContainer else Color.Transparent,
                        ),
                        border = when {
                            filled -> null
                            design == Design.Bro -> BorderStroke(1.5.dp, c.onSurface)
                            else -> ButtonDefaults.outlinedButtonBorder
                        },
                        contentPadding = PaddingValues(horizontal = if (classic) 24.dp else 13.dp, vertical = 8.dp),
                    ) {
                        Text(preset)
                    }
                }
            }
            if (!classic && (forward || scroll.canScrollBackward)) {
                IconButton(
                    onClick = {
                        scope.launch {
                            scroll.animateScrollToItem(
                                if (forward) (scroll.firstVisibleItemIndex + 1).coerceAtMost(presets.lastIndex) else 0,
                            )
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd).background(c.background),
                ) {
                    Icon(
                        if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        if (forward) "More quick lifts" else "First quick lifts",
                        modifier = Modifier.padding(start = 8.dp),
                    )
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
    onRemoveSet: ((String) -> Unit)? = null,
    onRemoveExercise: () -> Unit,
) {
    val classic = LocalDesign.current == Design.Classic
    Card(
        modifier = Modifier.fillMaxWidth().logEdge(),
        border = logBorder(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = if (classic) RoundedCornerShape(16.dp) else MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (classic) 12.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val fullNameField = classic || LocalDensity.current.fontScale >= 1.25f ||
                (canRemoveExercise && LocalConfiguration.current.screenWidthDp < 370)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (fullNameField) {
                    Text(
                        text = "Exercise ${index + 1}",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    ExerciseHeading(index, exercise.name, onNameChange, Modifier.weight(1f))
                }
                if (canRemoveExercise) {
                    TextButton(
                        onClick = onRemoveExercise,
                        modifier = Modifier.semantics { contentDescription = "Remove exercise ${index + 1}" },
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (fullNameField) {
                var focused by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = exercise.name,
                    onValueChange = onNameChange,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "Exercise ${index + 1} name" },
                    label = { Text("Name (e.g. Squat)") },
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    singleLine = focused,
                    maxLines = if (focused) 1 else 3,
                )
            }
            if (exercise.nameForSave != exercise.name.trim()) {
                Text("Saves as ${exercise.nameForSave}", style = MaterialTheme.typography.bodySmall)
            }
            if (isLegacyBenchName(exercise.name)) {
                Text("For a Chest score, log Paused Bench Press.", style = MaterialTheme.typography.bodySmall)
            }
            if (measurementHint != null) {
                Text(measurementHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            LogRule(Modifier.padding(top = 4.dp))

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
                        onRemove = if (onRemoveSet != null && exercise.sets.size > 1) {
                            { onRemoveSet(set.id) }
                        } else null,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (classic) Arrangement.spacedBy(4.dp) else Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onAddSet) { Text(if (classic) "Add blank set" else "+ Add set") }
                TextButton(
                    onClick = onCopyLastSet,
                    enabled = exercise.sets.lastOrNull()?.toWorkoutSetOrNull() != null,
                ) { Text("Copy last set") }
                HowToButton(exercise.name)

                if (onRemoveSet == null && exercise.sets.size > 1) {
                    TextButton(onClick = onRemoveLastSet) {
                        Text(if (classic) "Remove last set" else "Remove last", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    onRemove: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) {
            SetFields(exerciseNumber, setNumber, hasNextSet, weight, reps, onWeightChange, onRepsChange)
        }
        if (onRemove != null) IconButton(onClick = onRemove) {
            Icon(Icons.Default.Close, stringResource(R.string.workout_remove_set, exerciseNumber, setNumber))
        }
    }
}

@Composable
private fun SetFields(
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
        val classic = LocalDesign.current == Design.Classic
        val shape = if (classic) RoundedCornerShape(10.dp) else MaterialTheme.shapes.small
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

        if (!classic && !stackFields) {
            SetLine(setNumber, setLabel, weight, reps, hasNextSet, onWeightChange, onRepsChange)
        } else if (stackFields) {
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
    onStrengthHistory: (String?) -> Unit,
    catalog: ExerciseCatalog = ExerciseCatalog(),
    historyStatus: String? = null,
    cardio: CardioState = CardioState(historyReady = true),
    onRetryCardio: (() -> Unit)? = null,
    pendingWorkout: ChartWorkout? = null,
    onWorkoutOpened: () -> Unit = {},
    onChange: ((Long, WorkoutAction) -> Unit)? = null,
    focusWorkoutId: Long? = null,
    undoBar: @Composable () -> Unit = {},
    onCardioChange: ((CardioEntry, WorkoutAction) -> Unit)? = null,
) {
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val savedIndex = if (lastSavedId == null) -1 else history.indexOfFirst { it.id == lastSavedId }
    var calendar by rememberSaveable { mutableStateOf(false) }
    // Keep an open month and day mounted while a committed change reloads cardio.
    // The action handlers remain unavailable until the new history is ready.
    val calendarReady = historyStatus == null && (calendar || cardio.historyReady || cardio.historyUnavailable)
    if ((calendar || pendingWorkout != null) && calendarReady) {
        WorkoutCalendar(
            modifier, history, catalog,
            lastSaved = history.getOrNull(savedIndex),
            cardio = cardio,
            onRetryCardio = onRetryCardio,
            pendingWorkout = pendingWorkout ?: focusWorkoutId?.let { id ->
                history.firstOrNull { it.id == id }?.let { ChartWorkout.Strength(id, it.performedAt, it.localDate) }
            },
            onChange = onChange,
            onCardioChange = onCardioChange,
            undoBar = undoBar,
            onWorkoutOpened = {
                calendar = true
                onWorkoutOpened()
            },
            onChart = onStrengthHistory,
            onBack = { calendar = false },
        )
        return
    }
    if (focusWorkoutId != null) {
        LaunchedEffect(focusWorkoutId) {
            val target = history.indexOfFirst { it.id == focusWorkoutId }
            if (target >= 0) scroll.scrollToItem(target + if (savedIndex < 0) 1 else 2)
            onWorkoutOpened()
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = scroll,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { calendar = true }, modifier = Modifier.weight(1f),
                    enabled = calendarReady,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.DateRange, null, Modifier.padding(end = 6.dp).size(18.dp))
                    Text("Calendar")
                }
                OutlinedButton(
                    onClick = { onStrengthHistory(null) }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text("Strength history")
                }
            }
        }
        if (historyStatus != null) {
            item { Text(historyStatus) }
        } else if (history.isEmpty()) {
            item {
                when {
                    cardio.historyUnavailable -> CardioLoadError(Modifier.fillMaxWidth(), onRetryCardio)
                    !cardio.historyReady -> Text("Loading workouts…")
                    cardio.entries.isNotEmpty() -> Text("Open Calendar to see your saved cardio workouts.")
                    else -> StatusCard(
                        title = "Nothing here yet",
                        body = "Your saved workouts will appear here.",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        aside = "Big lifts. Small paperwork.",
                    )
                }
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
            HistorySessionCard(session, onChart = onStrengthHistory, onChange = onChange)
        }
    }
    undoBar()
}

@Composable
internal fun HistorySessionCard(
    session: WorkoutSession, title: String = formatSessionDate(session), onChart: (String) -> Unit,
    highlighted: Boolean = false,
    onChange: ((Long, WorkoutAction) -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth().logEdge(),
        border = if (highlighted) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else logBorder(),
        shape = if (LocalDesign.current == Design.Classic) RoundedCornerShape(16.dp) else MaterialTheme.shapes.medium,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (highlighted) SelectedWorkoutLabel()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (onChange != null) WorkoutOptions(title) { onChange(session.id, it) }
            }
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExerciseSummaryRow(exercise, Modifier.weight(1f))
                        // History already filters unreadable sets. Charts also require a valid session.
                        if (session.id > 0 && session.performedAt > 0) {
                            ProgressButton(exercise.name) { onChart(exercise.name) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseSummaryRow(exercise: WorkoutExercise, modifier: Modifier) {
    Column(modifier) {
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
        shape = if (LocalDesign.current == Design.Classic) RoundedCornerShape(12.dp) else MaterialTheme.shapes.medium,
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
