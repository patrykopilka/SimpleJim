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
WorkoutDatabase → simple_jim.db (SQLite in the app sandbox)
```

## Where the code lives

Open each module under `src/main/java/com/simplejim/tracker/`. The screen code uses both other modules. Storage depends on the workout model in `:domain`. The domain module can run on a plain JVM with no Android or database dependencies.

| Module | Main files and responsibilities |
| --- | --- |
| [`:domain`](../domain/src/main/java/com/simplejim/tracker/) | `model/WorkoutModels.kt`, `DraftSet.kt`, `WorkoutDraft.kt` and `WorkoutDate.kt` hold completed workouts, typed drafts, input validation and date rules. |
| `:domain` | `cardio/` holds activity records, unit conversions and input rules. `strength/`, `scoring/` and `standards/` calculate history, scores and comparisons. |
| [`:data`](../data/src/main/java/com/simplejim/tracker/) | `data/WorkoutDatabase.kt`, `data/UpgradeToFour.kt` and `data/WorkoutRepository.kt` own Room, migrations, draft revisions and transactions. `data/CardioDao.kt` gives callers plain cardio records. |
| `:data` | `WorkoutDraftJson.kt`, `data/WorkoutJson.kt` and `data/LegacyReviews.kt` read older formats during conversion. This module also reads the optional catalog and saves settings and reviews. |
| [`:app`](../app/src/main/java/com/simplejim/tracker/) | `MainActivity.kt`, `ui/`, `motion/`, `SimpleJimViewModel.kt` and `cardio/CardioViewModel.kt` handle screens, navigation, exercise guides, editor state and the order of saves. |

The app uses plain models for workouts, drafts and cardio. Integration tests in `app/src/androidTest` also open Room directly to check migrations and the original stored rows.

## Data model

[Room version 8](../data/schemas/com.simplejim.tracker.data.WorkoutDatabase/8.json) adds portable settings and local backup progress. [Version 7](../data/schemas/com.simplejim.tracker.data.WorkoutDatabase/7.json) records whether a cardio time is known. [Version 6](../data/schemas/com.simplejim.tracker.data.WorkoutDatabase/6.json) adds cardio revisions to the nine tables in [version 5](../data/schemas/com.simplejim.tracker.data.WorkoutDatabase/5.json). Each has a permanent UUID and creation, update and optional deletion times.

| Table | What is stored |
| --- | --- |
| `exercise` | One definition per strength history key. Whitespace and case variants share a key. A catalog match is optional. |
| `exercise_alias` | A normalized name linked to an exercise. It never changes a recorded label. |
| `workout` | Completed workouts and exactly one editor slot. A retired draft can hold a recovery reference. History reads only live completed rows. |
| `workout_exercise` | A name as recorded, its position and any historical bench eligibility. Draft exercises can have blank names. |
| `set_entry` | Ordered sets with a raw draft input or completed load and reps. Each completed set owns its technique and effort choices. |
| `cardio_entry` | Original activity key, time, whether it was measured, day, zone, measurements in entered units and independent run review flags. A revision covers changes and reviews. Unsaved cardio stays in memory. |
| `legacy_unreadable` | Linked or unlinked recovery bytes, split into parts up to 512 KiB. Also holds temporary copies of the three review inputs, separate from warnings. |
| `change_log` | Versioned JSON for the previous workout and its exercises and sets, or the previous cardio entry. Includes reviews, record type, permanent ID and change time. |
| `recovery_state` | One local checkpoint for verification and pending file removal. |
| `app_settings` | A single portable row for profile and comparison choices, VO₂ reading and appearance. |
| `backup_state` | A local counter for committed changes and the last generation successfully copied. |

Pressing **Save** captures an instant and zone once. For today or no selected day, that instant is both the save time and performance time. A retry of unchanged input reuses it. Only an earlier selected day changes the performance time. A separate unique numeric key orders ties even if the clock moves backward. Dates stay on the recorded day during travel. Scores still wait for the actual instant. Existing observations lacked a zone, so the upgrade freezes the day visible on that device and marks the zone as inferred.

Loads use integer thousandths of pounds when that round-trips exactly. Other valid legacy numbers retain the decimal text needed to recover the same Double bits. Missing weight and logged zero stay distinct. Incomplete workouts keep readable sets in exercise history, but cannot be repeated or scored. Incomplete cardio stays visible when its header can be read and contributes no chart or score.

The editor token includes its UUID, state and revision. Writes are ordered and checked in a single transaction. Raw input such as `102.` and blank reps survives closing the app once the edit commits. Saving promotes the same UUID, keeps entered set IDs, removes blank placeholders and creates a new empty slot with the next revision. A blocked draft requires recovery or explicit reset. An ordinary discard removes draft rows only. Resetting a damaged draft retires its row without breaking the recovery link.

`ReviewStore` attaches a choice to the saved set ID after checking its session and eligibility. The review screen also supplies the lift, set measurements, movement, time and prior choice for a comparison inside the write transaction. Scoring receives positions rebuilt from the current display. Repeat starts with fresh IDs and no inherited reviews or bench exception. The profile and appearance settings share the history transaction boundary for restore.

## Saved workout changes

History and the calendar open an in-memory copy with its own Track inputs. Closing it leaves both the saved workout and the autosaved editor slot alone. Only an explicit save writes the copy.

`WorkoutChanges.kt` checks recovery and the current workout revision inside the transaction. `WorkoutVersions.kt` records the prior version before the edit or soft deletion. Unchanged rows keep their UUIDs, recorded names, exact loads and reviews. New sets get fresh IDs. Changing a lift, weight or reps clears the affected reviews. Only original sets in an eligible legacy occurrence retain the bench exception. Date changes use the recorded zone. Other changes preserve the time and day.

Delete marks the workout with `deleted_at` and keeps its children and recovery links. Edits mark removed rows the same way. Undo checks the receipt, snapshot and revision, restores the previous live rows and consumes the receipt in one transaction. A review, reset, later edit or Undo advances the revision. The current screen offers one immediate Undo.

## Recently deleted

Room stays at version 8 and the archive at format 1. The [30-day list](workout-guide.md#recently-deleted) reads deleted completed workouts and cardio entries. It uses the deletion instant, independent of the activity day, travel and calendar changes. At exactly 30 elapsed days the entry is no longer eligible. The phone clock is the time source.

After recovery, `RecentlyDeleted` rechecks the deadline, permanent ID, revision and deletion time inside the write transaction. It unhides only the parent, advances its revision and reads the restored data through the normal history reader before committing. The last saved sets, review flags and recovery links remain on their original rows. Prior edits stay applied. A stale Undo cannot replay the deletion. The transaction also queues a backup.

Workout restoration also checks the stored session key and the review flags on the sets returning to history. An unreadable key or invalid review rolls back the restore, leaving the deletion, Undo and backup generation intact. After a successful write, the review model owns the history refresh. Closing the list leaves a pending refresh in place. Retrying reads history without repeating the restore.

On a safe foreground opening, `DeletedActivityCleanup` checks for a matching deletion record and revision. Cleanup removes the expired activity, its dependent sets and workout exercises, and its change history together. It preserves shared exercise definitions, drafts, records linked to recovery originals and entries with insufficient evidence. A failed cleanup rolls back and can retry on a later opening. Expiry does not guarantee physical erasure or remove independent backup files.

## Upgrade from version 3

Startup opens storage off the UI thread before enabling writers. The Android open helper enables foreign keys for the whole connection pool before creation or migration, including readers opened later. Room runs the conversion in one transaction. It reads version 3 exercise JSON once per workout, matches set choices using original positions and values, and preserves the original cardio keys. Only this upgrade imports choices from `set_reviews`, `run_reviews` and `bench_rollout`. A committed backup file takes precedence after an interrupted preference write. A present empty bench list grants no exceptions. Unreadable input never grants one. An absent list captures matching old occurrences before any new save.

On failure the app keeps the source and offers a retry for recoverable errors. A corruption callback blocks further use and never requests deletion. A marker outside system backup and SQLite side files help detect a missing or truncated database. An older install with no marker or side files can be indistinguishable from a first launch. Preferences alone cannot prove that a database was previously present. Never uninstall, clear storage or downgrade to recover a database.

**Interrupted first launch.** On a clean start with an empty file and no other evidence, initialization proceeds. If the main file is empty or missing but a journal, WAL or shared-memory file is nonempty, startup stops and leaves the files together. This applies even without a successful-open marker. An older install or partial restore can also lack that marker. Automatically opening SQLite could discard the remaining journal before the app can determine what happened. We accept that a first launch interrupted at precisely this point may stay blocked. A future recovery flow needs to preserve and inspect the files separately before offering a way forward.

**Damaged individual fields.** The migration checks SQLite storage types and verifies that text converts back to identical bytes. It checks decoded JSON strings for unpaired UTF-16 surrogates too. A valid emoji pair survives. Unexpected differences in readable values, failed recovery writes and SQLite corruption errors still stop the transaction.

- **Workouts.** An unusable exercise name leaves valid neighboring exercises intact. Binary or malformed exercise JSON keeps its workout header and exact source bytes. A damaged note leaves valid sets readable. Without an integer `performed_at`, the workout has no reliable time. Its time, notes and exercises are saved separately for recovery under the original session key. It stays out of history, reviews and scores.
- **Drafts.** An unreadable payload stays blocked even on retry. A readable draft with a negative, non-integer or exhausted revision gets a new slot UUID at revision zero. The old counter is preserved under `workout_draft_revision` and a warning is shown. This exception applies only during import. A missing slot or overflow in the live editor still fails safely.
- **Cardio.** Import and verification both read the original table rows. A changed ID can leave a stale copy in the old SQLite index even when `quick_check` passes. Keep a unique, readable table ID and preserve any unmatched review without applying it. When two rows claim the same ID, preserve each by its own `rowid` for recovery and leave both out of history. An unreadable ID or kind also goes to recovery only. A damaged distance unit leaves a visible incomplete activity.

During recovery, upgraded installs temporarily retain `workout_sessions`, `workout_draft` and `cardio_entries`. No normal screen reads or updates them. Oversized notes and unreadable details have separate recovery paths. Readable fields up to 4 MiB can be assembled from bounded byte slices. A larger legacy note leaves the sets usable. A larger draft is protected and blocked. The six review XML files, including interrupted-write backups, have a combined 8 MiB read budget. Exceeding it stops conversion and preserves the originals. Cardio text fields over 64 KiB go to recovery with the source record. Warnings read only metadata. Recovery does not guarantee repair.

## Upgrade from version 4

The migration adds the two tables without dropping originals. Fresh installations and version 4 installations with no legacy sources start ready. After conversion from version 3, verification waits for a new database instance on a cold reopen. The [1.1 recovery requirements](work/1.1.md#before-real-history-or-later-features) apply even when skipping versions.

1. **Verify.** Compare immutable imported facts, original keys, positions, bench eligibility and preserved bytes. Read the old cardio table directly, including duplicate IDs by row. Check links and open the current draft without rewriting it. Keep newer draft changes, reviews, resets and new records. A mismatch rolls back cleanup and leaves a warning and retry on Home. Healthy logging remains available. Database corruption still blocks access.
2. **Remove redundant copies.** In the same transaction, remove the three old tables, temporary `recovery_review_inputs` and resolved draft-only recovery children before any unreferenced retired parents. Keep unresolved originals and their links. Record fingerprints for obsolete review files. After commit, remove only matching old preference files and their interrupted-write copies. A retry resumes this step safely. There is no startup vacuum or promise of physical erasure.
3. **Ready.** Allow saved changes only after both steps succeed. If the app displayed unverified history, reload it before enabling Edit and Delete. A failed reload keeps both actions locked until the read succeeds. Dismissing a set, run or bench warning marks just that issue resolved and retains its bytes. It never changes a choice or bypasses the check.

While verification is pending, history checks field types and sizes before asking Android to read them. A converted workout with an unreadable header, note, exercise or set stays out of history and charts. An unreadable session key cannot hide reviews for other workouts or displace the highest numeric key for new saves. The originals remain available for repair. Healthy workouts and legitimate empty or partially readable imports keep their usual behavior.

Reads after verification and checks of a newly saved workout remain strict. A failed history read has its own retry in Track, independent of draft restore. Reloading history preserves the live draft and its revision.

**Backup boundary.** Both directions check recovery inside the transaction. Temporary preference snapshots and the local checkpoint stay out of user backups. Retained recovery bytes, including resolved parts, require encryption. Keep independent recovery points before upgrading real history. These rehearsals use invented records only.

## Upgrade from version 5

The only schema change adds a non-null integer revision to `cardio_entry`, starting at zero for existing records. It leaves the original keys, IDs, recovery checkpoint and links in place. During verification the list can omit an unreadable converted row while the original is retained. Invalid revisions and run flags block cleanup. Single-entry reads and all reads after verification stay strict. Reload both types of history before offering saved changes after a repair.

Cardio history and the calendar use the same copy of the selected entry in memory. Each live form keeps its own input and retry ID. Edits preserve the activity type, permanent row ID, public entry key, source, notes, zone and creation time. Date changes follow the workout date rules in that zone. Performance changes clear effort and confirmation and keep explicit exclusions. A date change alone cannot make an incomplete activity count.

`CardioChanges.kt` and `ChangeLog.kt` store the previous values and apply the edit or mark the row deleted in one transaction. Undo restores the previous measurements and choices, advances the revision and consumes the receipt. Reviews check the observed entry and choices, then advance the same revision, even on Reset. Failed refreshes retry the read without repeating the change.

A failed review refreshes history but keeps Undo if the saved revision is unchanged. A committed review invalidates the earlier Undo even if the refresh fails. If saving a new run succeeded but the app missed the result, retrying the same form accepts the existing record when all original fields match. A later review may advance its revision. The retry leaves the review in place and rejects changed or missing records.

## Upgrade from version 6

Build 62 used version 6. Version 7 adds `cardio_entry.has_time`. Original entries have a recorded time, even when the time is exactly noon. For changes made in version 6 the upgrade checks the latest date change still in effect, ordered by revision. Moving an activity to the day of the edit used the exact save time. An earlier date used local noon for ordering only. With no readable evidence of a date change the upgrade preserves the recorded time. It leaves existing timestamps, reviews and change history intact.

Changing only measurements preserves this flag. Undo restores it with the original values. History, calendar entries, delete prompts and run reviews only display a time when it is known. After rotation the recovery callback holds the two history models without retaining the old screen.

## Database migration 1 → 2

The first migration creates `workout_draft`. It neither drops nor alters `workout_sessions`, and there is no destructive migration fallback. Existing history becomes readable under the same session schema. A v1 build did not persist a draft: a transient pre-upgrade editor was never in the database and cannot be reconstructed.

The following invariants are part of the storage design:

1. No editor writes before initial restore resolves. A malformed or unsupported draft is not replaced on load; the app offers retry and an explicit reset option.
2. Draft updates are ordered in the ViewModel, and every write checks the expected SQLite row revision. A stale write cannot resurrect an already-cleared draft. A conflict or storage failure is surfaced rather than silently overriding a newer row.
3. Explicit Save promotes the draft and creates a fresh slot in one Room transaction. If either part fails, the transaction rolls back; existing history is not replaced. The UI confirms the workout only after commit.
4. Reset or Repeat requires confirmation when a draft contains a name, set input or notes. Reset clears only the draft and advances its revision. It does not delete or recalculate saved sessions.
5. Committed writes survive restart. The most recent uncommitted input can still be lost if the process is killed; autosave progress is not a completed-workout confirmation.

Before treating an upgrade as supported, [exercise a separate synthetic fixture](android-smoke.md). Never treat an uninstall or downgrade as a migration recovery step. There is no v2→v1 migration, and a v1 build cannot open the upgraded database.

## Cardio preview migration 2 → 3

The additive migration creates `cardio_entries`. It leaves both strength tables intact. The outdoor changes reuse the same schema. Each activity keeps its own ID, timestamp, kind and duration in seconds. Distance, incline, floors and level use integer thousandths. The distance unit is stored separately. Pace and floors per minute are derived for display. The app skips calculating metrics for unreadable rows and keeps the original records. A machine-only build cannot display outdoor entries.

## Upgrade from version 7

Before the first production open of an older database, the app copies the closed database, any WAL and rollback journal and the relevant legacy preference files to private storage outside Android backup. It opens the copy for SQLite checks and verifies the version before allowing migration. Incomplete staging can be retried. The published recovery point stays private. It is for upgrade recovery and cannot be selected in the file picker.

Version 8 reads the committed comparison and appearance XML during migration. A pending Android preference backup takes precedence. Unreadable files stop the upgrade. Missing choices keep their defaults and valid siblings of a partial profile are preserved. Existing history, reviews, draft, recovery state and change records stay in place. The old preferences never override newly restored settings. There is no downgrade migration.

## Spreadsheet export

[Export spreadsheets](spreadsheet-export.md) uses the existing version 8 database. The exporter drains pending settings writes outside Room, checks recovery inside a single transaction and reads the live completed sessions, saved cardio and current weight fields. It releases the transaction before formatting CSV files in private cache. Export never copies the archive tables wholesale, acknowledges a pending backup or retains the picker grant.

The writer creates a new dated folder, checks document identities and reads all three completed files back to compare lengths and checksums. On failure it attempts to remove its partial files. Folder access can disappear mid-write. The app clears its private staging directory after the attempt and before the next export.

## Backup format and restore

Format 1 is independent of Room versions. The ZIP holds a manifest and nine UTF-8 JSON Lines tables in a fixed parent-first order. It includes soft deletions, change snapshots, exact integer keys, original draft strings and recovery links. The manifest records format, app version, creation time, protection, row counts and SHA-256 digests. A ZIP comment checks the preceding bytes. Checksums catch damage. Only password protection authenticates a file. Archive size is bounded at 128 MiB before the envelope, with 256 MiB inflated and 24 Mi characters per row. Oversized data fails explicitly.

Optional encryption uses PBKDF2-HMAC-SHA256 with 600,000 iterations and a fresh 16-byte salt. The SJLOCK01 header also includes an 8-byte random nonce prefix and an 8-byte big-endian ZIP length. Each 64 KiB chunk uses AES-256-GCM, the prefix plus a 4-byte big-endian chunk index as nonce, the header as associated data and a 16-byte tag. The phone keeps a Keystore-wrapped secret outside backups. The password itself opens a protected file on a different phone.

The generation counter advances in the transaction that saves a finished entry, edit, deletion, Undo, single-entry restore, expiry cleanup, review or settings change. Room notifications and initial open drive copies while the app runs. Draft typing alone never schedules one. Failed or interrupted writes leave the generation pending. Folder output uses a unique suffix after the local minute to avoid collisions. The writer reopens each file and compares its digest before acknowledging it or retiring older copies. Only tracked documents that still match their receipts are eligible for removal. A removal failure remains visible for retry.

Restore stages the selected bytes privately. It validates the archive by restoring into a scratch database, then previews the counts beside the live data. Confirmation requires a successful independent safety copy, a matching generation and draft revision, completed recovery and flushed settings. Replacement uses one transaction followed by a fresh activity so old editors and Undo handles cannot survive. [See the full workflow](backup.md).

## Data and privacy

The app requires no account and has no app backend, sync, telemetry or declared `INTERNET` permission. Android’s application sandbox protects local Room data. The optional file password protects the portable archive only. The chosen folder and any app receiving a shared copy may have their own storage policies.

SimpleJim Test and SimpleJim Local disable system backup. The release app limits [Android cloud backup](android-backup.md) to one checked archive on an encrypted transport. Device transfer is excluded. Clearing app storage or uninstalling can remove local logs and the remembered password. Keep a separate copy and password.

Fixtures use a different application package and store only the synthetic workout data created in them. Do not execute automated smoke tests against personal history.
