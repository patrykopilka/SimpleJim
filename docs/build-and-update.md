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

## Choose the right build

| Name | Android package | How to get it |
| --- | --- | --- |
| SimpleJim Test | `com.simplejim.tracker.preview` | [Signed GitHub download](install-test-build.md) |
| SimpleJim Local | `com.simplejim.tracker.local` | Android Studio debug build with the local debug key |
| SimpleJim | `com.simplejim.tracker` | Release build, unsigned here |

Each has its own storage. The old Standards Dev (`com.simplejim.tracker.standardsqa`) and Cardio preview (`com.simplejim.tracker.cardioqa`) packages also remain separate. Keep them installed to retain their histories. Only use made-up data in test builds.

## In Android Studio

For a guided first run with screenshots, follow [First steps in Android Studio](first-steps-in-android-studio.md).

1. Open the repository root, not the legacy nested directory.
2. Select JDK 17 for Gradle. In SDK Manager, select **Show Package Details** and install Android SDK Platform 37.1 and Build-Tools 36.0.0. For the Android 16 checks, use a separate API 36 emulator.
3. Sync the Gradle project. Select the `app` run configuration and a test emulator or Android device.
4. Use **Run** with the debug variant to install **SimpleJim Local**. For updates, follow the signing and migration guidance below.

## Command line

```sh
./gradlew :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
# Optional: builds the instrumentation APK; it does not run its tests.
./gradlew :app:assembleDebugAndroidTest
# Runs instrumentation on a connected disposable emulator or test phone.
./gradlew :app:connectedDebugAndroidTest
```

On Windows, use `gradlew.bat`. The app APK is `app/build/outputs/apk/debug/app-debug.apk`. The instrumentation APK is a separate package for tests, not an app to install for normal use.

## GitHub builds

[Android verification](../.github/workflows/android-verification.yml) runs unit tests in all three modules, builds the app and runs [all device tests on a new Android 16 emulator](testing.md#automatic-android-tests) for app pull requests targeting `main`. Gradle checks every app variant's merged manifest, including permissions from libraries. GitHub also inspects the compiled preview APK. The preview uses the verification run number as its Android version code. Use a new run for a higher number.

[SimpleJim Test](../.github/workflows/sign-test.yml) runs separately after a successful build from this repository. It checks the APK’s package, build number, resources and permissions again before signing and verifying the certificate. The only allowed permission is the app’s own AndroidX receiver permission. The signer runs the workflow and checker from the default branch, without running the contributor’s code.

The bot links the download on the matching open pull request for 30 days. The database version and schema ID come from Room’s generated preview code in `:data`. If Room changes that output format, verification stops until the reader is updated. Follow the [update checklist](install-test-build.md#update-without-losing-the-test-history) before switching builds. To build from `main`, use **Actions → Android verification → Run workflow** and download **SimpleJim-Test.apk** from the following **SimpleJim Test** run.

Forks run verification only. To sign one, a maintainer must review the exact code and build workflow, then choose **Actions → SimpleJim Test → Run workflow** on `main`. Enter the successful verification run ID and the full reviewed head commit SHA. The signer checks both against GitHub. Recheck the changes if the commit moves.

For maintainers, the GitHub environment `simplejim-test` allows only the `main` branch. Its secrets are `PREVIEW_KEYSTORE_BASE64` (base64 PKCS12 file, alias `simplejim-test`) and `PREVIEW_PASSWORD` (store and key password). Keep a private copy outside the project. Never use the real signing key here. A different key breaks updates to existing installations. Check the SHA-256 certificate fingerprint with `apksigner verify --print-certs SimpleJim-Test.apk` against the public fingerprint in the signing workflow.

## Safe in-place update

The original 1.2.0 release used Room schema 2. The current app uses schema 8 with the 1 → 2 draft, 2 → 3 cardio, [3 → 4 structured history](architecture-and-data.md#upgrade-from-version-3), [4 → 5 workout changes](architecture-and-data.md#upgrade-from-version-4), [5 → 6 cardio changes](architecture-and-data.md#upgrade-from-version-5), [6 → 7 cardio time precision](architecture-and-data.md#upgrade-from-version-6) and [7 → 8 settings and backups](architecture-and-data.md#upgrade-from-version-7) migrations. Release metadata still specifies code 4.

No external tables are needed to build or test the app. The optional debug catalog uses `templates.tsv` and `standards.tsv` in the ignored `app/src/debug/assets/private-standards/` directory. The optional `browse.txt` in that folder lists one exact template name per line for the default picker. A missing, empty, duplicate or unknown-name list falls back to the full catalog. The app still uses every table for Compare. Keep all three files and any APK containing them private. Without catalog assets, Home, Quick add and browsing previously logged exercises still work.

Use a dedicated fixture for the checks below. A future release needs separate approval, a higher version code and verified signing continuity.

- Verify a new APK comes from the expected build and is signed with the **same key** as the installed app. A locally built debug APK normally uses that development environment's debug key; it is not necessarily the same as another build's. If Android reports an incompatible signature or the installer does not offer an in-place **Update**, stop. **Do not uninstall or clear app storage.** Ask for the matching build or use a disposable test device.
- Rehearse upgrades from schemas 1, 2, 3, 4, 5, 6 and 7 to 8 on synthetic history. After a conversion from schema 3 or earlier, reopen the app from a stopped process and check Home for recovery warnings. See the [migration protocol](android-smoke.md#test-the-in-place-history-migration-before-upgrading-personal-data) and [data invariants](architecture-and-data.md#database-migration-1--2).
- Install the verified fixture update **over** the matching fixture. Open **History** first and confirm existing sessions are visible. An interrupted edit may not have reached disk; do not force-stop while **Saving draft…** is shown if those recent changes matter.
- Never install an older build over a migrated database. There is no downgrade migration. The new [restore workflow](backup.md) requires a checked SimpleJim file and a separate safety copy. It cannot roll an app back to an older schema.

This repository does not bundle a personal signing key, a store release, or fixture APKs. Normal and fixture APKs have different package IDs. See [testing](testing.md#isolated-fixture) before opening test packages.
