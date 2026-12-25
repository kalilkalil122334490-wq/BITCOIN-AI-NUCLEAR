#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"
DIAG="emulator-diagnostics"

mkdir -p "$DIAG"
adb devices -l | tee "$DIAG/devices.txt"
adb wait-for-device
timeout 30s bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = "1" ]; do sleep 2; done'
adb install -r "$APK" 2>&1 | tee "$DIAG/install.txt"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>&1 | tee "$DIAG/notification-permission.txt" || true
adb shell am force-stop "$PKG"

# Do not use am start -W: on a cold, resource-constrained emulator it can
# time out even though Android has accepted the launch and is still rendering.
adb shell am start -n "$ACTIVITY" 2>&1 | tee "$DIAG/activity-start.txt"
sleep 45

dump_ok=0
for attempt in 1 2 3 4 5 6; do
  {
    echo "UI dump attempt $attempt"
    timeout 30s adb shell uiautomator dump --compressed /data/local/tmp/window.xml
    timeout 15s adb pull /data/local/tmp/window.xml "$DIAG/window.xml"
  } >> "$DIAG/ui-dump.log" 2>&1 || true
  if [ -s "$DIAG/window.xml" ]; then
    if grep -Fq "BITCOIN AI NUCLEAR" "$DIAG/window.xml"; then
      dump_ok=1
      break
    fi
    # A system ANR dialog may temporarily cover the app while the emulator
    # is still recovering. Preserve each hierarchy and allow it to settle.
    cp "$DIAG/window.xml" "$DIAG/window-attempt-$attempt.xml"
  fi
  sleep 10
done

adb logcat -d -t 6000 > "$DIAG/logcat.txt"
adb shell dumpsys activity activities > "$DIAG/activities.txt" || true
adb shell dumpsys cpuinfo > "$DIAG/cpuinfo.txt" || true
adb shell dumpsys meminfo "$PKG" > "$DIAG/app-meminfo.txt" || true
adb exec-out screencap -p > "$DIAG/screen.png" || true

if grep -E "FATAL EXCEPTION.*$PKG|Process: $PKG" "$DIAG/logcat.txt"; then
  echo "App process crash detected during emulator startup" | tee "$DIAG/failure.txt"
  exit 1
fi

if [ "$dump_ok" -ne 1 ]; then
  echo "App startup UI did not become visible after launch and recovery wait" | tee "$DIAG/failure.txt"
  cat "$DIAG/ui-dump.log" || true
  exit 1
fi

for expected in "اختر السوق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100"; do
  if ! grep -Fq "$expected" "$DIAG/window.xml"; then
    echo "Missing expected startup UI text: $expected" | tee "$DIAG/failure.txt"
    cat "$DIAG/window.xml"
    exit 1
  fi
done

# Exercise the independent trades/recommendations screen, not just the dashboard.
# The CI emulator is configured at 1080x1920; tap the center of its visible
# dashboard action and capture a second hierarchy for the trade journal.
adb shell input tap 540 302
sleep 5
{
  echo "Trade journal UI dump"
  timeout 30s adb shell uiautomator dump --compressed /data/local/tmp/trade-window.xml
  timeout 15s adb pull /data/local/tmp/trade-window.xml "$DIAG/trade-window.xml"
} >> "$DIAG/ui-dump.log" 2>&1

for expected in "الصفقات والتوصيات" "التوصيات المباشرة" "التوصيات المعلقة" "السجل السابق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100" "WAIT"; do
  if ! grep -Fq "$expected" "$DIAG/trade-window.xml"; then
    echo "Missing expected trade-journal UI text: $expected" | tee "$DIAG/failure.txt"
    cat "$DIAG/trade-window.xml" || true
    exit 1
  fi
done

adb logcat -d -t 6000 > "$DIAG/logcat.txt"
if grep -E "FATAL EXCEPTION.*$PKG|Process: $PKG" "$DIAG/logcat.txt"; then
  echo "App process crash detected during trade journal UI test" | tee "$DIAG/failure.txt"
  exit 1
fi

echo "EMULATOR_SMOKE_TEST_PASSED"
