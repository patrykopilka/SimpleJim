#!/usr/bin/env bash
# Run the APKs built by Android verification on a new, disposable AVD only.
set -euo pipefail

export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
image="system-images;android-36;default;x86_64"
port=5582
serial="emulator-$port"
logs=app/build/device-tests
mkdir -p "$logs"
adb start-server
if adb devices | awk '{print $1}' | grep -Fxq "$serial"; then
  echo "$serial is already in use. Refusing to touch an existing emulator." >&2
  exit 1
fi

ANDROID_AVD_HOME=$(mktemp -d)
export ANDROID_AVD_HOME
name="SimpleJim_$(basename "$ANDROID_AVD_HOME" | tr -d '.')"
function cleanupDeviceTests() {
  if [[ -n "${emulator_pid:-}" ]]; then
    kill "$emulator_pid" 2>/dev/null || true
    wait "$emulator_pid" || true
  fi
  rm -r -- "$ANDROID_AVD_HOME"
}
trap cleanupDeviceTests EXIT
function testDevice() {
  timeout 90s adb -s "$serial" "$@"
}

echo no | avdmanager create avd --name "$name" --package "$image" --device pixel_6
emulator -avd "$name" -port "$port" -accel on -cores 2 -memory 3072 \
  -gpu software -feature -Vulkan -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -camera-front none -camera-back none > "$logs/emulator.log" 2>&1 &
emulator_pid=$!

deadline=$((SECONDS + 300))
until [[ "$(testDevice shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]] &&
      testDevice shell pm path android 2>/dev/null | grep -q '^package:'; do
  if ! kill -0 "$emulator_pid" 2>/dev/null || (( SECONDS >= deadline )); then
    grep -E 'WARNING|ERROR|PANIC|FATAL' "$logs/emulator.log" | tail -30 >&2 || true
    echo "The Android 16 emulator could not boot." >&2
    exit 1
  fi
  sleep 2
done
# Verify ownership even if the chosen port was occupied during startup.
[[ "$(testDevice shell getprop ro.boot.qemu.avd_name | tr -d '\r')" == "$name" ]]
[[ "$(testDevice shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
testDevice shell input keyevent KEYCODE_WAKEUP
testDevice shell wm dismiss-keyguard
testDevice shell svc power stayon true
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  testDevice shell settings put global "$scale" 0
done
testDevice install app/build/outputs/apk/debug/app-debug.apk
testDevice install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# adb can exit successfully even when a test failed. Preserve the runner output
# and check the actual test results before allowing the preview to be signed.
timeout 18m adb -s "$serial" shell am instrument -w -r \
  com.simplejim.tracker.local.test/androidx.test.runner.AndroidJUnitRunner \
  | tee "$logs/instrumentation.log"
python3 -B .github/scripts/check_device_tests.py "$logs/instrumentation.log" \
  | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
