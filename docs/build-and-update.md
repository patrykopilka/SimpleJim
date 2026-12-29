# Build, install and update SimpleJim

## Toolchain

| Component | Requirement |
| --- | --- |
| Android | Android 8.0+ (API 26 minimum), target Android 16 (API 36), compile SDK 37.1 |
| Android Studio | [Quail 4 (2026.1.4) or newer](https://developer.android.com/build/releases/about-agp#api-level-support) |
| Java | JDK 17 |
| Gradle | 9.6.1 via the **root** checked-in wrapper |
| Android Gradle Plugin | 9.4.1 with built-in Kotlin |
| Kotlin and Compose compiler plugin | 2.5.0 |
| Android SDK Build-Tools | 36.0.0 |
| Compose BOM | 2026.12.00 |
| Room and KSP | Room 2.8.5 with KSP 2.3.16 |

Compose needs SDK 37.1 to compile. You can still install the app on Android 8 and newer. Use [the version catalog](../gradle/libs.versions.toml) for plugin and library versions and [the wrapper properties](../gradle/wrapper/gradle-wrapper.properties) for Gradle. The first build downloads dependencies from the configured repositories. The app itself works offline.

## In Android Studio

1. Open the repository root, not the legacy nested directory.
2. Select JDK 17 for Gradle. In SDK Manager, select **Show Package Details** and install Android SDK Platform 37.1 and Build-Tools 36.0.0. For the Android 16 checks, use a separate API 36 emulator.
3. Sync the Gradle project. Select the `app` run configuration and a test emulator or Android device.
4. Use **Run** for a test installation when it will not overwrite real data with an incompatible build. For any update against existing history, follow the signing and migration guidance below.

## Command line

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
# Optional: builds the instrumentation APK; it does not run its tests.
./gradlew :app:assembleDebugAndroidTest
# Runs instrumentation on a connected disposable emulator or test phone.
./gradlew :app:connectedDebugAndroidTest
```

On Windows, use `gradlew.bat`. The app APK is `app/build/outputs/apk/debug/app-debug.apk`. The instrumentation APK is a separate package for tests, not an app to install for normal use.

## Safe in-place update

The 1.2.0 baseline uses `com.simplejim.tracker`, code 4 and Room schema 2. The current **SimpleJim Standards Dev** build uses `com.simplejim.tracker.standardsqa`, debug code 8 and Room schema 3. It registers both the 1 → 2 draft migration and the 2 → 3 cardio migration. The earlier `com.simplejim.tracker.cardioqa` preview remains a separate installation with its own data. Release metadata still specifies code 4. Do not distribute this preview or install it over a personal copy.

No external tables are needed to build or test the app. The optional debug catalog uses `templates.tsv` and `standards.tsv` in the ignored `app/src/debug/assets/private-standards/` directory. The optional `browse.txt` in that folder lists one exact template name per line for the default picker. A missing, empty, duplicate or unknown-name list falls back to the full catalog. The app still uses every table for Compare. Keep all three files and any APK containing them private. Without catalog assets, Home, Quick add and browsing previously logged exercises still work.

Use a dedicated fixture for the checks below. A future release needs separate approval, a higher version code and verified signing continuity.

- Verify a new APK comes from the expected build and is signed with the **same key** as the installed app. A locally built debug APK normally uses that development environment's debug key; it is not necessarily the same as another build's. If Android reports an incompatible signature or the installer does not offer an in-place **Update**, stop. **Do not uninstall or clear app storage.** Ask for the matching build or use a disposable test device.
- Rehearse 1 → 3, 2 → 3 and machine-only → outdoor updates on synthetic history first. See the [migration protocol](android-smoke.md#test-the-in-place-history-migration-before-upgrading-personal-data) and [data invariants](architecture-and-data.md#database-migration-1--2).
- Install the verified fixture update **over** the matching fixture. Open **History** first and confirm existing sessions are visible. An interrupted edit may not have reached disk; do not force-stop while **Saving draft…** is shown if those recent changes matter.
- Never install an older build over a migrated database. There is no downgrade migration. There is no in-app export/restore workflow yet, and a system backup is not a promised recovery path.

This repository does not bundle a personal signing key, a store release, or fixture APKs. Normal and fixture APKs have different package IDs. See [testing](testing.md#isolated-fixture) before opening test packages.
