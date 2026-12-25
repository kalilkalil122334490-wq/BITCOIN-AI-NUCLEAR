#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"
DIAG="emulator-diagnostics"

mkdir -p "$DIAG"

# Every ADB operation gets a hard deadline. A dead or unresponsive emulator
# must fail with diagnostics instead of consuming the entire Actions job.
adb_t() {
  local seconds="$1"
  shift
  timeout --foreground "${seconds}s" adb "$@"
}

adb_t 20 devices -l | tee "$DIAG/devices.txt"
adb_t 45 wait-for-device
timeout 45s bash -c 'until [ "$(timeout 8s adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = "1" ]; do sleep 2; done'
adb_t 120 install -r "$APK" 2>&1 | tee "$DIAG/install.txt"
adb_t 20 shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>&1 | tee "$DIAG/notification-permission.txt" || true
adb_t 20 shell am force-stop "$PKG"

# Do not use am start -W: Android may accept the launch while still rendering.
adb_t 30 shell am start -n "$ACTIVITY" 2>&1 | tee "$DIAG/activity-start.txt"
sleep 45

dump_ok=0
for attempt in 1 2 3 4 5 6; do
  {
    echo "UI dump attempt $attempt"
    adb_t 35 shell uiautomator dump --compressed /data/local/tmp/window.xml
    adb_t 20 pull /data/local/tmp/window.xml "$DIAG/window.xml"
  } >> "$DIAG/ui-dump.log" 2>&1 || true
  if [ -s "$DIAG/window.xml" ]; then
    if grep -Fq "BITCOIN AI NUCLEAR" "$DIAG/window.xml"; then
      dump_ok=1
      break
    fi
    cp "$DIAG/window.xml" "$DIAG/window-attempt-$attempt.xml"
  fi
  sleep 10
done

adb_t 30 logcat -d -t 6000 > "$DIAG/logcat.txt" || true
adb_t 20 shell dumpsys activity activities > "$DIAG/activities.txt" || true
adb_t 20 shell dumpsys cpuinfo > "$DIAG/cpuinfo.txt" || true
adb_t 20 shell dumpsys meminfo "$PKG" > "$DIAG/app-meminfo.txt" || true
adb_t 20 exec-out screencap -p > "$DIAG/screen.png" || true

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

# Open the independent trades/recommendations screen and verify its content.
# Locate the journal control from the rendered UI instead of assuming a
# fixed emulator resolution or button position.
tap_xy="$(python3 - "$DIAG/window.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for node in root.iter("node"):
    text = node.attrib.get("text", "")
    desc = node.attrib.get("content-desc", "")
    if "الصفقات والتوصيات" in text or "الصفقات والتوصيات" in desc:
        bounds = node.attrib.get("bounds", "")
        m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print(f"{(x1+x2)//2} {(y1+y2)//2}")
            break
PY
)"
if [ -z "$tap_xy" ]; then
  echo "Could not locate the trades/recommendations control in the startup UI" | tee "$DIAG/failure.txt"
  cat "$DIAG/window.xml"
  exit 1
fi
read -r tap_x tap_y <<< "$tap_xy"
echo "Trade journal tap coordinates: $tap_x $tap_y" | tee "$DIAG/trade-tap.txt"
adb_t 20 shell input tap "$tap_x" "$tap_y"
sleep 3
# Capture the post-interaction state before retrying, so a crash or navigation
# failure is preserved rather than overwritten by a later recovery attempt.
adb_t 20 shell dumpsys activity activities > "$DIAG/trade-activities.txt" || true
adb_t 20 exec-out screencap -p > "$DIAG/trade-screen.png" || true
{
  echo "Trade journal UI dump after first tap"
  adb_t 35 shell uiautomator dump --compressed /data/local/tmp/trade-window.xml
  adb_t 20 pull /data/local/tmp/trade-window.xml "$DIAG/trade-window.xml"
} >> "$DIAG/ui-dump.log" 2>&1
if ! grep -Fq "الصفقات والتوصيات" "$DIAG/trade-window.xml"; then
  echo "Retrying trade journal control tap" | tee -a "$DIAG/trade-tap.txt"
  adb_t 20 shell input tap "$tap_x" "$tap_y"
  sleep 3
  {
    echo "Trade journal UI dump after retry"
    adb_t 35 shell uiautomator dump --compressed /data/local/tmp/trade-window-retry.xml
    adb_t 20 pull /data/local/tmp/trade-window-retry.xml "$DIAG/trade-window-retry.xml"
  } >> "$DIAG/ui-dump.log" 2>&1 || true
  if [ -s "$DIAG/trade-window-retry.xml" ]; then
    cp "$DIAG/trade-window-retry.xml" "$DIAG/trade-window.xml"
  fi
fi
adb_t 30 logcat -d -t 8000 > "$DIAG/logcat-post-tap.txt" || true
adb_t 20 shell dumpsys activity activities > "$DIAG/activities-post-tap.txt" || true

# The journal is taller than one emulator viewport. Scroll to expose history.
adb_t 20 shell input swipe 540 1660 540 620 550
sleep 2
{
  echo "Trade journal UI dump after scrolling to history"
  adb_t 35 shell uiautomator dump --compressed /data/local/tmp/trade-window-scrolled.xml
  adb_t 20 pull /data/local/tmp/trade-window-scrolled.xml "$DIAG/trade-window-scrolled.xml"
} >> "$DIAG/ui-dump.log" 2>&1
if [ -s "$DIAG/trade-window-scrolled.xml" ]; then
  cp "$DIAG/trade-window-scrolled.xml" "$DIAG/trade-window.xml"
fi

for expected in "الصفقات والتوصيات" "التوصيات المعلقة" "لا توجد خطة مباشرة صالحة حالياً لهذا السوق." "السجل السابق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100" "WAIT"; do
  if ! grep -Fq "$expected" "$DIAG/trade-window.xml"; then
    echo "Missing expected trade-journal UI text: $expected" | tee "$DIAG/failure.txt"
    cat "$DIAG/trade-window.xml" || true
    exit 1
  fi
done

adb_t 30 logcat -d -t 6000 > "$DIAG/logcat.txt" || true
if grep -E "FATAL EXCEPTION.*$PKG|Process: $PKG" "$DIAG/logcat.txt"; then
  echo "App process crash detected during trade journal UI test" | tee "$DIAG/failure.txt"
  exit 1
fi

echo "EMULATOR_SMOKE_TEST_PASSED"
