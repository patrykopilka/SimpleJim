# Strength history calculations

**Home** scores recent foundational lifts. **History → Strength history → exercise** keeps your personal records and per-session estimates across all completed workouts. Both views exclude drafts.

## Strength dashboard

Open **Home → Set up profile** to enter your age, sex and bodyweight in lb or kg. Home works without the optional exercise catalog. Scores require an adult profile. Under 18, use **View strength history** to track personal progress.

Expand a group to see its lifts, source sets and benchmarks. Use the **Log** button to add a lift to Track. A group without an eligible result shows **Not yet scored** and leaves a gap on the radar.

| Group | Scoring lifts |
| --- | --- |
| Chest | Bench press paused on the chest |
| Back | Overhand pull-up and Pendlay Row starting from the floor |
| Shoulders | Standing barbell overhead press without leg drive |
| Arms | Strict barbell curl against a wall and close-grip bench press |
| Quads | Back squat with hip crease below the top of the knee |
| Glutes and hamstrings | Conventional or sumo deadlift from the floor |

### Reading a score

Home replaces the 0–5 scale with an index. A lift scores `100 × max / expected max`. **100** represents the estimated median for a drug-tested raw competitor of your age, sex and bodyweight. Back, Shoulders and Arms use estimated benchmarks derived from the expected bench press. The index has no percentile interpretation. **Compare** in the optional catalog keeps its original exercise tables.

| Level | Score |
| --- | --- |
| Beginner | Below 50 |
| Novice | 50 to below 70 |
| Intermediate | 70 to below 85 |
| Advanced | 85 to below 100 |
| Competitor | 100 to below 120 |
| Elite | 120 or higher |

Back and Arms each use the geometric mean of their two lift scores. Overall strength gives equal weight to legs (squat and deadlift), push (bench and overhead press) and pull (pull-up and row), using geometric means within and across regions. Arms stays separate. One available lift can carry a pair provisionally. A missing region or more than two substitutions leaves overall strength unscored.

### Which sets count

Enter the total barbell load, the weight of **one** dumbbell or the added load for pull-ups, chin-ups and dips. Home counts both dumbbells and adds current bodyweight to the last three movements. A single uses the total load directly. For 2–10 reps Home averages Epley and Brzycki, `(load × (1 + reps / 30) + load × 36 / (37 − reps)) / 2`. Sets above 10 reps stay in History. Calculations use kilograms and round only for display.

Home matches the saved exercise name independently of the catalog muscle. Bench Press sets already saved when you first open this update count as paused unless excluded in **Review sets**. New Bench Press sets remain in History and Compare. Choose Paused Bench Press for new Chest scores. Shoulder Press, Overhead Press and old Military Press sets count for Shoulders. Bent Over Row and Barbell Row never qualify as Pendlay Row.

Use **Review sets** to confirm technique and effort. **No** excludes that set from scoring while preserving its record. **Reset** clears the review. Mark **Tested to failure** only for a confirmed test. Without that confirmation the score is a lower bound. Sets of 6–10 reps have low confidence.

An eligible direct lift always takes priority. Dumbbell bench, trap or hex bar deadlifts with known handle height and chin-ups can stand in immediately. Low handles use 1.08 and high handles use 1.15. Unknown handle heights never convert. Incline bench, Smith bench, dips, front squats and standing or seated dumbbell presses require calibration. Dumbbell Shoulder Press means standing. Choose Seated Dumbbell Shoulder Press for the seated variation. Home divides the variation max by the conversion ratio.

For calibration, confirm technique and effort for both lifts tested within 28 days of each other. Each daily test selection prefers 1–5 reps. One accepted pair unlocks the listed ratio. Two or more use the median of your variation-to-direct ratios. Deviations above 25% need three consistent pairs on the same side. Each pair expires after 180 days from the later test.

### Comparing dates

Select **1M**, **3M**, **6M**, **1Y** or **5Y** to compare the current score with the selected local date. **All** uses each group's first scored day. **Now** hides the comparison. Solid green marks current results and dashed blue marks earlier results. Earlier scores are estimates using your current profile.

Each date has its own 90-day window. The strongest eligible 1–5 rep set takes precedence over longer sets in that window. If no fresh set remains, Home carries the last winner as **Stale** through day 180. After that, the set expires from scoring. A training break can change your radar, while lifetime records remain available in Strength history.

## Three separate measures in Strength history

| Measure | Meaning |
| --- | --- |
| Heaviest logged load | The maximum load from any valid saved set, regardless of rep count. Its source set retains the entered numerical load, entered unit, reps, exercise name and session. |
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

Choose an exercise to see the heaviest saved set and single, followed by a session trend with each estimate and its original source. The list starts newest first and can switch to oldest first; its underlying calculation remains chronological. The view includes a compact chart above the text trend. The original figures remain in accessible text, so reading the data does not require interpreting color or using gestures. A session without an estimate says **no qualifying set**; it does not display a fabricated zero. The source line includes the entered load, unit and rep count plus the original session date and local time formatted in the device’s locale and time zone. A chronological session number also distinguishes entries with the same displayed time.

Unreadable or incomplete sets are omitted from this view without changing the database. If all saved strength data is missing or unreadable, the view explains why nothing is shown. A storage error has a retry, which only reloads completed rows. If a workout save is in progress, the view waits for it before showing a new snapshot and retains the selected exercise when it can. Return to workout history via the Back button, or select Track to leave Strength history.

The calculator, chart model and text formatting are covered by JVM tests. Compilation of Android test code does not establish a passing device run. See [Testing and evidence](testing.md) for the verification boundaries and [Build and update](build-and-update.md) for safe in-place update steps.

## Follow-on integration plan

1. Verify the combined chart and text on a small phone with font scaling, TalkBack and Android Back. Test loading, empty or corrupted rows, and chronological scroll using synthetic data.
2. If adding an observed-single series or a rep-record history, name it separately from heaviest observed load and the estimated series. Keep unavailable points as gaps rather than zero or implied interpolation. Confirm labels and source sets remain accessible.
3. Consider explicit identifiers, rep PRs, and mixed-unit entry separately. The roadmap still includes the original median-of-three formula estimate, a reps-in-reserve (RIR) input and visible formula spread; none is implemented by this provisional Epley-only slice. Chart number formatting and future bodyweight math should consume the same underlying raw records; they should not be mixed into this calculated milestone.

## Reading the chart

The chart puts the most recent 12 saved sessions in chronological order on two aligned scales: observed heaviest load and provisional estimated 1RM. Session slots are equally spaced (not elapsed-time spacing), both panels share a zero-based kg scale with aligned top, midpoint, and baseline guides for comparison (baseline only for all-zero history), and markers are distinct without color. An estimate does not appear for an ineligible set, and no line implies interpolation anywhere. The text rows beneath the chart retain original units, reps, source date and time, and older sessions; the graphic itself duplicates none of those rows for screen readers. All labels use wrapping Compose text rather than drawn text. This is a per-exercise read-only chart, not an always-visible Dashboard chart, an observed-single series, or a running PR envelope. Device checks remain needed for light/dark contrast, narrow screens, large font scaling, and TalkBack reading order.
