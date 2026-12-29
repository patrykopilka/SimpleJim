# Architecture and data

This page describes the app as it works today. The [architecture plan](architecture.md) describes where it is going.

## How a workout moves through the app

```text
Compose Track / History
       ↕ UI state and user actions
SimpleJimViewModel (editor state, validation, ordered persistence)
       ↕
WorkoutRepository (Room transactions)
       ↕
WorkoutDao → simple_jim.db (SQLite in the app sandbox)
```

## Where the code lives

Open each module under `src/main/java/com/simplejim/tracker/`. The screen code uses both other modules. Storage depends on the workout model in `:domain`. The domain module can run on a plain JVM with no Android or database dependencies.

| Module | Main files and responsibilities |
| --- | --- |
| [`:domain`](../domain/src/main/java/com/simplejim/tracker/) | `model/WorkoutModels.kt`, `DraftSet.kt`, `WorkoutDraft.kt` and `WorkoutDate.kt` hold completed workouts, typed drafts, input validation and date rules. |
| `:domain` | `cardio/` holds activity records, unit conversions and input rules. `strength/`, `scoring/` and `standards/` calculate history, scores and comparisons. |
| [`:data`](../data/src/main/java/com/simplejim/tracker/) | `data/WorkoutDatabase.kt`, `data/WorkoutDao.kt` and `data/WorkoutRepository.kt` own Room, migrations, draft revisions and transactions. `data/CardioDao.kt` gives callers plain cardio records. |
| `:data` | `WorkoutDraftJson.kt`, `data/WorkoutJson.kt` and `strength/LegacyStrengthSets.kt` handle draft and workout formats. This module also reads the optional catalog and saves settings and reviews. |
| [`:app`](../app/src/main/java/com/simplejim/tracker/) | `MainActivity.kt`, `ui/`, `motion/`, `SimpleJimViewModel.kt` and `cardio/CardioViewModel.kt` handle screens, navigation, exercise guides, editor state and the order of saves. |

The app uses plain models for workouts, drafts and cardio. Integration tests in `app/src/androidTest` also open Room directly to check migrations and the original stored rows.

## Data model

| Table | What is stored |
| --- | --- |
| `workout_sessions` | Completed session ID, performed time in epoch milliseconds, notes, and JSON containing the named exercises and numeric weights/reps. The numeric weight in the current UI is pounds. |
| `workout_draft` | One lazily created row with ID 1, monotonic revision and nullable versioned JSON. The JSON retains exercise and set IDs, draft input, notes and incomplete sets. Legacy sets get deterministic IDs on read. The next edit persists those IDs. Copies get new IDs. A null payload means no saved draft. |
| `cardio_entries` | One row per saved activity, with a unique ID, timestamp, type, duration and activity-specific measurements in the entered units. |

Strength history, strength drafts and cardio history use separate tables. Derived metrics never rewrite saved observations. Cardio inputs stay in memory until saved.

The [strength dashboard](strength-history.md#strength-dashboard) computes ratings in memory using completed sessions, the current profile and set reviews. App-private preferences store the profile and comparison settings. Removing the profile hides scores and clears the profile fields. Appearance settings and set reviews remain separate.

`data/SetReviewStore.kt` stores explicit technique and effort choices in the private `set_reviews` preferences. The key includes the session ID and timestamp, exercise and set positions, name, weight and reps. A review applies only when the source still matches. **Reset** removes that review. These choices leave the saved workout and Room schema unchanged.

On the first successful history load after exercise cleanup, `LegacyBenchSessions.kt` saves the existing Bench Press session IDs in app-private `bench_rollout` preferences before enabling workout entry. An empty set also counts as a completed snapshot. Using session IDs keeps later entries separate even if their workout dates are earlier. This assumes a pause for scoring only. It never infers a test to failure.

New draft names use an optional `applyNameMerges` flag in the existing draft JSON. Missing flags preserve earlier names through restore and set edits. Only a name edit or new entry enables the current naming rules. Completed workout JSON is unchanged.

If a session contains unreadable exercise data, History keeps its date, notes and any readable sets, and displays a warning. A missing weight is distinct from a logged zero. The app blocks Repeat for an incomplete or empty latest session and never stores the partial display as a replacement.

## Database migration 1 → 2

The first migration creates `workout_draft`. It neither drops nor alters `workout_sessions`, and there is no destructive migration fallback. Existing history becomes readable under the same session schema. A v1 build did not persist a draft: a transient pre-upgrade editor was never in the database and cannot be reconstructed.

The following invariants are part of the storage design:

1. No editor writes before initial restore resolves. A malformed or unsupported draft is not replaced on load; the app offers retry and an explicit reset option.
2. Draft updates are ordered in the ViewModel, and every write checks the expected SQLite row revision. A stale write cannot resurrect an already-cleared draft. A conflict or storage failure is surfaced rather than silently overriding a newer row.
3. Explicit Save inserts a session and clears the corresponding draft in one Room transaction. If either part fails, the transaction rolls back; existing history is not replaced. The UI confirms the workout only after commit.
4. Reset or Repeat requires confirmation when a draft contains a name, set input or notes. Reset clears only the draft and advances its revision. It does not delete or recalculate saved sessions.
5. Committed writes survive restart. The most recent uncommitted input can still be lost if the process is killed; autosave progress is not a completed-workout confirmation.

Before treating an upgrade as supported, [exercise a separate synthetic fixture](android-smoke.md). Never treat an uninstall or downgrade as a migration recovery step. There is no v2→v1 migration, and a v1 build cannot open the upgraded database.

## Cardio preview migration 2 → 3

The additive migration creates `cardio_entries`. It leaves both strength tables intact. The outdoor changes reuse the same schema. Each activity keeps its own ID, timestamp, kind and duration in seconds. Distance, incline, floors and level use integer thousandths. The distance unit is stored separately. Pace and floors per minute are derived for display. The app skips calculating metrics for unreadable rows and keeps the original records. A machine-only build cannot display outdoor entries.

## Data and privacy

The app requires no account and has no app backend, sync, telemetry, or declared `INTERNET` permission. Workout history and drafts live in the app’s private SQLite database. The app relies on Android’s application sandbox; it does not add independent database encryption or a workout export function.

The SimpleJim Test and SimpleJim Local manifests disable backup. The release manifest retains its existing Android backup setting. Depending on device settings and Android implementation, system backup or device transfer can include app data. This is distinct from SimpleJim running its own cloud service. Clearing app storage or uninstalling can remove local logs, and recovery through the platform is not guaranteed.

Fixtures use a different application package and store only the synthetic workout data created in them. Do not execute automated smoke tests against personal history.
