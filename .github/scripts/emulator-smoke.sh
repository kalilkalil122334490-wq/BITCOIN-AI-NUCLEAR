#!/usr/bin/env bash
set -Eeuo pipefail

APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.bitcoinainuclear"
ACTIVITY="$PKG/.MainActivity"

mkdir -p emulator-diagnostics
adb devices -l | tee emulator-diagnostics/devices.txt
adb wait-for-device
adb shell getprop sys.boot_completed | grep -q "1"
adb install -r "$APK"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS || true
adb shell am force-stop "$PKG"
adb shell am start -n "$ACTIVITY"
sleep 25

adb logcat -d -t 2500 > emulator-diagnostics/logcat.txt
if grep -E "FATAL EXCEPTION|Process: $PKG" emulator-diagnostics/logcat.txt; then
  echo "App crashed during emulator startup"
  exit 1
fi

adb shell uiautomator dump /data/local/tmp/window.xml
adb pull /data/local/tmp/window.xml emulator-diagnostics/window.xml
for expected in "BITCOIN AI NUCLEAR" "اختر السوق" "Bitcoin / USDT" "US Wall St 30" "US Nas 100"; do
  if ! grep -Fq "$expected" emulator-diagnostics/window.xml; then
    echo "Missing expected startup UI text: $expected"
    cat emulator-diagnostics/window.xml
    exit 1
  fi
done

echo "EMULATOR_SMOKE_TEST_PASSED"
