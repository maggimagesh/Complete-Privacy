#!/usr/bin/env bash
# Runs Complete Privacy's emulator tests on a booted Android emulator (CI: Android 13 and Android 15).
#
#  1. Installs the app, its tests and the fake recorder app (tests only).
#  2. Switches on what a user would: notifications and Usage access.
#  3. Runs the guard tests: switch on, catch the fake recorder, name it, log, apps list, tile.
#  4. Restarts the emulator and checks the guard came back and still catches the mic.
#
# am instrument is used instead of Gradle's connectedAndroidTest, which uninstalls the app at the end.
set -uo pipefail

APP=app/build/outputs/apk/debug/app-debug.apk
TESTS=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
RECORDER=fakerecorder/build/outputs/apk/debug/fakerecorder-debug.apk
RUNNER=com.completeprivacy.test/androidx.test.runner.AndroidJUnitRunner
OUT=emulator-results
mkdir -p "$OUT"
FAILED=()

step() { echo; echo "=== $* ==="; }

wait_for_boot() {
  adb wait-for-device
  for _ in $(seq 1 120); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && return 0
    sleep 2
  done
  echo "Emulator did not finish booting"; return 1
}

screen_awake() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
}

run() { # name, test class (or class#method)
  local name=$1 cls=$2
  step "Tests: $name"
  adb shell am instrument -w -e class "$cls" "$RUNNER" 2>&1 | tee "$OUT/$name.txt"
  if grep -q "^OK (" "$OUT/$name.txt" && ! grep -q "FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed" "$OUT/$name.txt"; then
    echo "PASSED: $name"
  else
    echo "::error title=Emulator tests::$name failed (see $OUT/$name.txt)"
    FAILED+=("$name")
    adb exec-out screencap -p > "$OUT/$name-screen.png" 2>/dev/null || true
  fi
}

step "Phone"
wait_for_boot
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "Android API $API"
adb shell settings put system screen_off_timeout 1800000
adb shell settings put global hide_error_dialogs 1
screen_awake

step "Install"
adb install -r "$APP"
adb install -r "$TESTS"
adb install -r -g "$RECORDER"

step "Switch on what the app asks for"
adb shell pm grant com.completeprivacy android.permission.POST_NOTIFICATIONS
adb shell appops set com.completeprivacy GET_USAGE_STATS allow
adb logcat -c

run guard com.completeprivacy.e2e.GuardTest

step "Restart with the guard on"
adb reboot
sleep 10
wait_for_boot
sleep 25 # let Android deliver "boot completed" to apps
screen_awake
adb shell dumpsys activity services com.completeprivacy | tee "$OUT/services-after-restart.txt" | head -20
run restart com.completeprivacy.e2e.RestartTest

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true

step "Summary"
if [ ${#FAILED[@]} -eq 0 ]; then
  echo "All emulator tests passed on API $API."
else
  echo "Failed on API $API: ${FAILED[*]}"
  exit 1
fi
