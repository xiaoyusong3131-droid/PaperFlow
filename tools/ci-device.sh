#!/usr/bin/env bash
set -euo pipefail
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
cd "$(dirname "$0")/.."
: "${PAPERFLOW_DIAGNOSTICS:?Missing diagnostics output directory}"
mkdir -p "$PAPERFLOW_DIAGNOSTICS"
collect_logs() {
  adb logcat -d -t 5000 > "$PAPERFLOW_DIAGNOSTICS/emulator-logcat.txt" 2>&1 || true
  adb shell getprop > "$PAPERFLOW_DIAGNOSTICS/emulator-properties.txt" 2>&1 || true
}
trap collect_logs EXIT
timeout 90 adb wait-for-device
adb logcat -c || true
adb shell getprop ro.build.version.sdk
# Avoid accidentally accepting stale instrumentation XML.
rm -rf app/build/outputs/androidTest-results/connected
gradle --no-daemon --max-workers=2 :app:connectedDebugAndroidTest --console=plain --stacktrace \
  2>&1 | tee "$PAPERFLOW_DIAGNOSTICS/device-test.log"
python3 tools/check-device-reports.py app/build/outputs/androidTest-results
