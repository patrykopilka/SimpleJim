# Strength history calculations

SimpleJim 1.2.0 includes a read-only view at **History → Strength history → exercise**. It queries the completed strength rows, not the current draft. It does not persist new metrics, change the Room schema, add bodyweight, or update existing data. A workout repeated into Track does not appear until it is saved.

## Optional strength dashboard

With a local reference catalog, **Home** estimates strength for ten muscle groups. Set a profile with age, bodyweight in lb or kg, and sex. Without a profile the chart uses the overall standards for the selected sex. The public checkout includes the scoring code and synthetic tests. The private reference tables are excluded.

The chart uses logged singles and the Epley estimate described below for weighted lifts. Use total load including the bar for barbell lifts and the weight of one dumbbell for dumbbell exercises. For bodyweight exercises, a zero external load uses logged reps. Added weight is eligible on singles. Timed exercises require a manual comparison. Unmatched exercises, unreadable sessions and drafts cannot supply ratings.

SimpleJim selects the nearest listed age and bodyweight for the selected sex, choosing the lower value in a tie. For each muscle it averages the best available level from each table. The two lifts can differ. A single available level counts on its own. If both profile values are out of range, the chart uses overall standards. The score is a SimpleJim estimate based on separate comparisons. It does not establish a percentile for a joint age and weight group.

Beginner through Elite span levels 1 to 5. Each comparison below Beginner contributes 0. A missing result leaves a gap. Half levels are preserved. Expand a group to see the sets and scores behind the result.

Choose **1M**, **3M**, **6M**, **1Y** or **5Y** to compare today's bests with those earned through the end of the selected local date. **All** uses the best sets on each group's first rated day. **Now** hides the comparison. The solid green line shows current scores and the dashed blue line shows earlier scores. Both use the current profile because workouts lack historical age and bodyweight. The chart tracks records, so a break from training alone will not lower a score.

## Three separate measures

| Measure | Meaning |
| --- | --- |
| Heaviest logged load | The maximum load from any valid saved set, regardless of rep count. Its source set retains the entered numerical load, entered unit, reps, exercise name and session. |
| Heaviest logged single | The maximum load from a saved one-rep set. An explicitly entered single is not a tested max unless that effort was separately verified; the app does not know whether it was maximal. It is not shown as an estimate. |
| Estimated 1RM history | One estimated point per session when there is a qualifying set; the maximum qualifying estimate in that session. The point retains its source set. A session without an estimate has no estimated point, not zero. |

The provisional prototype uses only the Epley-style formula `estimated load = entered load × (1 + reps / 30)`. The app restricts it to positive loads and 2–10 reps as a product rule. For example, `80 kg × 8` estimates about `101.3 kg`; a separately logged `90 kg × 1` remains a `90 kg` single. A bigger estimate does not mean the estimated weight was ever lifted. The app does not capture exertion, so a set that stops short of a maximum effort is not a validated 1RM test. Use estimates as approximate trends, not training prescriptions or comparisons across distinct exercise variants. See [a published comparison of prediction equations](https://revistas.rcaap.pt/motricidade/article/download/2948/4846/15810) for the Epley equation context.

## Units, variants, and invalid records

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
