# Back up and restore SimpleJim

Open **More** (the three dots beside Appearance) → **Backup and restore**.

For analysis in a spreadsheet, use [Export spreadsheets](spreadsheet-export.md). Those CSV files are unencrypted and cannot be restored.

## Make a copy

1. For a protected backup, choose **Set password** before selecting a folder. Enter it twice. Keep a separate record of it. **A forgotten password cannot be recovered.** Anyone with an unprotected file can read the history, notes and profile inside it.
2. Tap **Choose folder**. Pick a private folder in Android and allow access. SimpleJim writes a copy right away, reads it back and shows the time of the last checked copy. Android may offer folders managed by other apps. Their storage and sharing rules apply.
3. Leave **Back up automatically** on to copy your data after a completed workout or cardio save, an edit, deletion, Undo, [single-entry restore](workout-guide.md#recently-deleted), expiry cleanup, review or settings change. Each copy includes the strength draft as it stood at that point. For more recent typing use **Back up now**. Finish saving any cardio entry first. Unfinished cardio entries stay in memory.
4. **Send a copy** opens Android’s sharing menu with the last checked file. The app you pick gets read access to a copy of that file. Consider using a protected file and save an extra copy somewhere separate from your phone.

If a copy fails, Home shows a warning. Check free space and folder access, then tap **Retry**. The workout is already saved locally. You can also select the folder again. If Android interrupts a pending automatic copy, SimpleJim tries again on reopening.

SimpleJim keeps the ten newest checked regular copies created by this installation in the selected folder. Changing folders leaves the old folder alone. If you choose it again, SimpleJim resumes the ten-copy limit there after checking the new backup. It leaves files it can no longer identify as its own untouched. Old files keep their original passwords or lack of protection. Look for files ending in `.simplejim`. Separate `simplejim-safety-` files stay until you remove them. Check those files as well when deciding who can access an old folder.

## Restore onto a new or existing installation

1. Finish any recovery shown on Home. Save or clear unfinished cardio entries and finish pending saves or edits. Use a backup you trust.
2. Choose a folder to hold a safety copy. For a protected file, set a password for future backups on this phone first. It can differ from the password for the old file. Retained recovery records require password protection, even after dismissing a warning.
3. Tap **Choose a .simplejim file** or, if offered, **Check Android’s restored copy**. Enter the original file password if asked. SimpleJim checks the whole file in a separate database.
4. Compare the date, workout and cardio counts, draft and recovery information. **Cancel** keeps your current data. **Replace my data** replaces all history, reviews, draft, profile, comparison, VO₂ reading and appearance together. It keeps this installation’s folder, password and automatic backup choices.
5. SimpleJim checks a separate safety copy of the current data before replacement. If that check fails, the data has changed since preview, or the restore transaction fails, the existing records stay in place. On success SimpleJim reopens on Home. Check History, Cardio and Track. To return to the previous data, restore the corresponding safety file.

The file includes retained deleted rows and change history. Restoring a file preserves the original 30-day deadline for deleted activities. Earlier copies made before deletion can still contain a live entry. Expiry does not rewrite existing copies or change their rotation. It excludes local permissions, passwords, temporary recovery inputs and private exercise catalog assets. [Android system backup](android-backup.md) is separate and has its own limits. Keep independent checked copies.
