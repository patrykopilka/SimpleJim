# First steps in Android Studio

You’ll run **SimpleJim Local** on a virtual phone, then on a real one. Back on the virtual phone, you’ll change one word on the Home screen and change it back. You can do all of this in a practice copy without a GitHub account.

You’ll need an internet connection for the downloads, a phone running Android 8.0 or newer and a USB cable that carries data. Leave the phone unplugged for now.

## 1. Install Android Studio

[Download Android Studio](https://developer.android.com/studio). Use **Quail 4 (2026.1.4) or newer** for [this project’s build tools](build-and-update.md#toolchain). If you already have Studio, check **Help → About** or **Android Studio → About Android Studio** on a Mac.

- **Windows** — Run the downloaded installer.
- **Mac** — Open the disk image and drag Android Studio to Applications.
- **Linux** — Extract the archive. Open a terminal in the extracted `android-studio/bin` folder and run `./studio`.

Open Android Studio and finish the **Standard** setup wizard. Let it download the tools it offers. The [installation guide](https://developer.android.com/studio/install) covers system requirements for each computer.

## 2. Open a practice copy

1. On [SimpleJim’s main branch](https://github.com/patrykopilka/SimpleJim/tree/main), click **Code → Download ZIP**. Extract the whole ZIP into a fresh folder.
2. In Studio, click **Open** on the welcome screen or **File → Open** in an open window.
3. Select the folder where you see `settings.gradle.kts`, `gradlew`, `app`, `data` and `domain` together. There’s another folder called `SimpleJim-main` inside the project. Stay at the level with those five entries.
4. Open the folder. If Studio asks whether to trust the project, confirm only if you recognise the source.

Studio starts a **Gradle sync**. This is how it learns to build the app. The project includes Gradle. If the first sync reports missing tools, install them in step 3 and try again.

## 3. Set up the build tools

The JDK gives Gradle the Java tools it needs. The SDK supplies the Android tools. You only need to set these up once.

1. Open **File → Settings** (**Android Studio → Settings** on Mac). Go to **Build, Execution, Deployment → Build Tools → Gradle**. Under [Gradle JDK](https://developer.android.com/build/jdks), choose **JDK 17**. If it’s missing, choose **Download JDK**, select version **17** and finish the download. Click **OK**.
2. Open **Tools → SDK Manager**. In **SDK Platforms**, tick **Show Package Details** and select **Android SDK Platform 37.1**. The decimal matters.
3. In **SDK Tools**, tick **Show Package Details** again. Select **36.0.0** under **Android SDK Build-Tools**. Make sure **Android SDK Platform-Tools** and **Android Emulator** are selected too. Keep existing versions installed. Click **Apply**, review the licences and finish the installation.
4. Choose **File → Sync Project with Gradle Files**. Wait for the downloads and sync to finish. You can leave suggestions to upgrade the project for later.

Open **View → Tool Windows → Build Variants**. On the `:app` row, select **debug**. In the top toolbar, choose **app** as the run configuration. This combination builds **SimpleJim Local**, which stores its data separately from [SimpleJim Test](install-test-build.md).

## 4. Run on a virtual phone

An **emulator** is a phone that runs in a window on your computer. You’ll use Android 16 on it. The 37.1 package you installed earlier is for compiling the app.

1. Open **View → Tool Windows → Device Manager**. Click **+ → Create Virtual Device**.
2. Pick **Phone → Pixel 6**. Choose a recommended **Android 16 (API 36)** system image for your computer. Download it if prompted, then click **Finish**.
3. Click the play triangle beside the new Pixel in Device Manager. Wait until the Android home screen appears.
4. In Studio’s top toolbar, select the Pixel beside **app**. Click the green **Run ‘app’** triangle. The first build can take a few minutes.

The app should open on **Home**. Look for **Local** just below **SimpleJim**, then **Strength profile**. You can leave the profile empty. Use made-up entries if you try logging a workout.

## 5. Run on your phone

**Check the phone first.** If it already has **SimpleJim Local**, running from Studio could replace that copy. Use a spare phone if you want to keep any data in it or you’re unsure. If Studio reports a signing mismatch or offers to uninstall the app, cancel. Keep the app and its storage intact. See [safe updates](build-and-update.md#safe-in-place-update).

1. On the phone, open **Settings → About phone**. Tap **Build number** seven times and enter your PIN on the phone if prompted. On some phones, **Build number** is under **Software information**.
2. Search Settings for [Developer options](https://developer.android.com/studio/debug/dev-options). Turn on **USB debugging**.
3. Unlock the phone and connect it to your own computer with the USB cable. Approve **Allow USB debugging?** only for a computer you trust.
4. In Studio’s toolbar, switch the device from the Pixel emulator to your phone’s name. Keep **app** and **debug** selected. Click **Run ‘app’**.

Once you see **SimpleJim Local** and **Home** on the real phone, unplug the cable. If you turned on USB debugging for this exercise, turn it off again.

## 6. Change one word and see it

1. In the toolbar, **select the Pixel emulator again**. Keep the phone unplugged.
2. Open **View → Tool Windows → Project**. Change the menu at the top of that panel from **Android** to **Project** to see the actual folders.
3. Open [`app/src/debug/res/values/strings.xml`](../app/src/debug/res/values/strings.xml). Check that the path includes **debug**. Find this line.

   ```xml
   <string name="app_name">SimpleJim Local</string>
   ```

4. Replace only the word `Local` with `Practice`. Leave the brackets and quotes alone.

   ```xml
   <string name="app_name">SimpleJim Practice</string>
   ```

5. Choose **File → Save All**, then click **Run ‘app’** again. On **Home**, look just below **SimpleJim**.

| Before the edit | After running again |
| --- | --- |
| <img src="images/studio-local.png" width="230" alt="Home with Local below SimpleJim"> | <img src="images/studio-practice.png" width="230" alt="Home with Practice below SimpleJim"> |

**Undo the edit.** Replace `Practice` with `Local` in that same file. Save and run again. When **Local** is back on the emulator, you’ve built, changed and restored the app. There’s nothing to upload.

## If you get stuck

| What you see | What to try |
| --- | --- |
| Sync fails or **app** is missing | Check the folder in step 2, then JDK 17 and SDK 37.1 in step 3. Retry the sync. If it still fails, copy the first error from **View → Tool Windows → Build** and remove any personal paths before sharing it. |
| The virtual phone won’t start | Check the [virtual device setup](https://developer.android.com/studio/run/managing-avds) and [hardware acceleration](https://developer.android.com/studio/run/emulator-acceleration) for your computer. Linux uses KVM. |
| The phone is missing or shows **unauthorized** | Unlock it, reconnect with a data cable and check for the debugging prompt. Follow the [device connection guide](https://developer.android.com/studio/run/device) for Windows drivers or Linux permissions. |
| The word hasn’t changed | Check the **debug** file and selected emulator, then click **Run ‘app’** again. Switch the emulator to portrait and dismiss the keyboard so there’s room for the second line. |
