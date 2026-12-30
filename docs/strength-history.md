# Strength history calculations

**Home** shows your all-time strength and a separate score for the last 90 days. In **History**, tap **Chart** beside an exercise to see your personal records and per-session estimates across all completed workouts. Both views exclude drafts.

[Backdated workouts](workout-guide.md#enter-an-earlier-workout) enter the trend and any applicable Home comparisons on their chosen date.

Today’s workouts use the time of saving. For an earlier date the app stores local noon in the existing timestamp field and displays the date alone. The app reads saved timestamps in your device’s current time zone. A large time zone change can shift a saved workout to an adjacent day in History and Home. Drafts keep the selected calendar date. Sessions with identical timestamps appear in save order on the chart. History shows the newest sessions first.

## Strength dashboard

Open **Home → Set up profile** to enter your age, sex and bodyweight in lb or kg. Home works without the optional exercise catalog. Scores require an adult profile. Under 18, use **View strength history** to track personal progress.

Expand a group to see the lifts, sets and dates behind both scores. If the same set wins both periods, it appears once. Use **Log** to add a lift to Track. A group without an eligible result shows **Not yet scored** and leaves a gap on the radar.

### All-time best and last 90 days

**All-time best** combines the best eligible result for each lift, even when those results come from different years. Sets never age out. The combined score can change when you fill in a missing lift, replace a variation with a direct lift, edit your profile or review a set.

**Last 90 days** scores the same lifts independently. A set from exactly 90 local calendar days ago can still win. A set from 91 days ago cannot win, though an older test can still help calibrate a recent variation. If the recent workouts cannot produce an overall score, Home shows **No recent score**. You can still inspect eligible recent lifts in their groups.

| Group | Scoring lifts |
| --- | --- |
| Chest | Bench press paused on the chest |
| Back | Overhand pull-up and Pendlay Row starting from the floor |
| Shoulders | Standing barbell overhead press without leg drive |
| Arms | Strict barbell curl against a wall and close-grip bench press |
| Quads | Back squat with hip crease below the top of the knee |
| Glutes and hamstrings | Conventional or sumo deadlift from the floor |

### Reading a score

Home scores each lift as `100 × max / reference load`. **100** means your max matches the reference. Squat, bench and deadlift use historical raw powerlifting results from drug-tested categories, adjusted for age, sex and bodyweight. Back, Shoulders and Arms use estimates derived from the bench reference. The index gives no percentile rank. The levels below are app-defined bands. **Compare** keeps its original exercise tables.

| Level | Score |
| --- | --- |
| Beginner | Below 50 |
| Novice | 50 to below 70 |
| Intermediate | 70 to below 85 |
| Advanced | 85 to below 100 |
| Competitor | 100 to below 120 |
| Elite | 120 or higher |

Back and Arms each use the geometric mean of their two lift scores. Overall strength gives equal weight to legs (squat and deadlift), push (bench and overhead press) and pull (pull-up and row), using geometric means within and across regions. Arms stays separate. One available lift can carry a pair provisionally. A missing region or more than two substitutions leaves overall strength unscored.

Check coverage alongside the score to see how many lifts contributed. A score can change when a lift enters or leaves the calculation, even if your other lifts stayed the same.

### Which sets count

Enter the total barbell load, the weight of **one** dumbbell or the added load for pull-ups, chin-ups and dips. Home counts both dumbbells and adds current bodyweight to the last three movements. A single uses the total load directly. For 2–10 reps Home averages Epley and Brzycki, `(load × (1 + reps / 30) + load × 36 / (37 − reps)) / 2`. Sets above 10 reps stay in History. Calculations use kilograms and round only for display.

Home matches the saved exercise name independently of the catalog muscle. Bench Press sets saved before the app first separated Bench Press from Paused Bench Press count as paused unless excluded in **Review sets**. This exception follows the original sets. Adding a set to an older workout or changing another exercise to Bench Press does not grant it. New Bench Press sets remain in History and Compare, even when backdated. Choose Paused Bench Press for new Chest scores. Shoulder Press, Overhead Press and old Military Press sets count for Shoulders. Bent Over Row and Barbell Row never qualify as Pendlay Row.

Use **Review sets** to confirm technique and effort. Changing a lift, weight or rep count clears the affected reviews. Unchanged sets keep their choices when a neighboring set moves or is removed. Undo restores the previous choices. **No** excludes that set from scoring while preserving its record. **Reset** clears the review. Mark **Tested to failure** only for a confirmed test. Otherwise Home treats effort as unknown. A single records the load you lifted. A multiple-rep estimate can be above or below your actual one-rep max, even for a confirmed test.

An eligible direct lift takes priority within each period. For example, a paused bench press from last year can set your all-time Chest score while a dumbbell bench press from last week supplies the recent estimate. The recent estimate can be higher.

Dumbbell bench, trap or hex bar deadlifts with known handle height and chin-ups can stand in immediately. Low handles use 1.08 and high handles use 1.15. Unknown handle heights never convert. Incline bench, Smith bench, dips, front squats and standing or seated dumbbell presses require calibration. Dumbbell Shoulder Press means standing. Choose Seated Dumbbell Shoulder Press for the seated variation. Home divides the variation max by the conversion ratio.

For each lift, Home picks one winning set per saved workout. If the best 1–5 rep set reaches at least 95% of that workout’s highest estimated max, the shorter set wins. Otherwise the highest estimate wins. This rule also applies to stand-ins after conversion. Home then compares workout winners by their full-precision max, even for two workouts on the same day.

For example, 120 lb × 7 estimates 146 lb. A 140 lb single wins within that workout because it clears the 138.7 lb cutoff. If those sets were in separate workouts, the 146 lb estimate wins.

For calibration, confirm technique and **Tested to failure** on both movements. Home selects one test per movement per day using the same 5% rule described above. It pairs tests up to 28 days apart, oldest first, using each daily test once per variation. One accepted pair unlocks the listed ratio. Two or more use the median of your variation-to-direct ratios. Deviations above 25% need three consistent pairs on the same side.

A pair counts through day 365 after the later test. This lets a recent variation use a calibration from an older direct lift. The direct lift stays eligible for all-time best. Only sets up to 90 days old contribute performances to the recent score.

### Comparing dates

The solid green radar shows all-time bests. Select **1M**, **3M**, **6M**, **1Y** or **5Y** to see bests through an earlier local date in dashed blue. For example, **3M** shows what you had achieved by three calendar months ago. The separate **Last 90 days** score stays anchored to today.

**All** compares each group to its own first scored day. Those dates can differ, so there is no single earlier overall score for **All**. **Now** hides the comparison. Both dates use your current profile and set reviews.

**Score changes** require the same contributing lifts and results within 90 days of each comparison date. Older bests remain visible on the radar. A record that still comes from the same sets is marked as carried forward. Each lift must match on movement, exercise name, reps, technique and effort reviews, and conversion ratio. Home treats hyphens as spaces and ignores case and extra spaces. Conventional and sumo deadlifts stay separate for comparisons. Each replacement set must come from a day after the earlier comparison date.

**Matched work** compares logged loads for the same movement, exercise name, reps and reviews as the displayed recent source set. For each comparison date, Home finds the latest matching day 0–90 days back and takes the heaviest matching load that day. The newer day must fall after the earlier comparison date. **All** starts on the first matching day. This comparison uses added weight for pull-ups, chin-ups and dips and weight per dumbbell. The latest matching work can differ from the set behind the highest estimate.

## Strength history measures

| Measure | Meaning |
| --- | --- |
| Heaviest logged load | The maximum load from any valid saved set, regardless of rep count. Its source set retains the entered numerical load, entered unit, reps, exercise name and session. |
| Most reps | The most repetitions in one set at any weight during each workout. An exercise logged only at 0 lb opens directly on this metric. |
| Records by rep count | The heaviest set at each exact rep count across all saved workouts. A 120 lb set of five and a 130 lb set of three hold separate records. |
| Heaviest logged single | The maximum load from a saved one-rep set. An explicitly entered single is not a tested max unless that effort was separately verified; the app does not know whether it was maximal. It is not shown as an estimate. |
| Estimated 1RM history | One estimated point per session when there is a qualifying set; the maximum qualifying estimate in that session. The point retains its source set. A session without an estimate has no estimated point, not zero. |

The per-exercise trend uses only the Epley-style formula `estimated load = entered load × (1 + reps / 30)`. It includes positive loads for 2–10 reps. For example, `80 lb × 8` estimates about `101.3 lb`. A separately logged `90 lb × 1` remains a `90 lb` single. This trend uses the original recorded sets regardless of any technique or effort reviews on Home. Use estimates to track the same exercise over time. See [a published comparison of prediction equations](https://revistas.rcaap.pt/motricidade/article/download/2948/4846/15810) for the Epley equation context.

## History units, variants, and invalid records

- Compare and calculate using kilograms as the normalized mass; [NIST defines 1 avoirdupois lb as exactly 0.45359237 kg](https://www.nist.gov/system/files/documents/2024/01/14/NIST%20HB%2044%202024%20Appendix%20C%20General%20Tables%20of%20Units%20of%20Measurement.pdf). Keep the original numerical load and unit for display and calculation provenance. Do not rewrite saved values or round inputs/results until display.
- Existing history stores weights in pounds and does not have a unit field. The strict legacy adapter explicitly tags them as lb. Future entry of kilograms requires an explicit new unit in source data; this prototype does not add kg input or a database field.
- Use case-insensitive, whitespace-normalized exercise names as prototype keys. “Bench Press” and “ bench  press ” group together; “Paused Bench Press” and “Machine Bench Press” remain separate. Different equipment or variants logged under an identical name cannot be distinguished from old records. Use distinct names for them for now; eventual stable exercise IDs may improve this without renaming history automatically.
- Accept valid zero external load as a logged set, but never manufacture an estimate from it. Reject negative or nonfinite load, nonpositive reps, blank name, invalid session/date, and estimates that cannot be represented as a finite positive value. The legacy adapter also skips malformed JSON and missing or nonnumeric weight/reps instead of defaulting missing weight to zero. It does not rewrite or delete those records.
- Sort by the original stored session time (epoch milliseconds), oldest first, with session ID as the deterministic tie-breaker. Retain separate sessions on the same day. Equal strength values retain the first observation in that stable sequence.

## Using the read-only view

Choose **Chart** on a workout or open **Strength history** to choose from all exercises with saved sets, including custom names. Back returns to the workout list or the exercise picker where you started. You can use these charts without a profile or exercise catalog.

Below the graph, expand **Records by rep count** to check your heaviest single and other rep records for a weighted exercise. The session list starts newest first. Switching the list order leaves the graph in chronological order. Each session shows the original load, unit, reps, date and time when known. A session number distinguishes entries from the same day.

Unreadable or incomplete sets are omitted from this view without changing the database. If all saved strength data is missing or unreadable, the view explains why nothing is shown. A storage error has a retry, which only reloads completed rows. If a workout save is in progress, the view waits for it before showing a new snapshot and retains the selected exercise when it can. Return to workout history via the Back button, or select Track to leave Strength history.

The calculator, chart model and text formatting are covered by JVM tests. Compilation of Android test code does not establish a passing device run. See [Testing and evidence](testing.md) for the verification boundaries and [Build and update](build-and-update.md) for safe in-place update steps.

## Reading the chart

The graph opens on the latest 12 sessions. Each horizontal step is one session, regardless of the days between workouts. **Older** and **Newer** move through longer histories, with one shared session at each page boundary. **All** puts every session on one chart. **Recent** returns to the latest page. Each metric keeps the same vertical scale across pages.

- Select **Weight**, **Reps** or **Est. 1RM** to see the best result in each workout. The estimate option appears once you have a qualifying set. Gaps show sessions without an estimate.
- Tap a dot or the star to open that workout in **History → Calendar**. The calendar highlights the exact workout, even if you logged several on the same day.
- Drag across the graph or use the arrows to inspect the date, value and source set. **View in calendar** opens the selected session. One session gives you a starting point. A second measurement lets you see a change.
- The star marks the first session to reach your all-time record for the selected metric. Tap **Personal record** to select it, even if it falls outside the current page. If you have an earlier measurement, selecting the record also shows the change from that first result.

## Cardio charts

In **Cardio → Cardio history**, tap **Chart** on a saved activity. Treadmill, outdoor runs, outdoor walks and stairs have separate histories. Each activity tracks the longest duration. Stairs also show the most floors and highest average floors per minute. The other activities show the longest distance and fastest average pace across all distances. A lower pace is faster.

The graph converts miles and kilometres into the latest saved unit for that activity before comparing records. The session detail preserves the original entry. Tap a point to see the saved activity in the workout calendar. Your in-progress cardio form stays intact.
