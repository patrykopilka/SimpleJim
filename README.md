# SimpleJim

SimpleJim is a simple Android gym log. Enter a lift, weight and reps, copy a set when you repeat it, then save the workout to your history. No account is required.

## Local cardio preview

Use the **app** debug configuration on a disposable emulator. The launcher label is **SimpleJim Cardio Dev** and the debug package is `com.simplejim.tracker.cardioqa`. This branch uses Room database schema 3. Keep it separate from your personal installation. Release approval is pending.

**Cardio** logs treadmill, stair machine, outdoor run and outdoor walk sessions. Enter duration as `mm:ss` or `hh:mm:ss`. Select miles or kilometres before entering distance. Stairs use floors and an optional level. **Save cardio** adds the activity to Cardio history. Only saved cardio entries survive process death. Track retains its separate strength draft.

## Strength logging

- **Track:** quick-add common lifts, name custom exercises, log sets in pounds, and optionally add workout notes.
- **Copy or repeat:** copy the immediately preceding set if it is complete, or bring the previous workout into a new editable draft.
- **Resume:** edits autosave locally as a draft, including unfinished sets. A draft does not count as a completed workout.
- **Finish:** tap **Save Workout** to add the session to **History**. **Start Fresh** clears only the current draft.
- **History:** review completed sessions and their exercise/set breakdown. Open **Strength history** for per-exercise observed loads, logged singles and a provisional estimated 1RM trend. There is no aggregate training-volume calculation yet.

Strength history includes a read-only chart for up to 12 completed sessions per exercise. Manual cardio is available in this preview only. Rep-specific PRs, bodyweight ratios and benchmarks remain planned. See the [roadmap](docs/roadmap.md).

## Get started

Open this repository root in Android Studio with JDK 17 and Android SDK 34. The pinned Gradle wrapper is at the root. The app requires Android 8.0 (API 26) or newer.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The resulting debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Use only the isolated test package. Never uninstall or clear data to bypass a signing mismatch. See [build and update](docs/build-and-update.md) for the full install and migration checklist. This repository documents source and debug builds, not a Play Store release.

## Documentation

- [Documentation index](docs/README.md)
- [Log a workout and recover a draft](docs/workout-guide.md)
- [Build, install and upgrade](docs/build-and-update.md)
- [Architecture and data](docs/architecture-and-data.md)
- [Testing and migration fixtures](docs/testing.md)
- [Roadmap](docs/roadmap.md)

SimpleJim does not send workouts to a SimpleJim service. Workouts and drafts are stored in local Room/SQLite. Android's own backup or device transfer may apply depending on device settings; see [data and privacy](docs/architecture-and-data.md#data-and-privacy).
