#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"

mkdir -p emulator-diagnostics
timeout 15s adb devices -l | tee emulator-diagnostics/devices.txt
timeout 120s adb wait-for-device
booted=0
for attempt in $(seq 1 60); do
  if [ "$(timeout 10s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" = "1" ]; then
    booted=1
    break
  fi
  sleep 5
done
if [ "$booted" -ne 1 ]; then
  echo "Emulator boot did not complete within 5 minutes"
  exit 1
fi

timeout 60s adb install -r "$APK"
timeout 20s adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
timeout 20s adb shell am force-stop "$PKG"
timeout 30s adb shell am start -n "$ACTIVITY"

# Wait for the app's first real window draw, not merely a live process or
# splash-screen ActivityRecord. This catches slow startup and stuck splash UI.
drawn=0
for attempt in $(seq 1 60); do
  timeout 20s adb shell dumpsys activity activities > emulator-diagnostics/activities.txt
  if grep -Eq 'reportedDrawn=true|mReportedDrawn=true' emulator-diagnostics/activities.txt; then
    drawn=1
    break
  fi
  sleep 2
done

# Verify the process and foreground activity without UIAutomator.
# UIAutomator's accessibility dump was exhausting the hosted emulator and
# terminating the smoke-test process with exit code 137.
timeout 20s adb shell pidof "$PKG" | tee emulator-diagnostics/app-pid.txt
if ! grep -Fq "$ACTIVITY" emulator-diagnostics/activities.txt; then
  echo "MainActivity is not present in the activity stack"
  tail -100 emulator-diagnostics/activities.txt
  exit 1
fi
if [ "$drawn" -ne 1 ]; then
  echo "MainActivity never reported its first frame within 120 seconds"
  tail -100 emulator-diagnostics/activities.txt
  timeout 30s adb logcat -d -t 2500 > emulator-diagnostics/logcat.txt
  timeout 30s adb exec-out screencap -p > emulator-diagnostics/home-screen.png || true
  exit 1
fi

timeout 30s adb logcat -d -t 2500 > emulator-diagnostics/logcat.txt
if grep -E "FATAL EXCEPTION|Process: $PKG" emulator-diagnostics/logcat.txt; then
  echo "App crashed during emulator startup"
  exit 1
fi

timeout 30s adb exec-out screencap -p > emulator-diagnostics/home-screen.png
if [ ! -s emulator-diagnostics/home-screen.png ]; then
  echo "Home screen capture is empty"
  exit 1
fi

echo "EMULATOR_SMOKE_TEST_PASSED"
