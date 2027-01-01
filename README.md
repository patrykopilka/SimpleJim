# SimpleJim

SimpleJim is a simple Android gym log. Enter a lift, weight and reps, copy a set when you repeat it, then save the workout to your history. No account is required.

## Try a test build

[Install SimpleJim Test on Android](docs/install-test-build.md) from the download link on a pull request. Before updating, check that the build number is higher and the database version and schema ID match your installed build. Use invented workouts. The old **Standards Dev** app keeps its own data.

Android Studio's **app** debug configuration runs **SimpleJim Local** on a development device or emulator. It has separate storage and signing from the GitHub build.

Tap the sun icon in the header to open **Appearance**. Choose a [theme](docs/themes.md) and set **Follow system**, **Light** or **Dark** independently. SimpleJim remembers both choices across tabs and restarts. **Kilo** is the default. Select **Original** to keep the previous layout.

**Cardio** logs treadmill, stair machine, outdoor run and outdoor walk sessions. Enter duration as `mm:ss` or `hh:mm:ss`. Select miles or kilometres before entering distance. Stairs use floors and an optional level. **Save cardio** adds the activity to Cardio history. Only saved cardio entries survive process death. Track retains its separate strength draft. In **Cardio history**, tap **Chart** to see personal records and trends for that activity. Open the three-dot menu on the entry or in the calendar to [edit, delete or undo a cardio change](docs/workout-guide.md#edit-delete-and-undo-cardio).

**More → Recently deleted** lets you [restore a deleted workout or cardio entry](docs/workout-guide.md#recently-deleted) for 30 days, even after closing the app.

**More → Backup and restore** lets you [choose a folder, protect files with a password, send a copy or restore](docs/backup.md). SimpleJim checks the file before showing a preview and makes a separate safety copy before replacing data.

**More → Export spreadsheets** saves [three CSV files](docs/spreadsheet-export.md) with separate columns for values and units. Pick a private folder. The files are readable even when backups have a password.

## Strength logging

- **Track:** quick-add common lifts, name custom exercises, log sets in pounds, and optionally add workout notes.
- **Workout date** defaults to today. To [log an earlier workout](docs/workout-guide.md#enter-an-earlier-workout), select or type the day before saving.
- **Copy or repeat:** copy the immediately preceding set if it is complete, or bring the previous workout into a new editable draft.
- **Resume:** edits autosave locally as a draft, including unfinished sets. A draft does not count as a completed workout.
- **Finish:** tap **Save Workout** to add the session to **History**. **Start Fresh** clears only the current draft.
- **Correct a workout.** Open the three-dot menu on a workout in History or the calendar to [edit, delete or undo](docs/workout-guide.md#edit-delete-and-undo-a-workout). Your unfinished Track draft stays separate.
- **History:** open the [workout calendar](docs/workout-guide.md#workout-calendar) to see muscle groups and cardio by day. Tap a date for the saved workouts or **Chart** beside an exercise or cardio activity to see progress. **Strength history** also lets you browse lifts, switch between heaviest weight, most reps and estimated 1RM, and expand **Records by rep count**.

[Exercise charts](docs/strength-history.md#reading-the-chart) open on your latest 12 sessions. Tap any point, including the record star, to open that workout in the calendar. Drag across the chart to compare sessions, choose **Personal record** to inspect your best result or choose **All** for a longer history.

## Strength profile

**Home** works offline in a fresh checkout. Choose **Set up profile** and enter age, sex and bodyweight. Adults can open any of the [six strength groups](docs/strength-history.md#strength-dashboard) to log a lift, inspect a score or compare earlier dates. Under 18, use **View strength history** to follow personal progress.

**Athlete** shows overall strength and running level side by side, with a combined rating for all time and the last 90 days. Choose **Review run** to confirm, exclude or mark an all-out effort. Dated comparisons carry between Home and Athlete. Without an adult profile, Athlete shows running times only.

The [VO₂ max preview](docs/vo2-preview.md) on **Athlete** projects a running level and athlete rating from a watch or lab reading. It also estimates VO₂ max from a qualifying 12-minute outdoor run. The projections leave your records unchanged.

An optional local catalog adds exercise templates and the original table comparisons under **Track → Quick add → Browse**. Keep the private catalog, reference tables and any APK containing them out of Git.

## Get started

New to Android Studio? Follow [First steps in Android Studio](docs/first-steps-in-android-studio.md) to run SimpleJim on an emulator and a phone, then change one word on the Home screen and undo the edit.

Open this repository root in Android Studio Quail 4 or newer with JDK 17, Android SDK Platform 37.1 and Build-Tools 36.0.0. The pinned Gradle wrapper is at the root. The app requires Android 8.0 (API 26) or newer.

```sh
./gradlew :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

The resulting debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Use this locally signed file on a disposable emulator. Never uninstall or clear data to bypass a signing mismatch. See [build and update](docs/build-and-update.md) for the full install and migration checklist. This repository documents source and debug builds, not a Play Store release.

## Documentation

- [Documentation index](docs/README.md)
- [Log a workout and recover a draft](docs/workout-guide.md)
- [Build, install and upgrade](docs/build-and-update.md)
- [Architecture and data](docs/architecture-and-data.md)
- [Testing and migration fixtures](docs/testing.md)
- [Overall plan](docs/architecture.md) and [roadmap](docs/roadmap.md)
- [Rules for AI agents](AGENTS.md) and [prompts](docs/ai-prompts.md)

SimpleJim does not send workouts to a SimpleJim service. Workouts and drafts are stored in local Room/SQLite. Only the release app can offer a checked archive for [encrypted Android cloud backup](docs/android-backup.md).

## Licence

SimpleJim is licensed under the [GNU General Public License version 3 (GPL 3.0)](LICENSE).

The bundled fonts and 3D gym equipment keep their own licences.

| Font | Credit | Licence |
| --- | --- | --- |
| Bangers | The Bangers Project Authors | [SIL Open Font License 1.1](app/src/main/assets/licenses/bangers.txt) |
| Permanent Marker | Font Diner, Inc. | [Apache License 2.0](app/src/main/assets/licenses/permanentmarker.txt) |
| Uncial Antiqua | Brian J. Bonislawsky (Astigmatic) | [SIL Open Font License 1.1](app/src/main/assets/licenses/uncialantiqua.txt) |

SimpleJim adapts 3D models from devteamdrew’s gym3d via Mustafa Cihat Aykaş’s TalkToFit 3D Exercises. The [MIT licence notices for both projects](app/src/main/assets/licenses/gym-machines.txt) cover the following equipment.

- **Benches** for flat, incline and military presses and preacher curls
- **Upper body and general equipment** including the Smith machine, cable tower, lat pulldown, shoulder press and pads for the chest press and row
- **Leg machines** for leg presses, hack squats, leg extensions, and seated and lying leg curls
