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

# A freshly booted emulator keeps starting apps for a while and can show "isn't responding" dialogs.
# Wait until the home screen has focus, then close any system dialog left over.
settle() {
  for _ in $(seq 1 30); do
    adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" | grep -qiE "launcher|home" && break
    adb shell input keyevent KEYCODE_HOME
    sleep 2
  done
  sleep 5
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
  adb shell dumpsys window | grep -m1 mCurrentFocus || true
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
settle

step "Install"
adb install -r "$APP"
adb install -r "$TESTS"
adb install -r -g "$RECORDER"

step "Switch on what the app asks for"
adb shell pm grant com.completeprivacy android.permission.POST_NOTIFICATIONS
adb shell appops set com.completeprivacy GET_USAGE_STATS allow
adb logcat -c

run guard com.completeprivacy.e2e.GuardTest

# Android's test runner force-stops the app when a test run ends, and Android sends no "phone restarted"
# message to a force-stopped app. A person always opens the app to switch the guard on, so do that here too.
step "Open the app like a person would"
adb shell am start -W -n com.completeprivacy/.MainActivity
sleep 3
adb shell input keyevent KEYCODE_HOME
adb shell dumpsys package com.completeprivacy | grep -m1 -o "stopped=[a-z]*" || true

step "Restart with the guard on"
adb reboot
sleep 10
wait_for_boot
screen_awake
settle
# Checked from here, not from a test: starting a test run force-stops the app, which would stop the guard.
came_back=no
for _ in $(seq 1 45); do
  if adb shell dumpsys activity services com.completeprivacy | grep -q MicWatchService; then came_back=yes; break; fi
  sleep 2
done
adb shell dumpsys activity services com.completeprivacy > "$OUT/services-after-restart.txt"
adb logcat -d | grep -iE "MicGuard|completeprivacy|ForegroundService" | tail -40 | tee "$OUT/restart-log.txt"
if [ "$came_back" = yes ]; then
  echo "PASSED: the guard came back by itself after the restart"
else
  echo "::error title=Emulator tests::the guard did not come back after the restart (see $OUT/restart-log.txt)"
  FAILED+=("restart-boot")
fi
run restart com.completeprivacy.e2e.RestartTest

adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true

step "Summary"
if [ ${#FAILED[@]} -eq 0 ]; then
  echo "All emulator tests passed on API $API."
else
  echo "Failed on API $API: ${FAILED[*]}"
  exit 1
fi
