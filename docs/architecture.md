# SimpleJim architecture

This is the plan SimpleJim is being built toward. It records what the owner decided and gives builders enough detail to work without guessing. [Architecture and data](architecture-and-data.md) describes the code as it is today. The [roadmap](roadmap.md) says what to build next.

Each statement is one of three kinds:

- **Plain text** was decided by the owner. Change it only with their agreement.
- **Builder's call** marks a technical choice made while writing this plan. Change it in a pull request that explains why.
- **Open** marks something that needs research or a check first. The roadmap item that settles it is named.

## 1. Purpose and promises

SimpleJim is a free Android app for lifting and running. It logs workouts, shows progress, and says honestly how strong and fit you are and what holds you back. It is built for its owner first, then friends, then everyone.

It exists because other gym apps force cloud logins, take people's data, show ads and lock features behind payment. These promises follow from that:

| Promise | What it means in the code |
| --- | --- |
| Your data stays yours | The app has no internet permission. An automatic check fails the build if one appears. |
| No required account | Every feature works without signing in. An optional account may come much later. |
| No ads, every feature free | Donations or another unobtrusive option may come later and never unlock a feature. |
| No made-up precision | Estimates are labelled, predictions are ranges, and missing data reads "not enough data", and early predictions are marked as not calibrated. |
| No lock-in | Full backup and plain spreadsheet export are always available. |
| No social feed, streaks or guilt | Celebrations are optional. The app never nags. |

If internet access or data collection is ever added, it stays off until a person turns it on, shows exactly what it sends, and leaves every feature working without it.

**Success after one year:** the owner logs every workout here, trusts the scores, charts and predictions, and a group of users is satisfied with the app.

**Not planned:** a social feed, our own GPS tracker, a watch app in the first year, body measurements or photos, a female version of the 3D figure.

## 2. Platform and technology

- Android only until version 1.0 is right. iPhone is considered after that.
- Native Kotlin with Jetpack Compose and Room. Android 8 (API 26) and newer.
- Improve the existing app. The scoring and 3D exercise code stays. Storage is reworked first, then the screens.
- The app targets Android 16 (API 36). The [build guide](build-and-update.md#toolchain) lists the SDK and tools needed to compile it.

**Builder's calls:** current stable Kotlin, KSP instead of kapt, one version catalog (`gradle/libs.versions.toml`), kotlinx.serialization for files, manual dependency wiring in one `AppContainer` instead of a framework. Avoid new libraries unless they remove real work. Every added library must be compatible with GPL 3.0 and must not add the internet permission.

## 3. Code layout

Scoring and prediction are kept apart from the screens so formulas can be tested and improved safely.

```text
:app        screens, navigation, themes, 3D exercises
   │  uses
   ├── :data      database, backup, import, export, settings
   │      │ uses
   └── :domain    workout model, units, scoring, running, prediction
                  (plain Kotlin, no Android imports)
```

- `:domain` depends on nothing in the project. It takes data in and returns results. It never reads the clock, database or settings by itself: the caller passes them in.
- `:data` maps database rows to domain types. No other module sees a Room entity.
- `:app` contains no formulas.

Today's `scoring/`, `strength/` and most of `cardio/` already avoid Android imports, so most of this is moving files.

### Work areas

Two open roadmap items may not share an area. Each item names its areas.

| Area | Covers |
| --- | --- |
| `build` | Gradle files, `.github/`, signing, versions |
| `storage` | Database, entities, migrations, repositories |
| `backup` | Backup, restore and export |
| `import` | FitNotes, run file, Health Connect and other importers |
| `scoring` | Strength, running and athlete scores in `:domain` |
| `prediction` | Prediction and backtesting in `:domain` |
| `log-ui` | Log tab, set entry, routines, calculators |
| `home-ui` | Home tab |
| `history-ui` | History tab and calendar |
| `progress-ui` | Progress tab and shared chart component |
| `shell-ui` | Navigation, More menu, settings, themes, celebrations |
| `motion` | 3D exercises and exercise guides |
| `docs` | Plans, research and guides. Items may share this area when they change different files. |

A small change outside the item's areas, such as adding one navigation entry, is allowed if the pull request description names it.

## 4. Data model

Every workout, exercise, set, run and bodyweight entry is its own record with a permanent ID. Item 1.1 implements the [seven active tables](architecture-and-data.md#data-model) for existing features. Item 1.2 adds the workout change log and a local [recovery checkpoint](architecture-and-data.md#upgrade-from-version-4) so cleanup can resume after interruption. Item 1.3 [adds cardio revisions](architecture-and-data.md#upgrade-from-version-5), [distinguishes date-only entries](architecture-and-data.md#upgrade-from-version-6) and shares the change log. Add the other tables with their owning features.

### Rules for every table

1. IDs are random UUIDs created on the phone. They never change and are never reused.
2. Saved numbers are kept as typed, in the unit typed. Conversions happen when calculating or displaying. Weights, distances and inclines are whole thousandths plus a unit, as cardio does today, so `102.5 lb` stays exact. Use decimal text only when thousandths would change the observed value.
3. Rows carry `created_at`, `updated_at` and `deleted_at`. Deletion sets `deleted_at`. Whole saved activities can be restored for 30 days. On the next safe opening after expiry, [cleanup](architecture-and-data.md#recently-deleted) removes them unless recovery links or uncertain deletion evidence require retention. *(Builder's call)*
4. Scores, records and estimates are calculated, never stored as facts. A cache may exist only if deleting it changes nothing.
5. A workout stores its local date and time zone. Travelling must not move it to another day.

### Tables

This is the target. Names are the builder's call. The meaning is not.

| Table | Main columns |
| --- | --- |
| `exercise` | `id`, `catalog_key` (null for custom), `name`, `kind`, `load_rule`, `unit_override`, `weight_step`, `rest_seconds`, `notes`, `archived` |
| `exercise_alias` | `normalized_name`, `exercise_id` |
| `exercise_muscle` | `exercise_id`, `muscle`, `role` (main or helping) |
| `workout` | `id`, `status` (draft or done), `local_date`, `zone`, `started_at`, `ended_at`, `name`, `notes`, `routine_day_id`, `import_id` |
| `workout_exercise` | `id`, `workout_id`, `exercise_id`, `position`, `superset_key`, `notes` |
| `set_entry` | `id`, `workout_exercise_id`, `position`, `load`, `load_unit`, `load_kind`, `reps`, `duration_s`, `side`, `warm_up`, `reps_left`, `done`, `note`, `technique_ok`, `to_failure` |
| `cardio_entry` | Today's columns plus `local_date`, `zone`, `notes`, `counts`, `all_out`, `source`, `source_key`, `import_id` |
| `bodyweight` | `id`, `measured_at`, `weight`, `unit`, `source`, `source_key`, `import_id` |
| `routine`, `routine_day`, `routine_exercise`, `routine_set` | Saved routines, their days, exercises and planned sets |
| `import_batch` | `id`, `source`, `file_name`, `file_hash`, `imported_at`, `undone_at` |
| `change_log` | `id`, `entity`, `entity_id`, `before_json`, `changed_at` |
| `prediction` | `id`, `made_at`, `kind`, `exercise_id`, `target_date`, `low`, `middle`, `high`, `model_version` (stage 5) |
| `goal` | `id`, `exercise_id`, `target`, `unit`, `target_date` (stage 5) |

Allowed values:

- `kind`: `WEIGHT_REPS`, `BODYWEIGHT_REPS`, `HOLD`, `DISTANCE_TIME`.
- `load_rule`: `TOTAL`, `EACH_HAND`, `MACHINE`, `NONE`. This says how to read the entered number.
- `load_kind`: `EXTERNAL`, `ADDED`, `ASSISTED`. A pull-up with 25 lb of help is `ASSISTED` 25, never a negative weight.
- `side`: `BOTH`, `LEFT`, `RIGHT`.

`warm_up` sets never count toward scores, records or volume. `reps_left` is optional and null means unknown, never zero.

### Drafts, editing and undo

- The workout being logged is a `workout` with status `draft`. Every change saves immediately. Half-typed text such as `102.` must survive the app being closed.
- **Editing a saved workout** uses the same screen as logging. It works on a copy. Saving replaces the original in one transaction and stores the previous version in `change_log`. Closing without saving changes nothing.
- **Editing saved cardio** uses the normal fields for the activity and a separate copy. Changing performance measurements clears effort and confirmation while preserving exclusions. Date-only edits keep all review choices. A later review or reset invalidates an older Undo for the same entry.
- **Undo** is offered right after a delete, an edit or an import. A "Recently deleted" screen in the More menu restores anything from the last 30 days.
- An edited or deleted workout updates scores, charts, records and the calendar at once.

### Moving from today's database

The upgrade from version 3 to 4 converts existing test workouts, drafts, cardio, set reviews and run reviews. Anything unreadable is kept unchanged in a `legacy_unreadable` table. No migration may delete user data, and there is no destructive fallback.

After version 1.0, every schema change needs a migration, a test starting from the previous version, and a backup made automatically before it runs.

## 5. Profile and bodyweight

The profile holds sex, date of birth, height (optional) and preferred units. Bodyweight is a dated log.

Scores use the bodyweight and age **at the time of each lift or run**. Otherwise gaining weight today would change last year's score.

**Builder's calls:** use the latest entry on or before the day of the lift. If there is none, use the earliest entry after it. Label the score "bodyweight estimated" when the entry is more than 90 days older than the lift, or later than it. A new weigh-in therefore never changes scores from earlier days that already have an entry to use. Only adding or correcting an older entry does. Storing a date of birth replaces today's fixed age, and existing profiles are asked for it once. Within a workout the current set rule applies. Across workouts the highest **score** wins, because each date now has its own reference.

People under 18 see personal progress without strength scores, as today.

## 6. Backup, export and privacy

**Backup.** After each finished workout the app writes a backup file to a phone folder the person chose. A "Send a copy" button passes the latest file to any app, such as Google Drive. Both live in the More menu.

- An optional password encrypts the file. The app warns clearly that a forgotten password cannot be recovered.
- Restore shows what the file contains, saves a safety copy of current data, then replaces everything in one transaction.
- Failure to write a backup is shown on Home. It is never silent.
- Android's own Google backup is allowed only when the phone encrypts it.

**Builder's calls.** The file is a zip named `simplejim-YYYY-MM-DD-HHMM.simplejim`, holding `manifest.json` (format version, app version, row counts, checksum) and one JSON Lines file per table. It is independent of the database version, so old backups stay readable. The newest 10 are kept. Encryption is AES-256-GCM with a key from PBKDF2-HMAC-SHA256, random salt and at least 600,000 rounds. Preferences are included. Backups run directly after saving, without a background scheduler.

**Export** writes spreadsheet (CSV) files: sets, runs and bodyweight, with units in their own column.

**Crash reports** are files the person chooses to share. They must not contain workouts, notes or profile details.

## 7. Import

Every importer goes through one pipeline:

```text
file or Health Connect → read → match exercises → preview → save as one batch → undo
```

- **Preview** shows counts, date range, likely duplicates and anything unreadable. Nothing is saved before the person confirms.
- **Unknown exercise names** are matched once and remembered, or become custom exercises.
- **Duplicates** are flagged and skipped by default. Importing the same file twice adds nothing.
- **Undo** removes the whole batch. If something in it was edited afterwards, the app says so and asks.
- One unreadable line never stops the rest. It is listed.

| Order | Source | Notes |
| --- | --- | --- |
| 1 | FitNotes | The spreadsheet export holds only workouts and body tracker data, while the [backup file holds everything](http://www.fitnotesapp.com/settings/#backup). Aim for the backup file so notes, routines and categories come too. **Open:** its format, item 3.1. |
| 2 | Run files (TCX, FIT, GPX) | COROS offers [bulk export as FIT or TCX](https://support.coros.com/hc/en-us/articles/25002333092500-Requesting-a-Bulk-Export-of-COROS-Data). Strava offers a [full archive](https://support.strava.com/en-us/articles/15401919-how-do-i-export-my-strava-data). |
| 3 | Health Connect | Runs and bodyweight. Reads [30 days unless the history permission is granted](https://developer.android.com/health-and-fitness/health-connect/read-data). **Open:** whether COROS writes to it, item 6.3. |
| 4 | Strong and Hevy | Spreadsheet files. |

During the FitNotes import the app asks once how the person benches: paused or touch-and-go.

Sending workouts to other health apps comes later and is off by default. Imported heart rate, routes and splits are not stored for now. Only distance, duration, date and type are.

## 8. Strength scores

[Strength history](strength-history.md) documents the current formulas. They stay unless this section changes them.

**Kept:**

- Six groups: chest, back, shoulders, arms, quads, glutes and hamstrings. Calves and core are tracked without a score. **Open:** the most scientifically sound grouping, item 4.1.
- 100 means the typical drug-tested competitive lifter of the same sex, age and bodyweight. The app explains this in plain words.
- The main score is the all-time best and never drops for time off. The last 90 days is a separate score.
- Arms stays outside the overall score.

**Changes:**

1. **Close variations.** A direct lift wins only if its estimated max is at least 95% of the best converted variation. Today a light set of the main lift can replace a much stronger variation. Example: dumbbell bench worth a 200 lb bench, plus a direct 95 lb set, must score as 200 lb.
2. **Touch-and-go bench** counts toward Chest at a small discount and is labelled. **Open:** the factor, from published data, item 3.4.
3. **Bodyweight and age at the time of the lift** (section 5).

*Builder's calls for change 1.* Without these details the 95% rule can cause new problems:

- **Overall score.** It allows at most two stand-ins (converted variations). Count a stand-in toward that limit only when its lift has no eligible direct set in the same period. Otherwise a strong variation that beats a light direct set could make the overall score disappear.
- **Conversion ratio.** Convert each stand-in with the ratio that was valid on the day of that set, not today's. Personal ratios expire after 365 days, and an expiry must not lower an all-time best. As a result, a variation that needs calibration can't score from sets logged before its first calibration.
- **Low confidence.** Label a score "Low confidence" when it comes from a set of 6 to 10 reps, since those estimates are less certain. The label was in the app before and was removed.

Test example, for an invented 30-year-old man weighing 85 kg: dumbbell bench at 80 lb per hand × 5 gives a Chest score of about 76.2. Adding a paused bench of 95 lb × 5, worth about 38.0 alone, must leave Chest at 76.2.

**New:**

- **Comeback.** After at least 21 days without a lift, show the best estimated max since returning as a percentage of the all-time best, per lift. *(21 days is a builder's call.)*
- **What's holding you back.** Compare each group's score with the person's own average, name the weakest, and show the lift that decides it. *Builder's call:* average means the geometric mean of the other scored groups. Require at least four scored groups and a gap of at least 5%. Otherwise say "not enough data" or "well balanced". It describes scores and never gives medical reasons.
- **Weekly hard sets** per muscle group. *Builder's call:* count sets that are not warm-ups and have 4 or fewer reps left, or unknown effort. A main muscle counts 1 and a helping muscle 0.5.

A readiness or recovery score is considered only if phone data can support it well.

### Reference data

Published numbers come from open sources, such as [OpenPowerlifting](https://openpowerlifting.gitlab.io/opl-csv/), whose competition data is in the public domain, and from cited studies. Label each number as measured data, scientific consensus or our own judgement, and show the maths.

Strength Level's names and tables are private files on the owner's computer. They are never committed, shipped, or turned into a published table. They may be used privately to check whether our own estimates look sensible. The **Compare** screen moves to our own estimates.

## 9. Running and athlete rating

The running level, its bodyweight adjustment and the combined athlete rating stay as built. People who don't run see only strength. Walks and stairs never count toward the running level. Runs can be edited and deleted like workouts. Improving this system is a later research item.

## 10. Predictions

Predictions run on the phone with maths that can be explained. Other approaches may be explored later if they are clearly better.

| Prediction | Shown as |
| --- | --- |
| Likely best next session | Range of estimated max, plus example sets such as `185 × 5–6` |
| Max in 4, 8 and 12 weeks | Range, drawn as a shaded band on the chart |
| When a goal is reached | Range of dates, or "not on current trend" |
| Lift-to-lift | What one lift suggests for others. A 225 lb paused bench currently suggests about a 146 lb overhead press (ratio 0.65). |
| Natural benchmark | The level of the strongest drug-tested lifters of the same sex, age and bodyweight |

### Honesty rules

- Always a range. Its width comes from the data and is never narrowed to look better.
- Predictions work from the first logged session of a lift. Until they are calibrated they carry a clear **Not calibrated yet** alert (below). With no logged session there is nothing to predict from, and the app says so.
- Every shown prediction is saved with the model version and never edited. When its date passes, the app compares it with what happened.
- The app shows its record in plain words, such as "right 17 of 21 times". Predictions made before calibration are counted separately.

### Calibration alert

Calibration is tracked per lift. The alert sits beside every uncalibrated prediction. Tapping it expands to show what is still needed:

```text
⚠ Not calibrated yet                              ⌃
  This is an early estimate based mostly on typical
  progress. It gets personal as you log more.

  Sessions logged      ███████░░░   5 of 8
  Weeks covered        █████░░░░░   3 of 6
  Predictions checked  ████░░░░░░   2 of 5 (2 right)
```

*Builder's calls:* a lift is calibrated after 8 sessions, over at least 6 weeks, with at least 4 of its last 5 checked next-session predictions inside their range. If accuracy later falls to 2 of the last 5 or lower, the alert returns and says why. The alert uses an icon and words, not colour alone. Home shows a calibrated prediction first when one exists. Imported history counts, by replaying past sessions, so someone with years of data can be calibrated right after importing.

### First model *(builder's call)*

1. Input: one estimated max per session, using the scoring rules, weighted lower for sets over 5 reps or with unknown effort.
2. Model: a local level plus a slowing trend, so gains flatten instead of growing forever. Long breaks widen the range. With little data the trend starts from typical progress in published studies and shifts to the person's own as sessions add up. **Open:** those starting values and their sources, item 5.1.
3. Output: an 80% range.
4. Before release it is tested by replaying history: predict each past session using only earlier ones. It ships only if the actual result falls inside the range about 80% of the time, between 75% and 90%, and its error is lower than simply repeating the last result. Early, uncalibrated predictions are tested separately: their ranges must be wide enough to meet the same 75% to 90% rule.

### Natural benchmark

Formulas based on height and weight are not reliable enough alone. A limit long quoted for natural lifters was [exceeded by 21% of college football players in one study](https://pmc.ncbi.nlm.nih.gov/articles/PMC11042886/). So the benchmark starts from drug-tested competition results. Height is used only if testing shows it helps.

- Call it a benchmark, never a limit. Passing it proves nothing about drug use, and the app never suggests it does.
- Squat, bench and deadlift have good data. Other lifts get a wider range, or none.
- Passing it unlocks an original **prestige look** on Home. Do not copy Super Saiyan or any other existing character.

**Open:** the exact level and method, item 5.5.

## 11. Screens

FitNotes simplicity with the polish of Strong. The owner approves clickable mockups of Home, Log and Progress before they are built.

```text
 Home        Log              History       Progress        ⋮ More
 scores,     lifts and runs   calendar,     charts,         settings, themes,
 weakest     in one place     edit, undo    athlete rating, backup, import,
 group                                      predictions     exercises
```

- **Home**, top to bottom: Start workout, overall score and radar, what's holding you back, next predicted best (from stage 5).
- **Log:** a repeated set takes one tap. A changed set takes a few. Large buttons for one-handed use, last time's numbers always visible, screen stays awake.
- **Hidden until switched on:** effort, warm-up tag, superset tag, rest timer. Detailed maths opens on a tap. The rest timer lives in advanced settings.
- **Charts** share one style and one component: tap, drag, zoom, time filters, and shaded ranges for predictions.
- **Celebrations:** short for a record, bigger for a new level, prestige for the benchmark. Each can be turned off, and all respect the phone's reduced-motion setting.
- **Share card:** a picture of a record or radar, made on the phone, without bodyweight or age unless the person adds them.
- **Notifications:** none, except the rest timer when switched on.
- **Themes:** Kilo is the main one, plus Bro Science, Wizard Lifter and Gym Rat. Original is retired. Light and dark follow the phone by default.
- **Words:** clear and plain. Jokes only in the fun themes and celebrations.
- **Accessibility from the start:** large text without cut-off content, screen reader labels, 48 dp touch targets, and charts that never rely on colour alone.
- **Language:** English only. New text goes in string resources so it can be translated later.

### FitNotes features needed for version 1.0

| Feature | Behaviour |
| --- | --- |
| Set notes | A note on a single set, visible in history |
| Exercise notes | Machine settings and similar, shown while logging that exercise |
| Plus and minus buttons | Step per exercise, with a default per unit |
| Reordering | Drag exercises and sets |
| Tick off sets | For workouts started from a routine or copied |
| Record trophy | Beside a set that is a new best for its rep count |
| Plate calculator | Bars and plates the person owns, in pounds or kilograms |
| Max and percentage calculators | Estimated max from a set, and percentages of a max with rounding |
| Superset groups | Group exercises and move to the next one after each set |

Calendar filters and exercise goals come later.

## 12. Exercises and guides

The app ships the 102 exercises that have 3D guides, plus unlimited custom exercises. Each guide gets three or four short written tips. Scored lifts also state what counts as a valid rep. The 3D figure and machines are drawn live on the phone. Phones without OpenGL ES 3.0 get the flat version.

## 13. Releases

| Build | Package | Purpose |
| --- | --- | --- |
| SimpleJim | `com.simplejim.tracker` | The real app. Holds real workouts and only updates in place. |
| SimpleJim Test | `com.simplejim.tracker.preview` *(builder's call)* | Every pull request. Has its own icon and data, and installs beside the real app. |

- **Test builds** are made by GitHub and signed with a shared test key, so each installs over the last.
- **Real builds** are signed with a key only the owner holds, so they are made on the owner's computer. The key never goes to GitHub or to an AI agent. It is kept outside every project folder and backed up in two places. Losing it can mean the app can't be updated.
- **Friends:** Google's [limited distribution account](https://developer.android.com/developer-verification/guides/limited-distribution), up to 50 devices.
- **Everyone:** Google Play, with F-Droid as a possible extra. A new personal Play account needs [12 testers for 14 days](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en). Use the same signing key on Play, so friends can update without losing data.
- The repository is public under GPL 3.0. Bundled fonts and gym machines keep their own licences.
- The name SimpleJim is checked before the public release.

## 14. Testing

- **`:domain`:** every formula has worked examples, boundary cases and missing-data cases.
- **`:data`:** every migration, a full backup and restore round trip, import twice, import and undo, and interrupted writes.
- **Screens:** logging, editing, undo and restore, at large text size and in light and dark.
- Automatic tests run on every pull request. The owner can choose whether to try visible changes on their phone before approving a merge.
- All test data is made up. Real exports, backups and personal details never enter the repository.

When quality and speed conflict, quality wins for storage, backup and scores. Speed wins for looks.
