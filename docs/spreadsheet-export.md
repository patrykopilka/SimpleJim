# Export spreadsheets

Open **More → Export spreadsheets** to save the current history for analysis in a spreadsheet app. Use [Backup and restore](backup.md) to move data between phones or recover it later. SimpleJim cannot restore a CSV.

**Choose a private folder.** Anyone who can read these files can see the exported history and weight. A backup password does not encrypt CSVs. A folder managed by another app may sync elsewhere.

1. Finish any pending saves or recovery on Home. Tap **Choose folder and export**.
2. Select a folder in Android and allow access. Cancelling the picker leaves your files alone.
3. Wait for the folder name and data row counts. Open that new folder in your file manager. Each export gets its own dated folder, even if you export twice in a minute.
4. Open a CSV in your spreadsheet app. If asked, choose UTF-8, comma as the column separator, double quotes around text and a decimal point for numbers. Widen columns or show more decimal places if the app rounds a value on screen.

| File | What each row means |
| --- | --- |
| `sets.csv` | One completed set. Group by workout ID, then exercise number and set number. The exercise name is the one recorded at the time. A load of zero stays zero. Current strength loads use pounds. |
| `cardio.csv` | One saved outdoor run, outdoor walk, treadmill or stair session. Duration is in seconds. Distance uses the entered miles or kilometres. Incline uses percent. Stairs have a floor count and optional machine level. |
| `bodyweight.csv` | The current profile weight in pounds or kilograms, if recorded. The measurement date stays blank because the app has no dated weight log yet. A missing weight gives a header only. An unusable weight or missing unit also gives a warning. |

The first row contains column names. Amounts and units occupy separate columns. Dates use the recorded day and zone. A date entered without a time has a blank time cell. Blank cells also cover measurements that do not apply. Text that looks like a formula gets a leading apostrophe.

The files reflect saved edits and Undo. They leave out drafts, deleted entries, old versions, notes, recovery data and other profile fields. An incomplete workout contributes its readable sets. Incomplete cardio keeps its date and activity without unreliable measurements. Check the warning counts, including workouts with no readable sets.

If saving or checking fails, some files may remain in the new folder. Check access and free space, then try again. SimpleJim does not reuse the export destination, change the backup folder or rotate old exports. Remove unwanted exports yourself.
