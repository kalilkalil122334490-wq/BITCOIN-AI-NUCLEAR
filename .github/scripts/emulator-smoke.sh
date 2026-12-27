#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"

mkdir -p emulator-diagnostics
timeout 15s adb devices -l | tee emulator-diagnostics/devices.txt
timeout 30s adb wait-for-device || { echo "ADB device did not become ready"; exit 1; }
echo "SMOKE_STAGE: adb-device-ready"
booted=0
for attempt in $(seq 1 60); do
  if [ "$(timeout 10s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" = "1" ]; then
    booted=1
    break
  fi
  sleep 5
done
echo "SMOKE_STAGE: boot-check-finished booted=$booted"
if [ "$booted" -ne 1 ]; then
  echo "Emulator boot did not complete within 5 minutes"
  exit 1
fi

echo "SMOKE_STAGE: installing-apk"
timeout 90s adb install -r "$APK"
echo "SMOKE_STAGE: apk-installed"
timeout 20s adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
timeout 20s adb shell am force-stop "$PKG"
timeout 30s adb shell am start -n "$ACTIVITY"
echo "SMOKE_STAGE: activity-start-requested"
sleep 20

# Verify the process and foreground activity without UIAutomator.
# UIAutomator's accessibility dump was exhausting the hosted emulator and
# terminating the smoke-test process with exit code 137.
timeout 30s adb shell pidof "$PKG" | tee emulator-diagnostics/app-pid.txt
echo "SMOKE_STAGE: app-process-checked"
timeout 45s adb shell dumpsys activity activities > emulator-diagnostics/activities.txt
echo "SMOKE_STAGE: activity-stack-captured"
if ! grep -Fq "$ACTIVITY" emulator-diagnostics/activities.txt; then
  echo "MainActivity is not present in the activity stack"
  tail -100 emulator-diagnostics/activities.txt
  exit 1
fi

timeout 45s adb logcat -d -t 1500 > emulator-diagnostics/logcat.txt
echo "SMOKE_STAGE: logcat-captured"
if grep -E "FATAL EXCEPTION|Process: $PKG" emulator-diagnostics/logcat.txt; then
  echo "App crashed during emulator startup"
  exit 1
fi

timeout 45s adb exec-out screencap -p > emulator-diagnostics/home-screen.png
echo "SMOKE_STAGE: screenshot-captured"
if [ ! -s emulator-diagnostics/home-screen.png ]; then
  echo "Home screen capture is empty"
  exit 1
fi

echo "EMULATOR_SMOKE_TEST_PASSED"
