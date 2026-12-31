# Install SimpleJim Test on Android

Use **SimpleJim Test** to try a proposed change on Android 8 or newer. Use made-up workouts. Test builds can have bugs. The [backup and restore](backup.md) feature first appears in item 1.4. Keep these tests separate from real history.

If a pull request changes how workouts are stored, try each revision on its own disposable emulator (a virtual phone) until the change is merged. Two revisions can use the same database version but store workouts differently.

## First install

1. Sign in to GitHub in your phone's browser and open the [pull request](https://github.com/patrykopilka/SimpleJim/pulls) you want to try. Only install changes you trust. Signing identifies the test app, but it does not mean someone has reviewed the code.
2. On **Conversation**, find the **github-actions** comment with **Download SimpleJim Test**. Check that its commit starts with the same letters and numbers as the latest commit under **Commits**. Wait for the new link if they differ. Save a screenshot of the comment with the **build number**, **database version** and **schema ID** for your next update. The bot replaces the comment when a new build is ready.
3. Tap **Download SimpleJim Test**. Open **SimpleJim-Test.apk** from your downloads. An APK is the file Android installs. Skip anything marked **unsigned**.
4. If Android asks whether this browser or file manager may install apps, tap **Settings**, enable **Allow from this source** for that app, then go back. Check the name **SimpleJim Test** and tap **Install**. If Android warns that the app is unsafe, stop and report the warning.
5. Tap **Open**. Look for the weight plates with a flask in the middle. On a standard launcher the icon is blue and gold. If you changed the install permission, turn it back off under **Settings → Apps → Special app access → Install unknown apps**.

SimpleJim Test starts with its own empty history. It can sit beside SimpleJim, SimpleJim Local and the old Standards Dev app. Your older apps keep their own workouts. Leave them installed if you want to keep that history.

## Update without losing the test history

Compare the new download comment with the one you saved. The schema ID identifies the layout of the saved data. For a routine phone update, the **build number must be higher** and **both the database version and schema ID must match**.

- Builds 38 and 40 from [PR #39](https://github.com/patrykopilka/SimpleJim/pull/39) both use database version 3 and schema ID `bc0db248a302d96b99cc74d2aa20e746`.
- **If you cannot verify all three details, stop and ask the project owner.** Never move to a lower database version. If the schema ID changes or the database version increases, wait for a tested upgrade from your exact build.

1. Save a sample workout and a run. Start another workout and leave a weight like `102.` with the reps blank. Wait for **Saving draft…** to disappear.
2. Save the new comment, download the APK, open it and tap **Update**.
3. Check the saved workout in **History**, the run in **Cardio** and the unfinished weight in **Track**. Try swiping back from a chart, the calendar and an exercise guide.

**Stop if Android offers a fresh install instead of Update, the update fails or your history won’t open.** Do not uninstall, clear storage or force a downgrade. Keep the app and report both build numbers and the exact error to the project owner. Leave personal details out of screenshots.

## If the link is missing

GitHub requires [sign-in for downloads](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts). Use your browser if a link opens in another app. Builds appear after verification and signing succeed and expire after 30 days. If a build expired, ask for a fresh run. Documentation-only changes normally have no build.

GitHub signs builds from this repository automatically. For a fork (someone else’s copy), a maintainer must review the changes and start signing manually.

For Google's instructions on permissions, see [installing apps from other sources on Pixel](https://support.google.com/pixelphone/answer/7391672?hl=en).
