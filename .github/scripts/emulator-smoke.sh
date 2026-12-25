#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"
DIAG="emulator-diagnostics"

mkdir -p "$DIAG"
adb devices -l | tee "$DIAG/devices.txt"
adb wait-for-device
adb shell getprop sys.boot_completed | grep -q "1"
adb install -r "$APK" 2>&1 | tee "$DIAG/install.txt"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>&1 | tee "$DIAG/notification-permission.txt" || true
adb shell am force-stop "$PKG"
adb shell am start -W -n "$ACTIVITY" 2>&1 | tee "$DIAG/activity-start.txt"
sleep 25

adb logcat -d -t 4000 > "$DIAG/logcat.txt"
if grep -E "FATAL EXCEPTION|Process: $PKG" "$DIAG/logcat.txt"; then
  echo "App crashed during emulator startup" | tee "$DIAG/failure.txt"
  exit 1
fi

# UIAutomator can be slow on a cold API 35 emulator. Retry and preserve its
# stdout/stderr so a failure is diagnosable instead of silently losing the dump.
dump_ok=0
for attempt in 1 2 3 4 5; do
  {
    echo "UI dump attempt $attempt"
    timeout 25s adb shell uiautomator dump --compressed /data/local/tmp/window.xml
    timeout 15s adb pull /data/local/tmp/window.xml "$DIAG/window.xml"
  } >> "$DIAG/ui-dump.log" 2>&1 || true
  if [ -s "$DIAG/window.xml" ]; then
    dump_ok=1
    break
  fi
  sleep 3
done

if [ "$dump_ok" -ne 1 ]; then
  adb shell dumpsys activity activities > "$DIAG/activities.txt" || true
  echo "Unable to capture UI hierarchy after five attempts" | tee "$DIAG/failure.txt"
  cat "$DIAG/ui-dump.log" || true
  exit 1
fi

for expected in "BITCOIN AI NUCLEAR" "اختر السوق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100"; do
  if ! grep -Fq "$expected" "$DIAG/window.xml"; then
    echo "Missing expected startup UI text: $expected" | tee "$DIAG/failure.txt"
    cat "$DIAG/window.xml"
    adb shell dumpsys activity activities > "$DIAG/activities.txt" || true
    exit 1
  fi
done

echo "EMULATOR_SMOKE_TEST_PASSED"
