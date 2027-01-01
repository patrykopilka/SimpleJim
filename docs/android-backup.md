# Android system backup

Keep using the folder you chose in SimpleJim. Android schedules its own cloud copies and has a [25 MB per-app limit](https://developer.android.com/identity/data/autobackup). A successful folder backup does not guarantee a cloud copy.

Only the release app on Android 9 or newer can take part. Android must report that it encrypts the backup on the phone. SimpleJim Test, local debug builds and Android 8 have system backup disabled. SimpleJim has no internet permission.

Android may copy one file, `filesDir/cloud/latest.simplejim`. The database, raw preferences, temporary files, folder access and remembered password stay on the original phone. If you protected the file with a password, keep that password somewhere safe. You still need it to open the file on a new phone.

## How the checks work

- Android 9–11 uses `backup_rules.xml` with `requireFlags="clientSideEncryption"`. The default rules for older phones exclude every storage domain.
- Android 12 and newer uses `data_extraction_rules.xml` with `disableIfNoEncryptionCapabilities="true"`. Separate rules exclude every domain from direct device transfers, including on [phones where disabling cloud backup alone still allows transfers](https://developer.android.com/about/versions/12/behavior-changes-12#backup-restore).
- `CloudBackupAgent` requires the encryption flag and rejects transfers to another device even if the transport reports both. Android applies its [file selection and restore rules](https://developer.android.com/identity/data/autobackup) to the single archive. A restore during installation can place that file back in the app’s private folder. No database files are restored directly.

## How to verify

Run `./gradlew :app:testDebugUnitTest :app:checkReleaseOffline :app:assemblePreview :app:assembleRelease`. `AndroidBackupRulesTest` checks the versioned rules, allowed file and transport flags. The preview APK must still pass the existing disabled-backup check in `.github/scripts/check_preview.py`.

For an end-to-end check, use a disposable release installation and invented records. Enable Android backup with a screen lock, save a backup, and wait for the system to record a cloud copy. On a fresh installation restored from that copy, verify that only the archive arrives. Check that a password-protected archive still asks for the password and that local folder access must be selected again. Repeat with a transfer between devices to verify that no app files arrive through that route.
