#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"

mkdir -p emulator-diagnostics
timeout 15s adb devices -l | tee emulator-diagnostics/devices.txt
if ! timeout 120s adb wait-for-device; then
  echo "Emulator did not become available within 120 seconds"
  adb devices -l | tee emulator-diagnostics/devices-timeout.txt || true
  exit 1
fi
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
  timeout 10s adb shell getprop sys.boot_completed > emulator-diagnostics/boot-status.txt 2>&1 || true
  exit 1
fi
timeout 60s adb install -r "$APK"
timeout 20s adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
timeout 20s adb shell am force-stop "$PKG"
timeout 30s adb shell am start -n "$ACTIVITY"
sleep 25

timeout 30s adb logcat -d -t 2500 > emulator-diagnostics/logcat.txt
if grep -E "FATAL EXCEPTION|Process: $PKG" emulator-diagnostics/logcat.txt; then
  echo "App crashed during emulator startup"
  exit 1
fi

timeout 30s adb shell uiautomator dump /data/local/tmp/window.xml
timeout 30s adb pull /data/local/tmp/window.xml emulator-diagnostics/window.xml
for expected in "NUCLEAR" "اختر السوق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100" "فتح شاشة الصفقات والتوصيات"; do
  if ! grep -Fq "$expected" emulator-diagnostics/window.xml; then
    echo "Missing expected startup UI text: $expected"
    cat emulator-diagnostics/window.xml
    exit 1
  fi
done

python3 - <<'PY'
import re
import subprocess
import xml.etree.ElementTree as ET

root = ET.parse("emulator-diagnostics/window.xml").getroot()
target = "فتح شاشة الصفقات والتوصيات"
node = next((n for n in root.iter("node") if n.attrib.get("text") == target), None)
if node is None:
    raise SystemExit("Recommendations button not found in accessibility tree")
bounds = node.attrib.get("bounds", "")
match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds)
if not match:
    raise SystemExit(f"Invalid button bounds: {bounds}")
x1, y1, x2, y2 = map(int, match.groups())
subprocess.run(["timeout", "20s", "adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)], check=True, timeout=25)
PY
sleep 5
timeout 30s adb shell uiautomator dump /data/local/tmp/recommendations.xml
timeout 30s adb pull /data/local/tmp/recommendations.xml emulator-diagnostics/recommendations.xml
for expected in "الصفقات والتوصيات" "التوصيات المباشرة" "التوصيات المعلقة"; do
  if ! grep -Fq "$expected" emulator-diagnostics/recommendations.xml; then
    echo "Missing expected recommendations UI text: $expected"
    cat emulator-diagnostics/recommendations.xml
    exit 1
  fi
done

timeout 20s adb shell input swipe 540 1550 540 450 500
sleep 2
timeout 30s adb shell uiautomator dump /data/local/tmp/journal.xml
timeout 30s adb pull /data/local/tmp/journal.xml emulator-diagnostics/journal.xml
for expected in "السجل السابق" "آخر أحداث الصفقات" "هذه توصيات متابعة فقط"; do
  if ! grep -Fq "$expected" emulator-diagnostics/journal.xml; then
    echo "Missing expected local journal UI text: $expected"
    cat emulator-diagnostics/journal.xml
    exit 1
  fi
done

echo "EMULATOR_SMOKE_TEST_PASSED"
