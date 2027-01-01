# Test coverage and evidence

## Room 3 → 4 migration checks

**Manual Android 8 gate for storage changes.** GitHub checks Android 16. Before requesting review on any change to storage, run the storage package on a disposable Android 8 (API 26) device or emulator as well. Record the commit, device API, test count and result in the PR. Check that migration, corruption and recovery tests ran without skips. A failed or missing run blocks storage approval. For this migration run the full suites on both Android versions.

Use disposable Android 8 and 16 emulators with invented data only. Keep a separate fixture for in-place updates. The [standard device suite](#run-the-current-debug-suite) starts with an empty editor. For a storage-only run, pass `-e package com.simplejim.tracker.data` to the instrumentation command. The test APK includes the [Room exports](../data/schemas/com.simplejim.tracker.data.WorkoutDatabase/). No personal database, catalog or signing key is needed.

- Verify clean creation and upgrades from 1, 2, 3, 4, 5 and 6 through schema 7. Compare schema objects, readable records, exact legacy values, independent reviews and recovery bytes. Include invalid text bytes in cardio IDs, kinds, units and exercise JSON, binary JSON and an invisible exercise name. Check reordering and reuse of a soft-deleted set position with identical measurements. Reviews must follow only their own set IDs. Reopen twice. Test mismatched or corrupt preferences without touching the real settings files.
- Run `DamagedRecordMigrationTest` on both versions. It flips one bit in each of the three closed test tables. Check that changing only the run ID leaves the index stale and that a collision preserves both rows without transferring reviews. Also test invalid revisions, unreadable workout times, and paired and unpaired JSON escapes. Compare healthy data, warnings and recovery bytes on both opens.
- Repeat simultaneous first opens with independent fixtures. Verify that every open finds one draft slot, foreign keys are enabled on the writer and a separate reader, and an orphan insert fails.
- Prepare a Save just before midnight with no date and with today selected. Advance the test clock and change zone before writing. Replay after a lost result. Both saved times must equal the original tap, both labels must include the time and the session count must stay correct. A separately selected earlier day still displays just the date.
- Stop an upgrade in progress and reopen. Check the version, original rows, session count and links. The SQLite full test caps the fixture’s page count without filling the disk. Check a damaged header, a bad table page, a missing file, a committed row in the write-ahead log, two simultaneous opens and a deliberately orphaned row.
- Compare ratings and score sources at fixed profile, clock and zone. Include partial history, repeated bench, fractional loads, blank draft sets, multibyte text, an escaped NUL, a clock reversal and a date across the international date line.

### Synthetic measurements

The initial in-place rehearsal on each emulator used the same debug package and signing certificate on both sides. After two cold launches, a `102.0625` lb set, a `-1.000` incline and draft revision 17 with weight `102.` and blank reps matched. A separate interrupted conversion of 8,000 workouts on each device returned to version 3, then reopened with 8,000 completed workouts and 16,000 sets. Quick checks returned `ok` and foreign-key checks returned zero rows.

`LargeHistoryMigrationTest` logs to `SimpleJimBenchmark`. It converts 2,500 valid sessions, 50,000 sets, 10,000 reviews, 1,500 cardio rows and 20 damaged sessions, including 2.5 MB values. It fails just before commit, retries and reads the history again after reopening. These are sample debug measurements from the first complete benchmark on each emulator.

| Device | Failed attempt | Retry through history | Reopen through history | Peak process PSS | Peak database and side files | Free space used | Longest main queue wait |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Android 8, 1,536 MiB RAM | 13.21 s | 7.18 s | 0.44 s | 142 MiB | 48.4 MiB | 42.1 MiB | 6 ms |
| Android 16, 2,048 MiB RAM | 3.85 s | 2.06 s | 0.39 s | 183 MiB | 27.3 MiB | 20.9 MiB | 4 ms |

The source was about 6.3 MiB. The roughly 100 ms sampler can miss peaks and filesystem space includes other device activity. Use these as regression baselines on comparable emulators. Investigate a doubling in time or memory, a main-thread wait over 100 ms, or any unexplained change in a stored value. Do not infer a safe free-space minimum or phone launch time from these samples. Keep the [real-history and cleanup gates](work/1.1.md#before-real-history-or-later-features).

## Room 4 → 5 and saved workout changes

Run the full device suite on both Android versions for this storage change. Use the Android 8 gate above. Check all of the following with invented records.

- Compare a fresh database with the exported version 4 upgrade. Include both a database created on version 4 and one with retained version 3 sources. An earlier version that converts directly to 5 must wait for a cold reopen before cleanup.
- Use `RetainedSourcesTest` and `RecoveryCleanupTest` to interrupt both sides of cleanup, change a preserved field, repair the fixture and retry. Check duplicate cardio IDs by physical row, damaged timestamps, draft counters and text, bench eligibility, large fields, newer reviews and later saves. A mismatch must preserve the sources and leave logging usable. Confirm that only matching obsolete files are removed.
- Run `RecoveryHistoryTest` with an invalid converted date, an exercise without a completed set, a note over 4 MiB and binary values in header, exercise and set fields. Each case must keep the other workout, chart point and review visible, restore the draft and allow a new save while editing remains locked. Repair a changed rep count with the app open and retry. Check that History shows the repaired value before editing becomes available, even after an interrupted reload, and the half-typed draft survives.
- Verify that Home and the affected review screens keep unresolved warnings across reopens. Interrupt a dismissal, retry it and compare the original bytes. Dismissing a warning must never change a review.
- Leave a weight of `102.` and blank reps in Track. Edit a different workout. Try Cancel, Back and an invalid save. Correct a set, check the chart and Undo. Move the workout from the calendar, delete the last card and Undo. Check both themes and large text. Confirm the unfinished draft, identities and unaffected reviews survive.
- Try an outdated edit, review and Undo. Interrupt a change or its reversal and check that the change log and workout roll back together. Fail a read after a successful save and confirm that reloading never repeats the write.

**In-place rehearsal for 1.2.** On Android 8 and 16, an isolated debug package on the 1.1 build converted a synthetic version 3 fixture to 4. Updating that package to the 1.2 build and cold opening twice preserved a `102.0625` lb set, a draft at revision 17 with `102.` and blank reps, and a confirmed 5 km run. The checkpoint reached ready, temporary review inputs and old tables were gone, and both database and foreign key checks passed.

## Room 5 → 6 → 7 and saved cardio changes

- Run the full suites on Android 8 and 16. Check fresh creation, skipped versions, interruption and retry, schema equality and retained records. During verification, damage the date, zone, measurements, flags or revision of one converted entry. Healthy entries and logging should remain available. Repair and retry with a failed history read before allowing changes.
- Exercise each activity in Cardio or the calendar. Check exact units, negative incline, blank versus zero, date changes, Cancel, Back, partial entries, last-card deletion, immediate Undo and a failed refresh after commit. Repeat with a draft open. Check light and dark themes and large text.
- Verify review choices before and after date and measurement changes. Reject stale edits, reviews, resets and repeated Undo. Check the recent scoring window, calendar day, chart, original IDs and recovery links. Delay the read after deletion and verify that the selected day stays open.
- Upgrade version 6 with an earlier day, a genuine noon activity, a later measurement edit and an undone date edit. Check an interrupted upgrade and retry. Verify the time in history, the calendar, the delete prompt and run review. Reopen and Undo to check the original precision.
- Abort a run confirmation and retry the read. Undo must still work. A conflicting or committed review must prevent stale Undo. Lose a save result, review the run and retry. Check that one run and its choices remain, and that an edit or deletion prevents acknowledgment.
- Recreate the activity and check that recovery retains both current history models without keeping the destroyed activity.

**In-place rehearsal for 1.3, version 6.** On both emulators, a separate 1.2 debug installation converted invented version 3 records and completed cleanup on reopen. Updating it in place to 1.3 and opening twice preserved the confirmed 5 km run, the exact `102.0625` lb set, unfinished `102.` input, review choices, identifiers and recovery state. The new cardio revision started at zero. Database and foreign key checks passed.

## Exercise chart checks

Use a custom weighted exercise with two sessions and a bodyweight movement logged at 0 lb. Check the **Chart** shortcut, the **Strength history** picker, the selected source set, rep records and both Back paths. Tap and drag the line and step through points with the arrows. Check an earlier record outside the last 12 sessions, equal timestamps, single-session charts and gaps between qualifying estimates. Confirm that sorting the session list leaves the chart in chronological order.

Tap a point or the record star and check the highlighted workout in the calendar. Include two backdated sessions at the same time and a point in another month. Dragging and tapping away from a point should keep the chart open. Use the session arrows and **View in calendar** to open the same workout without aiming at a dot.

For cardio, mix miles and kilometres within one activity. Check the fastest average pace and longest distance separately. Open a saved activity’s chart with another activity’s draft in progress. Back should restore the same fields and list position.

## Strength dashboard checks

Use synthetic workouts on an isolated emulator. Check that Home opens without catalog assets and that adding the optional catalog enables Browse and its original comparisons. Verify profile setup and removal, personal progress under 18, six chart axes, missing groups, set review persistence and the date ranges in both themes.

The scoring tests cover per-workout selection, all-time and recent results, direct and substituted lifts, calibration, unscored groups, local calendar cutoffs, future sessions and first rated days. Check that a 90-day-old set appears in both periods and that an older record remains on the radar when the recent score disappears. Expand a group to verify the sets and dates for both periods.

## Test build checks

Use two [GitHub APKs](install-test-build.md) with matching database versions and schema IDs on a dedicated device. Confirm the blue and gold launcher icon, **SimpleJim Test** name, package `com.simplejim.tracker.preview` and increasing version codes. With the first APK, save an invented strength session and a cardio entry, then leave a partial weight in Track. Install the second APK as an update. Reopen History, Cardio and Track and check the same entries and exact draft text. Keep any real app and local debug build separate.

Run `python3 -B .github/scripts/test_preview.py` for the signing checks. To test the Gradle guard in a disposable copy, add `<uses-permission android:name="android.permission.INTERNET" />` under the root of the main manifest. All three app builds must fail. Repeat with `uses-permission-sdk-23`.

## Android 16 upgrade checks

This example uses two disposable API 36 emulators to keep the test suite separate from the upgrade fixture. Use matching package IDs and signing keys on both sides of an update. The old Standards Dev package cannot update to a different package.

1. On the first emulator, disable backup and restore. Install the previous debug APK, save a strength workout and all four cardio types, then leave a weight such as `102.` unfinished in a new draft. Close and reopen the app.
2. Confirm the new APK has the same package and signing certificate. Install it with `adb -s "$FIXTURE_SERIAL" install -r app-debug.apk` from the APK folder. Reopen History, Cardio and Track. Compare the saved rows and draft, including IDs, units and revision, and confirm the installation identity is unchanged.
3. With gesture navigation enabled, swipe back from each tab, a chart opened directly and through the calendar, the exercise picker, the exercise guide and the profile and date dialogs. Check that the keyboard closes before leaving Track. Check the header and Save Workout button with both gestures and three-button navigation.
4. On the second emulator, install the new app and test APKs and run the [debug suite](#run-the-current-debug-suite). The navigation tests cover the Track controls against system insets and Back from the calendar.

## Earlier ten-group dashboard checks

The strength dashboard build passed 112 JVM tests and 54 instrumentation tests on a dedicated API 34 emulator with synthetic workouts and a local catalog. A separate clean checkout without private assets passed the 112 JVM tests and built both debug APKs. Debug lint reported zero errors and three warnings. The tests use synthetic standards to exercise the comparison UI independently of the private catalog.

## Earlier cardio migration checks

Debug code 8 passed 62 JVM tests on the build host and 19 instrumentation tests on a dedicated API 34 x86_64 emulator. Both APKs assembled. Debug lint reported 0 errors and 15 warnings. These results cover the local preview only.

- Installations with schema 1 and schema 2 each upgraded directly to schema 3. The legacy saved workout survived. The schema 2 workout and incomplete draft survived byte for byte.
- A separate schema 2 installation upgraded to the machine build, then to the outdoor build and the final preview. Both machine records survived. The retained strength draft committed once. Clearing a later draft preserved both histories.
- With backup and restore disabled, the package UID, first install time and private marker matched across each in-place update. Compare all saved rows and draft revisions after cold launches before running the smoke tests. They add synthetic workouts.

The regression tests cover a treadmill retry after a stair save for both a rejected insert and a lost result after commit. They check that a changed measurement receives a new ID and that two intentional saves of the same measurement remain distinct. Other tests edit a legacy draft containing Arabic-Indic reps across database reopens and reject trailing exercise data for Repeat and strength calculations.

## Automatic Android tests

[Android verification](../.github/workflows/android-verification.yml) runs on pull requests to `main` and on manual runs. Changes limited to `docs/`, root Markdown files and `LICENSE` skip the automatic build.

The build runs `:domain:test` for plain Kotlin, `:data:testDebugUnitTest` for storage and `:app:testDebugUnitTest` for app behaviour. The device tests stay together in `app/src/androidTest` so migration, repository and screen tests run against the same build.

The Ubuntu runner installs the Android 16 (API 36) x86_64 image and grants its own user access to hardware acceleration through `/dev/kvm`. The [test script](../.github/scripts/run_device_tests.sh) starts an empty Pixel 6 emulator, checks its name and Android version, installs both debug APKs and runs every Android test. This includes Room migrations, database transactions, workout logging, navigation and exercise graphics. The emulator uses software graphics and is discarded after the run.

Open **Checks → Unit tests, APKs and Android 16 device tests** on the pull request. Look for the test count in the run summary. If a test fails, open the emulator step and search for the failing test name. The raw test report, when available, is also saved as **android-test-logs** for seven days. For startup failures, check SDK installation, KVM access and the emulator warnings in that step.

A crash, timeout, skipped test, empty suite or incomplete result fails verification and prevents the signed download. Run `python3 -B .github/scripts/test_device_tests.py` to test the result checker.

To repeat the full check on Linux with KVM and the Android SDK configured, use a clean checkout and run the following commands. The script reserves port 5582 and stops if an emulator is already using it. It targets only its own emulator.

```sh
sdkmanager "platform-tools" "emulator" "system-images;android-36;default;x86_64"
./gradlew :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
bash .github/scripts/run_device_tests.sh
```

## Run the current debug suite

**Run the full suite with an empty strength draft on a dedicated test package.** The logging smoke test replaces fields and commits the current draft. The suite adds one synthetic workout and four cardio entries. When checking a restored draft, finish the save and reset checks first or run only the database tests with `-e package com.simplejim.tracker.data`.

Use the dedicated emulator after verifying its serial and the app and test package IDs. The following commands build both APKs and exercise an already installed, matching debug pair.

```sh
./gradlew :app:assembleDebug :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug
adb -s "$FIXTURE_SERIAL" shell am instrument -w -r \
  com.simplejim.tracker.local.test/androidx.test.runner.AndroidJUnitRunner
```

## SimpleJim 1.2.0 baseline

At [`2aba66d`](https://github.com/patrykopilka/SimpleJim/commit/2aba66d24fd738041dc76661a9c53d9df8020132), the local command `./gradlew :app:testDebugUnitTest :app:assembleDebug` passed all 31 JVM tests and built the debug app APK. The JVM suite covers set validation and draft handling (10), strength calculations (9), labels (4), charts (5), and stale strength reads (3).

[Android verification](../.github/workflows/android-verification.yml) runs manually or on pull requests targeting `main` that touch the configured app, build, or workflow paths. It installs SDK Platform 37.1 and Build-Tools 36.0.0 on Ubuntu with JDK 17. The unit tests and debug builds can be run locally with the same tasks.

```sh
./gradlew --no-daemon :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The [successful strength history job for PR #9](https://github.com/patrykopilka/SimpleJim/actions/runs/43777919142/job/137141765774) packaged both APKs. That earlier workflow did not run Android tests or publish APKs. Today's [build workflow](build-and-update.md#github-builds) requires the device suite to pass before publishing SimpleJim Test.

## Android checks

The baseline instrumentation APK contains seven tests. The earlier strength-only development build added an eighth test for keyboard navigation and accessibility labels on identical sets. On an isolated API 34 x86_64 emulator, the baseline passed 7/7 Android tests and the development build passed 8/8. The development JVM suite passed 46/46, including legacy drafts, decimal input, partial rows, unreadable history and backdated records across units.

- Three Room migration and transaction tests cover history retention, draft restore, stale writes, reset, and rollback.
- One repository test checks that strength reads use committed sets and preserve the draft.
- Two Compose tests check empty strength history and distinguish observed and estimated loads.
- One Compose smoke test copies and edits a set, checks for one saved session and a cleared draft, then relaunches the Activity and checks History.

Run `./gradlew :app:connectedDebugAndroidTest` only with a disposable emulator or dedicated test phone as the sole connected target. The smoke test writes synthetic data to the app under test. Gradle can remove test packages after a connected run. For upgrade rehearsals run the fixture test APK directly with the serial-scoped command below, keeping the installation intact. Record the target, source revision, and test results separately from APK assembly. For process death, follow the [cold-launch check](android-smoke.md#separate-cold-launch-check). The Activity relaunch stays in the same process.

## Isolated fixture

An earlier tester reported a successful synthetic schema 1 → 2 upgrade on a phone. Repeat the [migration protocol](android-smoke.md#test-the-in-place-history-migration-before-upgrading-personal-data) for each candidate.

1. Use two debug builds with the same dedicated package (for example, `com.simplejim.tracker.migrationfixture`), distinct launcher label, matching signing certificate, and increasing version codes. Keep `com.simplejim.tracker` out of the experiment.
2. Disable backup and restore on the disposable target. Save and cold-reopen a synthetic workout on v1. Record its ID and values, the package UID and first install time, and a unique marker in the fixture's `noBackupFilesDir`.
3. Update to v2 **in place**. Never uninstall or clear storage. Confirm the marker, UID, first install time, and original workout are unchanged.
4. Cold-reopen an incomplete draft, save it exactly once, and verify the draft clears. Reset a new draft and cold-reopen again. Both saved sessions must remain.

After validating the merged app and test manifests and installing the matching fixture test APK, run the tests on the verified emulator. Run them after comparing the upgrade snapshots because the smoke test adds a workout.

```sh
adb -s "$FIXTURE_SERIAL" shell am instrument -w -r \
  com.simplejim.tracker.migrationfixture.test/androidx.test.runner.AndroidJUnitRunner
```

Record source or APK hashes, version codes, device and API level, force-stops, checks performed, and failures. Use synthetic input and keep personal device logs and records out of the report.

## Room 7 → 8 and backup files

Use disposable installations with invented history. Run the full Android 8 and 16 suites, including the following checks.

- `SettingsStorageTest`, `StorageProtectionTest` and `SchemaMigrationTest` cover previous and skipped versions, the private recovery point, interrupted migration, malformed and partial settings, schema equality and reopens.
- `BackupArchiveTest` checks large fields, soft deletions, exact loads, linked recovery bytes, blocked and incomplete drafts, malformed archives with recomputed checksums and the cleanup gate.
- `BackupRepositoryTest` restores on a fresh database, compares reviews, settings and history, and simulates interrupted replacement, stale previews, incorrect passwords, changed files, failed readback, lost grants, retention and retries. It also checks the local handoff of a staged Android file. Switch from a full folder A to B, reopen and return to A. Check that each folder keeps its own ten regular copies and that safety files, replacements and another installation’s copies survive.
- `BackupScreenTest` checks large text, password warnings, blocked controls, Home retry, preview and Cancel. Check both header layouts, rotate during preview and verify a real folder grant survives a cold launch.
- On another emulator, update the signed schema 7 test build in place. Compare the synthetic workout, run, unfinished weight and appearance after opening twice. Use [the file guide](backup.md) to restore into a fresh installation and check the safety file. Verify [system backup rules](android-backup.md) separately. A local file round trip does not exercise a real cloud transport.

## Spreadsheet export

Use only invented data in a disposable installation. Run the full Android 8 and 16 suites.

- `SpreadsheetRowsTest` covers separators, quotes, newlines, Unicode, formula-like names, exact decimal loads, mixed units, date-only entries and absent profile values.
- `SpreadsheetExporterTest` checks recovery and failed settings writes, committed edits and Undo, drafts, partial migrated records, pending backups and a concurrent change during publication.
- `SpreadsheetDocumentsTest` checks repeated exports, reused document IDs, cancellation, interrupted writes, lost access and bad readback. `SpreadsheetExportScreenTest` checks the warning, large text, disabled controls, picker results, retry and restoring the screen while busy.
- Follow the [export guide](spreadsheet-export.md) with a real Android folder picker. Cancel once and export twice into the same parent. Compare both folders. Open each file in a spreadsheet app and check actual numeric cells, including a fractional load, a negative incline, miles and kilometres. Check that the draft stays in Track and the backup folder is unchanged.

## Recently deleted

Use invented data on disposable devices. Run the full Android 8 and 16 suites, including migration, corruption and recovery. Keep upgrade fixtures separate.

- Delete an edited workout with a previously removed set. Reopen without an Undo receipt and restore from More. Check exact loads, original set IDs, dates, zone, reviews, notes and a separate half-typed draft. Repeat for all four cardio types including a date-only entry.
- Use a fixed clock just before, at and after 30 elapsed days. Check a stale confirmation, a second tap, immediate Undo and deletion after a restore. Interrupt a restore and a cleanup. Verify rollback, retry, recovery links, shared exercises, backup generation and unrelated history.
- Restore an archive containing deletions. Verify the deadline, stale preview rejection, valid backups after cleanup and CSV contents before and after individual restores.
- Damage only a hidden workout’s session key or set review. Verify that restoring it fails without consuming Undo, queuing a backup or blocking another workout’s reviews after reopening.
- After a successful restore, make history reads fail repeatedly. Try both Close and Back, reopen Recently deleted and retry the read. Verify that the restore ran only once.
- Update a disposable signed build 68 fixture in place. Dismiss Undo before updating. Verify the entries after relaunch, restore them from More, then check History, Cardio, calendar, scores and Track. Check large text, rotation, light and dark themes, cancellation and empty state.
