package com.simplejim.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.simplejim.tracker.SimpleJimTab
import com.simplejim.tracker.SimpleJimUiState
import com.simplejim.tracker.Vo2Reading
import com.simplejim.tracker.cardio.CardioKind
import com.simplejim.tracker.cardio.CardioViewModel
import com.simplejim.tracker.scoring.AthleteResult
import com.simplejim.tracker.scoring.LOW_CONFIDENCE_BELOW_KM
import com.simplejim.tracker.scoring.Lift
import com.simplejim.tracker.scoring.RUN_DISTANCE_KM
import com.simplejim.tracker.scoring.RunPerformance
import com.simplejim.tracker.scoring.ScoresOnDate
import com.simplejim.tracker.scoring.adultAthlete
import com.simplejim.tracker.scoring.display
import com.simplejim.tracker.scoring.overallReading
import com.simplejim.tracker.scoring.scoreText
import com.simplejim.tracker.standards.LifterProfile
import com.simplejim.tracker.standards.StrengthRange
import com.simplejim.tracker.ui.theme.LogRule
import com.simplejim.tracker.ui.theme.logBorder
import com.simplejim.tracker.ui.theme.logEdge

@Composable
internal fun AthleteScreen(
    reviews: ReviewViewModel,
    modifier: Modifier,
    state: SimpleJimUiState,
    lifter: LifterProfile?,
    vo2Reading: Vo2Reading?,
    onSaveVo2: (Vo2Reading?) -> Unit,
    cardioViewModel: CardioViewModel,
    range: StrengthRange?,
    onRangeChange: (StrengthRange?) -> Unit,
    onNavigate: (SimpleJimTab) -> Unit,
) {
    val runReviews = reviews.snapshot?.runs.orEmpty()
    val cardio = cardioViewModel.state
    LaunchedEffect(cardioViewModel) { cardioViewModel.refresh() }
    val home = if (state.historyReady && reviews.snapshot != null) {
        rememberHomeTimeline(
            state.history, lifter, reviews.confirmations(state.history), state.legacyBenchSessionIds,
            cardio.entries.takeIf { cardio.historyReady }, runReviews,
        )
    } else null
    var reviewingRuns by rememberSaveable { mutableStateOf(false) }
    if (reviewingRuns && home?.running != null) {
        RunReviewDialog(
            runs = home.running.runs,
            onReview = { run, choice ->
                reviews.updateRun(run, choice) { cardioViewModel.reviewChanged(run.entry.id) }
            },
            reviews = reviews,
            onDismiss = { reviewingRuns = false },
            enabled = home.cardio == cardio.entries && home.runReviews == runReviews && reviews.canWrite,
            bestRuns = setOfNotNull(home.athlete?.allTime?.run?.entry?.id, home.athlete?.recent?.run?.entry?.id),
        )
    }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ReviewNotice(reviews, showHistory = true)
        if (home == null) {
            if (state.historyLoadFailed) {
                Text("Could not load saved sets. Open Track to retry.")
                TextButton(onClick = { onNavigate(SimpleJimTab.Track) }) { Text("Open Track") }
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading scores…", Modifier.padding(12.dp))
            }
            return@Column
        }
        AthleteCard(
            modifier = Modifier.widthIn(max = 570.dp).fillMaxWidth(),
            home = home,
            comparison = range.takeUnless { it == StrengthRange.ALL_TIME },
            onRangeChange = onRangeChange,
            adult = lifter != null && lifter.age >= 18,
            loadFailed = cardio.historyUnavailable,
            onRetry = cardioViewModel::refresh,
            onReview = { reviewingRuns = true },
            onLogRun = {
                if (cardio.kind == CardioKind.STAIRS || cardio.kind == CardioKind.OUTDOOR_WALK) {
                    cardioViewModel.select(CardioKind.OUTDOOR_RUN)
                }
                onNavigate(SimpleJimTab.Cardio)
            },
        )
        if (lifter == null) {
            TextButton(onClick = { onNavigate(SimpleJimTab.Home) }) { Text("Set up your profile on Home") }
        }
        val athlete = lifter?.adultAthlete()
        if (athlete != null && home.runReviews == runReviews) {
            Vo2Card(
                Modifier.padding(top = 12.dp).widthIn(max = 570.dp).fillMaxWidth(),
                athlete, home, vo2Reading, onSaveVo2,
            )
        }
    }
}

@Composable
internal fun AthleteCard(
    modifier: Modifier,
    home: HomeTimeline,
    comparison: StrengthRange?,
    onRangeChange: (StrengthRange?) -> Unit,
    adult: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    onReview: () -> Unit,
    onLogRun: () -> Unit,
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val athlete = home.athlete
    val runs = home.running?.runs.orEmpty()
    var help by rememberSaveable { mutableStateOf(false) }
    Surface(modifier.logEdge(), shape = MaterialTheme.shapes.medium, border = logBorder()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
            Row(
                Modifier.padding(vertical = if (adult) 0.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (adult) "Athlete rating" else "Running times",
                    Modifier.weight(1f).semantics { heading() }, style = type.titleLarge,
                )
                if (adult) TextButton(onClick = { help = true }) { Text("Scoring") }
            }
            if (athlete == null) {
                if (loadFailed) {
                    Text("Could not load cardio history.")
                    TextButton(onClick = onRetry) { Text("Retry history") }
                } else Text("Loading runs…", Modifier.padding(bottom = 10.dp))
                return@Column
            }
            if (adult) {
                RatingPeriod("All-time best", athlete.allTime, home.strength.current)
                if (athlete.allTime.overallStrength == null) Note(home.strength.current.nextLift())
                if (athlete.allTime.run == null && runs.none { it.needsConfirmation }) {
                    Note("Log an outdoor or treadmill run from 1 mile to ${RUN_DISTANCE_KM.endInclusive.display()} km.")
                }
                LogRule(Modifier.padding(vertical = 10.dp))
                RatingPeriod("Last 90 days", athlete.recent, home.strength.recent, "No recent score", athlete.allTime.run)
                if (athlete.allTime.overallStrength != null && athlete.recent.overallStrength == null) {
                    Note(home.strength.recent.nextLift())
                }
                if (athlete.allTime.run != null && athlete.recent.run == null) {
                    Note("Log a run in the last 90 days for a recent running score.")
                }
                if (home.strength.first.isNotEmpty() || athlete.allTime.run != null) {
                    LogRule(Modifier.padding(vertical = 10.dp))
                    Text("Compare with an earlier date", Modifier.padding(bottom = 6.dp), style = type.labelLarge)
                    StrengthRangeSelector(comparison, includeAllTime = false, onSelect = onRangeChange)
                    val past = comparison?.let { athlete.past[it] }
                    val date = comparison?.let { home.strength.past[it] }
                    if (past != null && date != null) {
                        LogRule(Modifier.padding(vertical = 10.dp))
                        RatingPeriod("Through ${date.day.display()}", past, date, "No earlier score", athlete.allTime.run)
                    }
                }
                if (runs.any { it.needsConfirmation }) {
                    Text(
                        "Confirm runs with a high age grade before they count.", Modifier.padding(top = 8.dp),
                        style = type.bodyMedium, color = colors.error,
                    )
                }
                if (runs.any { it.checkImprovement }) {
                    Text(
                        "Check the time and distance on a new best. It already counts.", Modifier.padding(top = 8.dp),
                        style = type.bodyMedium, color = colors.tertiary,
                    )
                }
            } else {
                val latest = runs.lastOrNull()
                if (latest == null) Note("Log an outdoor or treadmill run to see your 5K equivalent.")
                else RunSource(latest)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (runs.isNotEmpty()) TextButton(onClick = onReview) { Text("Review run") }
                TextButton(onClick = onLogRun) { Text("Log a run") }
            }
        }
    }
    if (help) ScoringDialog { help = false }
}

@Composable
private fun RatingPeriod(
    label: String,
    result: AthleteResult,
    strength: ScoresOnDate,
    missing: String? = null,
    bestRun: RunPerformance? = null,
) {
    val main = missing == null
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val lift = strength.overallReading()
    val run = result.run
    val rating = result.rating
    val running = run?.rating
    val period = if (rating?.provisional == true) "$label · Provisional" else label
    Text(period, style = type.labelLarge, color = colors.onSurfaceVariant)
    if (rating != null) {
        val prefix = if (run?.atLeast == true) "At least " else ""
        Text(
            "$prefix${rating.score.scoreText()} · ${rating.level.title}",
            style = if (main) type.headlineMedium else type.titleMedium,
            color = colors.secondary,
        )
    } else if (missing != null) {
        Text(missing, style = type.titleSmall)
    }
    if (main || lift != null || running != null) {
        val background = if (main) {
            Modifier.background(colors.surfaceVariant, MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        } else Modifier
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp).then(background),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Component(
                Modifier.weight(1f), "Strength", lift?.value, lift?.rating?.level?.title?.takeIf { main },
                effortUnknown = lift?.sources?.any { it.effortUnknown } == true,
            )
            Component(Modifier.weight(1f), "Running", run?.scoreLabel(), running?.level?.title?.takeIf { main })
        }
    }
    if (run != null) RunSource(run, repeat = run == bestRun)
}

internal fun ScoresOnDate.nextLift(): String {
    val missing = buildList {
        if (Lift.SQUAT !in lifts && Lift.DEADLIFT !in lifts) add("a squat or deadlift")
        if (Lift.BENCH !in lifts && Lift.OVERHEAD_PRESS !in lifts) add("a paused bench or overhead press")
        if (Lift.PULL_UP !in lifts && Lift.ROW !in lifts) add("a pull-up or Pendlay row")
    }
    return when (missing.size) {
        0 -> "Log a direct lift to bring substitutions down to two."
        1 -> "For overall strength, log ${missing.first()}."
        2 -> "For overall strength, log ${missing.joinToString(" and ")}."
        else -> "Log one lift for each region · legs, push and pull."
    }
}

@Composable
private fun Component(modifier: Modifier, name: String, value: String?, level: String?, effortUnknown: Boolean = false) {
    val type = MaterialTheme.typography
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(name, style = type.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "Unscored", style = type.titleMedium)
        if (level != null) Note(level)
        if (effortUnknown) Note("Effort unknown")
    }
}

@Composable
private fun RunSource(run: RunPerformance, repeat: Boolean = false) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text("${run.description()} · ${run.day.display()}", style = MaterialTheme.typography.bodyMedium)
        if (!repeat) Note(run.metrics())
        if (run.ageGrade != null && run.lowConfidence) Note("Low confidence · under ${LOW_CONFIDENCE_BELOW_KM.display()} km")
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ScoringDialog(onDismiss: () -> Unit) {
    val type = MaterialTheme.typography
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Athlete rating") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Running level", style = type.titleMedium)
                Text("A running score of 100 roughly matches a runner of your sex, age and bodyweight who trains regularly. It’s above the general population average.")
                Text("We use the full distance and time to estimate a 5K. The unadjusted age grade compares that time with the standard for your age and sex, without a weight adjustment.")
                Text("Outdoor runs and treadmills count from 1 mile to ${RUN_DISTANCE_KM.endInclusive.display()} km. Uphill incline earns no bonus. Downhill treadmill entries, walks and stairs are excluded.")
                Text("Your fastest 5K equivalent sets your level. A slower run can’t lower it. Choose All-out effort in Review run if you gave it everything. Otherwise the score is a lower bound.")
                Text("Combining the scores", style = type.titleMedium)
                Text("We multiply overall strength by running level and take the square root. Both scores are required. Arms stays separate. Provisional strength or a run under ${LOW_CONFIDENCE_BELOW_KM.display()} km makes the rating provisional.")
                Text("Only running effort controls the At least label. Strength estimates can be high or low, even when you confirm a test.")
                Text("All-time best uses your full history. Last 90 days uses only lifts and runs up to 90 days old. Choose an earlier date on Athlete or Home to compare scores through that day using your current profile.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
