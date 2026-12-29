package com.simplejim.tracker.ui

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.simplejim.tracker.DraftExercise
import com.simplejim.tracker.DraftSet
import com.simplejim.tracker.StrengthHistoryState
import com.simplejim.tracker.model.WorkoutExercise
import com.simplejim.tracker.model.WorkoutSession
import com.simplejim.tracker.model.WorkoutSet
import com.simplejim.tracker.ui.theme.SimpleJimTheme

@Preview(name = "Repeated sets · narrow", widthDp = 288, fontScale = 1.5f)
@Composable
private fun RepeatedSetsPreview() {
    PreviewSurface {
        ExerciseEditorCard(
            index = 0,
            exercise = DraftExercise(1, "Bench Press", List(2) { DraftSet("95", "8", id = "sample-$it") }),
            canRemoveExercise = false,
            onNameChange = {},
            onWeightChange = { _, _ -> },
            onRepsChange = { _, _ -> },
            onAddSet = {},
            onCopyLastSet = {},
            onRemoveLastSet = {},
            onRemoveExercise = {},
        )
    }
}

@Preview(name = "Empty history", widthDp = 360, heightDp = 480)
@Composable
private fun EmptyHistoryPreview() {
    PreviewSurface { HistoryScreen(Modifier, emptyList(), lastSavedId = null, onStrengthHistory = {}) }
}

@Preview(name = "Load error", widthDp = 320, heightDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StrengthErrorPreview() {
    PreviewSurface {
        StrengthHistoryScreen(
            modifier = Modifier,
            state = StrengthHistoryState(isOpen = true, failedToLoad = true),
            onSelectExercise = {},
            onRetry = {},
            onBack = {},
        )
    }
}

@Preview(name = "Long history", widthDp = 360, heightDp = 640)
@Composable
private fun LongHistoryPreview() {
    val history = List(100) { index ->
        WorkoutSession(
            id = 100L - index,
            performedAt = 1_750_000_000_000L - index * 86_400_000L,
            notes = "Session ${100 - index}",
            exercises = listOf(WorkoutExercise("Squat", List(5) { WorkoutSet(135.0, 5) })),
        )
    }
    PreviewSurface { HistoryScreen(Modifier, history, lastSavedId = null, onStrengthHistory = {}) }
}

@Composable
private fun PreviewSurface(content: @Composable () -> Unit) {
    SimpleJimTheme {
        Surface(color = MaterialTheme.colorScheme.background, content = content)
    }
}
