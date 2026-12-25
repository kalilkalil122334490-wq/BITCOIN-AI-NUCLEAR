# Android emulator smoke test

The Android CI workflow calls `.github/scripts/emulator-smoke.sh` as a single command because the emulator-runner action executes each script line separately.

The smoke test waits for the device to finish booting, installs and launches the debug APK, checks for fatal app crashes, and verifies the three-market startup screen. Diagnostic logcat and UI hierarchy files are uploaded even when the smoke test fails.
