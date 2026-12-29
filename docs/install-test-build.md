# Install SimpleJim Test on Android

Use **SimpleJim Test** to try a proposed change on Android 8 or newer. You only need your phone. Use made-up workouts. A test build can have bugs, and this version has no export or restore feature.

## First install

1. Sign in to GitHub in your phone's browser and open the [pull request](https://github.com/patrykopilka/SimpleJim/pulls) you want to try. Only install changes you trust. Signing identifies the test app, but it does not mean someone has reviewed the code.
2. On **Conversation**, find the **github-actions** comment with **Download SimpleJim Test**. Check that its commit starts with the same letters and numbers as the latest commit under **Commits**. Wait for the new link if they differ.
3. Tap **Download SimpleJim Test**. Open **SimpleJim-Test.apk** from your downloads. An APK is the file Android installs. Skip anything marked **unsigned**.
4. If Android asks whether this browser or file manager may install apps, tap **Settings**, enable **Allow from this source** for that app, then go back. Check the name **SimpleJim Test** and tap **Install**. If Android warns that the app is unsafe, stop and report the warning.
5. Tap **Open**. Look for the weight plates with a flask in the middle. On a standard launcher the icon is blue and gold. If you changed the install permission, turn it back off under **Settings → Apps → Special app access → Install unknown apps**.

SimpleJim Test starts with its own empty history. It can sit beside SimpleJim, SimpleJim Local and the old Standards Dev app. Your older apps keep their own workouts. Leave them installed if you want to keep that history.

## Update without losing the test history

1. Save a sample workout and a run. Start another workout and leave a weight like `102.` with the reps blank. Wait for **Saving draft…** to disappear.
2. Download a newer build from the next pull request. Choose a higher build number. Open the APK and tap **Update**.
3. Check the saved workout in **History**, the run in **Cardio** and the unfinished weight in **Track**. Try swiping back from a chart, the calendar and an exercise guide.

**Stop if an update fails or Android offers a fresh install instead of Update.** Do not uninstall, clear storage or force a downgrade. Keep the app and report the build number and exact error to the project owner. Leave personal details out of screenshots.

## If the link is missing

GitHub requires [sign-in for downloads](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts). Use your browser if a link opens in another app. Builds appear after verification and signing succeed and expire after 30 days. If a build expired, ask for a fresh run. Documentation-only changes normally have no build.

For Google's instructions on permissions, see [installing apps from other sources on Pixel](https://support.google.com/pixelphone/answer/7391672?hl=en).
