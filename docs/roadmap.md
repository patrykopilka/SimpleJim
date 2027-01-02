# SimpleJim roadmap

What to build, in order. The [architecture](architecture.md) explains how each part should work. [AGENTS.md](../AGENTS.md) explains how to claim, build and review an item.

**There are no deadlines.** Each stage is finished before the next one starts, and items inside a stage can run in parallel when their areas and dependencies allow it.

## How to read an item

- `[ ]` not done, `[x]` done and merged. An open pull request titled with the item number, such as `[1.2]`, means it is **taken**.
- **Areas** are the parts of the app the item may change. Two open items can't share an area, except `docs` when they change different files.
- **Needs** lists items that must be merged first.
- **Done when** is what the reviewer checks.
- **Owner** means the owner has to do or decide something.

| Stage | Result |
| --- | --- |
| 0. Groundwork | Any AI can work safely, and builds install with one tap |
| 1. Safe storage | Workouts can be edited, undone, backed up and restored |
| 2. Great logging | The new four-tab app, with the FitNotes features the owner uses |
| 3. Your history | FitNotes and past runs imported, bodyweight log, score fixes |
| **Version 1.0** | **The owner switches from FitNotes** |
| 4. Trusted scores | Better grouping, comeback, weakest group, weekly sets |
| 5. Predictions | Forecasts with a visible track record, benchmark and prestige look |
| 6. Friends | Up to 50 devices, guide tips, more imports |
| 7. Public | Google Play and donations |

## Stage 0: groundwork

- [x] **0.1 Tidy the repository.** Areas: `docs`. Needs: nothing.
  With the owner’s confirmation, we closed [#6](https://github.com/patrykopilka/SimpleJim/pull/6#issuecomment-8195891463), [#7](https://github.com/patrykopilka/SimpleJim/pull/7#issuecomment-8195892905) and [#8](https://github.com/patrykopilka/SimpleJim/pull/8#issuecomment-8195890244) after checking where their work was merged. We removed the redundant folder and updated the [Android Studio guide](first-steps-in-android-studio.md).
  *Done when:* the old pull requests are closed with a short note, and no document links to the removed folder.
- [x] **0.2 Add the GPL 3.0 licence.** Areas: `docs`. Needs: nothing.
  *Done when:* `LICENSE` holds the full official text, the README names it, and bundled fonts and gym machines are listed with their own licences.
- [x] **0.3 Upgrade the build tools.** Areas: `build`. Needs: nothing.
  Target Android 16 (API 36), current stable Kotlin, Compose, Room, and KSP instead of kapt. Move versions to one catalog file.
  *Done when:* all tests pass, existing data opens after an in-place update, content isn't hidden behind system bars, and the back gesture works on every screen.
- [x] **0.4 Installable test builds.** Areas: `build`. Needs: 0.3.
  Every pull request that changes the app produces an installable **SimpleJim Test** file from GitHub, signed with one shared test key. It replaces the current Standards Dev build. Add the automatic check that the app has no internet permission.
  *Done when:* a build installs over the previous one without losing data, the pull request links to it, and `docs/install-test-build.md` explains the steps for someone new to Android.
- [x] **0.5 Run the on-device tests automatically.** Areas: `build`. Needs: 0.3.
  [Android verification](testing.md#automatic-android-tests) runs the full device suite before GitHub signs a test build.
  *Done when:* database, migration and screen tests run in an emulator on every pull request that changes the app, or the item records why that isn't practical and what replaces it.
- [x] **0.6 Split the code into `:domain`, `:data` and `:app`.** Areas: all except `docs`. Needs: 0.3, 0.4. Runs alone.
  Move files only. No behaviour changes.
  *Done when:* `:domain` has no Android imports, all tests pass unchanged apart from package names, the app behaves the same, and the automatic checks and the test command in AGENTS.md cover all three modules.
- [x] **0.7 First steps in Android Studio.** Areas: `docs`. Needs: 0.3.
  [Follow the guide](first-steps-in-android-studio.md) to install Android Studio, open the project, run on an emulator and a phone, then change one word and see it.
  *Done when:* the owner has followed it to the end.

## Stage 1: safe storage

- [x] **1.1 New database.** Areas: `storage`. Needs: 0.6. **Highest care.**
  Build the [seven active tables](architecture-and-data.md#data-model) and convert existing test data, including drafts, set reviews and run reviews. Add the remaining tables from [section 4](architecture.md#4-data-model) with the features that use them.
  *Done when:* a version 3 database with every kind of data upgrades with nothing lost, unreadable data is kept, half-typed drafts survive closing the app, and today's screens still work on the new tables.
- [x] **1.2 Edit, delete and undo workouts.** Areas: `storage`, `history-ui`, `log-ui`. Needs: 1.1.
  Start with [recovery cleanup](work/1.1.md#before-real-history-or-later-features), including a way to resolve unreadable review warnings. Gate editing and deletion on success.
  *Done when:* any saved workout can be edited on the normal logging screen, closing without saving changes nothing, delete and edit can be undone, and scores, charts and the calendar update at once.
- [x] **1.3 Edit, delete and undo runs and cardio.** Areas: `storage`, `history-ui`, `log-ui`. Needs: 1.2.
  *Done when:* the same rules hold for all four activity types.
- [x] **1.4 Backup and restore.** Areas: `backup`, `shell-ui`. Needs: 1.1.
  Require [successful recovery cleanup](work/1.1.md#before-real-history-or-later-features) before enabling backup or restore, even if 1.2 has not shipped.
  Automatic files, chosen folder, "Send a copy", optional password. See [section 6](architecture.md#6-backup-export-and-privacy).
  *Done when:* a full backup restores onto a freshly installed app with identical data, a wrong password or damaged file changes nothing, a failed backup shows on Home, and Google backup happens only when encrypted.
- [x] **1.5 Spreadsheet export.** Areas: `backup`. Needs: 1.4.
  *Done when:* sets, runs and bodyweight open correctly in a spreadsheet app, with units in their own column.
- [x] **1.6 Recently deleted.** Areas: `storage`, `shell-ui`. Needs: 1.3, 1.4.
  *Done when:* anything deleted in the last 30 days can be restored from the More menu.

## Stage 2: great logging

- [x] **2.1 Learn what people like.** Areas: `docs`. Needs: nothing.
  Read [what people like and dislike about FitNotes, Strong and Hevy](logging-research.md).
  *Done when:* a one-page summary lists what people love, what they hate and what that means for the mockups, with links.
- [x] **2.2 Clickable mockups.** Areas: `docs`. Needs: 2.1.
  [Try Home, Log and Progress](work/2.2.md#try-it-on-your-phone) in Kilo, light and dark, with large text.
  *Done when:* **Owner:** approves them. Nothing else in this stage that changes screens starts before that.
- [ ] **2.3 Four tabs and the More menu.** Areas: all `-ui` areas. Needs: 2.2, 1.6. Runs alone.
  Home, Log, History and Progress, matching the mockups. Lifts and runs share the Log tab. Retire the Original theme and move its users to Kilo.
  *Done when:* everything available today can still be reached, and the open draft and every other setting survive the update.
- [ ] **2.4 Fast set entry.** Areas: `log-ui`. Needs: 2.3.
  One tap to repeat a set, plus and minus buttons, last time's numbers visible, screen stays awake.
  *Done when:* a repeated set takes one tap, a set with a new weight and reps takes at most four, and the owner has tried it one-handed.
- [ ] **2.5 Pounds and kilograms.** Areas: `storage`, `log-ui`, `shell-ui`. Needs: 2.4.
  One setting, plus an override per exercise.
  *Done when:* switching units never changes a saved number, and mixed units compare correctly in charts and records.
- [ ] **2.6 More kinds of sets.** Areas: `storage`, `scoring`, `log-ui`. Needs: 2.5.
  Added and assisted bodyweight, timed holds, left and right sides.
  *Done when:* each kind can be logged, edited, charted and backed up, and assisted pull-ups score from the weight actually lifted.
- [ ] **2.7 Notes and reordering.** Areas: `log-ui`, `storage`. Needs: 2.6.
  Notes on sets and exercises. Drag to reorder exercises and sets.
  *Done when:* both work with a screen reader as well as by touch.
- [ ] **2.8 Optional extras.** Areas: `log-ui`, `shell-ui`. Needs: 2.7.
  Effort rating, warm-up tag and rest timer, all off by default. The timer is in advanced settings.
  *Done when:* a new user sees none of them, warm-ups never affect scores or records, and the timer works with the screen locked.
- [ ] **2.9 Superset groups.** Areas: `log-ui`, `storage`. Needs: 2.8.
  *Done when:* the option is off by default, exercises can be grouped, logging moves to the next one in the group, and groups appear in history.
- [ ] **2.10 Routines and ticking off sets.** Areas: `log-ui`, `storage`. Needs: 2.9.
  Save a workout as a routine with named days. Start from it with last time's numbers filled in.
  *Done when:* planned sets can be ticked off, unticked sets are never saved as done, and editing a routine leaves past workouts alone.
- [ ] **2.11 Record trophies.** Areas: `log-ui`, `history-ui`. Needs: 2.10.
  *Done when:* a trophy appears beside a new best for that rep count, and moves correctly when a set is edited or deleted.
- [ ] **2.12 Calculators.** Areas: `scoring`, `log-ui`. Needs: 2.11.
  Plates, estimated max, and percentages of a max.
  *Done when:* they work in both units with the person's own plates and bars, and say so when a weight can't be loaded exactly.
- [ ] **2.13 Exercise library.** Areas: `storage`, `motion`, `shell-ui`. Needs: 2.3, 1.1.
  Ship the 102 exercises with 3D guides. Add, edit and archive custom exercises.
  *Done when:* a fresh install has all 102 without private files, custom exercises can have muscles, and archiving never hides history.

## Stage 3: your history

- [ ] **3.1 Understand the FitNotes backup file.** Areas: `docs`. Needs: nothing.
  *Done when:* its format is described, showing where sets, notes, units, routines and body data live, and an invented sample file exists for tests. **Owner:** provide a real backup privately. It must never enter the repository. If the backup can't be read, the spreadsheet export is used and the losses are listed.
- [ ] **3.2 Import pipeline and FitNotes.** Areas: `import`, `storage`. Needs: 1.6, 2.10, 2.13, 3.1.
  Preview, name matching, duplicates and one-tap undo. See [section 7](architecture.md#7-import).
  *Done when:* the owner's full history imports, totals match FitNotes for number of workouts, sets and total weight, importing twice adds nothing, and undo removes everything.
- [ ] **3.3 Bodyweight log.** Areas: `storage`, `scoring`, `home-ui`, `shell-ui`. Needs: 1.4.
  Dated entries, date of birth, and scores that use weight and age at the time of the lift.
  *Done when:* adding today's weight leaves scores from earlier days unchanged, correcting an old entry updates only the lifts that use it, and scores without a recent earlier entry are labelled.
- [ ] **3.4 Score fixes.** Areas: `scoring`, `home-ui`. Needs: 3.3.
  The 95% rule for close variations, and touch-and-go bench at a labelled discount. See [section 8](architecture.md#8-strength-scores).
  *Done when:* both examples in section 8 pass, a stronger variation doesn't count toward the two-stand-in limit when its lift has an eligible direct set in the period being scored, an expired calibration never lowers an all-time best, scores from sets of 6 to 10 reps show "Low confidence", the discount cites its source, and `strength-history.md` matches the code.
- [ ] **3.5 Import past runs.** Areas: `import`. Needs: 3.2.
  TCX first, then FIT and GPX, including zip files with many runs from COROS and Strava.
  *Done when:* the owner's past runs import once even if both sources are used, and walks and other sports are not counted as runs.
- [ ] **3.6 The real app.** Areas: `build`, `docs`. Needs: every item above.
  Create the owner's signing key, build the real app on the owner's computer, and write the update steps.
  *Done when:* the real app sits beside the test app, one update has been installed without losing data, and the key is stored in two safe places. **Owner:** holds the key. No AI sees it.

### Version 1.0 checklist

- [ ] Everything the owner uses in FitNotes works here
- [ ] The full FitNotes history and past runs are in, and totals match
- [ ] A backup has been restored on a clean install
- [ ] The owner has logged two weeks of workouts here with no lost data

## Stage 4: trusted scores

- [ ] **4.1 Research the best muscle grouping.** Areas: `docs`. Needs: nothing.
  *Done when:* a cited report compares the six groups with alternatives, labels each claim as data, consensus or judgement, and recommends keeping or changing them. **Owner:** decides.
- [ ] **4.2 Apply the grouping decision.** Areas: `scoring`, `home-ui`. Needs: 4.1, 3.4.
- [ ] **4.3 What's holding you back.** Areas: `scoring`, `home-ui`. Needs: 4.2.
  *Done when:* it names the weakest group and the deciding lift, or says there isn't enough data.
- [ ] **4.4 Comeback view.** Areas: `scoring`, `progress-ui`. Needs: 4.2.
  *Done when:* it shows the share of the previous best regained, per lift, and never lowers the main score.
- [ ] **4.5 Weekly hard sets.** Areas: `scoring`, `progress-ui`. Needs: 4.4.
- [ ] **4.6 Our own Compare.** Areas: `scoring`, `progress-ui`. Needs: 4.5.
  Replace the screen based on Strength Level with estimates from open data.
  *Done when:* the app has no code path that needs the private tables, and every number has a source and a label.
- [ ] **4.7 Explain the scores.** Areas: `home-ui`, `progress-ui`. Needs: 4.6.
  Plain words for what 100 means, with the maths one tap away.
- [ ] **4.8 One chart style.** Areas: `progress-ui`, `history-ui`. Needs: 4.7.
  Tap, drag, zoom and time filters everywhere.

## Stage 5: predictions

- [ ] **5.1 Prediction engine and history replay.** Areas: `prediction`. Needs: 4.2.
  *Done when:* it meets the accuracy rule in [section 10](architecture.md#10-predictions) on made-up data and, run privately, on the owner's history, for early and calibrated predictions separately. The starting values for typical progress cite their sources. A result that misses the rule is reported, not hidden.
- [ ] **5.2 Next session, and 4, 8 and 12 weeks.** Areas: `storage`, `home-ui`, `progress-ui`. Needs: 5.1, 4.8.
  *Done when:* predictions appear from the first logged session, uncalibrated ones always show the alert, expanding it shows the right progress for that lift, and the alert disappears and returns by the rules in section 10.
- [ ] **5.3 Goals and goal dates.** Areas: `storage`, `prediction`, `progress-ui`. Needs: 5.2.
- [ ] **5.4 Lift-to-lift predictions.** Areas: `prediction`, `progress-ui`. Needs: 5.3.
  *Done when:* it starts from published ratios and shifts toward the person's own.
- [ ] **5.5 Natural benchmark.** Areas: `docs`, `scoring`, `progress-ui`. Needs: 5.4.
  *Done when:* the method and its limits are written down, weak lifts show a wider range or nothing, and the **owner** approves the level.
- [ ] **5.6 Celebrations and the prestige look.** Areas: `shell-ui`, `home-ui`. Needs: 5.5.
  *Done when:* the artwork is original, the owner approves it, and each celebration can be turned off.
- [ ] **5.7 Show the track record.** Areas: `prediction`, `progress-ui`. Needs: 5.6.
  *Done when:* past predictions are checked against results and the hit rate is shown in plain words.
- [ ] **5.8 Share card.** Areas: `shell-ui`. Needs: 5.6.

## Stage 6: friends

- [ ] **6.1 First-run experience.** Areas: `shell-ui`, `home-ui`. Needs: stage 5.
  *Done when:* someone new logs a first workout without help or a profile.
- [ ] **6.2 Guide tips.** Areas: `motion`. Needs: nothing.
  Three or four tips for each of the 102 guides, and the valid rep rule for scored lifts.
- [ ] **6.3 Health Connect.** Areas: `import`, `shell-ui`. Needs: 6.1.
  Runs and bodyweight. First test whether COROS sends runs to it.
- [ ] **6.4 Strong and Hevy imports.** Areas: `import`. Needs: 6.3.
- [ ] **6.5 Accessibility and wording check.** Areas: all `-ui` areas. Needs: 6.1, 6.3. Runs alone.
- [ ] **6.6 Share with friends.** Areas: `build`, `docs`. Needs: everything above.
  **Owner:** opens the limited distribution account. At least five friends use the app weekly for a month, and their feedback becomes new items.

## Stage 7: public

- [ ] **7.1 Check the name.** Areas: `docs`. Needs: nothing.
- [ ] **7.2 Privacy policy and store page.** Areas: `docs`. Needs: 7.1.
- [ ] **7.3 Donations.** Areas: `shell-ui`. Needs: 6.6. Check Google's current payment rules first. Nothing is locked behind a donation.
- [ ] **7.4 Google Play.** Areas: `build`. Needs: 7.2. 12 testers for 14 days, then release. **Owner:** holds the account.
- [ ] **7.5 F-Droid.** Areas: `build`. Needs: 7.4. Optional.

## Later, not scheduled

Roughly in order of interest: calendar filters, simple suggestions, program templates from research, a better running score, sending workouts to other health apps, a recovery score if phone data can support it, voluntary anonymous data sharing, other languages, iPhone, a watch app. An optional account with sync is last.

## Changing this roadmap

Anyone can propose an item in a pull request. The owner decides. Finished items stay here, ticked, so the history remains readable.
