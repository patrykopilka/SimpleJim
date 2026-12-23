# VO₂ max preview

With an adult profile, open **Athlete → VO₂ max**. Each source shows its own provisional result. Recorded all-time bests, last-90-day scores and dated comparisons stay unchanged.

## Two ways to see a projection

- **Watch or lab** — Choose **Add reading**, select the source, enter the relative value in mL/kg/min and set the measurement date. Enter a value from 25 to 60. The preview uses the last 90 days, including the day exactly 90 days ago. Use **Edit reading** to replace or remove the value. Older readings remain editable but stop generating projections.
- **Saved run** — The app uses the latest qualifying outdoor run in the last 90 days. Its entire duration must be exactly 12 minutes and its distance must be 1–2 miles (1.609344–3.218688 km). The run must be marked **All-out effort** in **Review run**. Excluded runs and runs awaiting confirmation are skipped. Changing the review immediately changes eligibility.

One watch or lab reading, its source and its date are stored in the app’s profile preferences. Removing your profile clears the reading. The app derives field estimates directly from history. Neither path creates a workout, modifies a cardio entry or writes an estimated score to the database. See [Android backup behavior](architecture-and-data.md).

## How scores are calculated

The [Cooper study](https://doi.org/10.1001/jama.1968.03140030033008) related 12-minute distance in miles to relative VO₂ max. The [regression and table on page 203](https://bootcampmilitaryfitnessinstitute.com/wp-content/uploads/2013/07/a-means-of-assessing-maximal-oxygen-intake-cooper-1968.pdf#page=3) informed the preview range.

1. For manual input, estimate distance as `0.3138 + 0.0278 × VO₂ max` miles. Convert to kilometres using exactly 1.609344 km per mile. Use the existing running calculation to turn 720 seconds over this distance into a 5K time and running level for the current profile.
2. For a field result, estimate VO₂ max as `(miles − 0.3138) / 0.0278`. Use the original unrounded 5K equivalent and running level from the run. The estimated oxygen value gives no extra credit for that same effort.
3. For each source independently, take the square root of its running level times overall strength from the last 90 days. Without recent overall strength, only the running projection is available. Arms stays outside overall strength.

For example, a 58-year-old man at 217.5 lb with a reading of 42 and recent strength of 90 would see a 26:30 equivalent 5K, a running level of 104 and an athlete rating of 96.8.

The original sample comprised 115 male members of the US Air Force. Accuracy can differ for other groups. [Wearable estimates can have substantial individual error](https://pubmed.ncbi.nlm.nih.gov/35072942/). The combined projection is an app-specific estimate, even with a lab value.
