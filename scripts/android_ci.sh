#!/usr/bin/env bash
set -euo pipefail
adb install apk/app-debug.apk
adb install test-apk/app-debug-androidTest.apk
if [[ "${1:-}" != "true" ]]; then
  adb shell am instrument -w com.arena.packopener.test/androidx.test.runner.AndroidJUnitRunner | tee ocr-test.log
  if ! grep -q 'OK (' ocr-test.log; then
    sed -n '1,100p' ocr-test.log | awk '{printf "%s%%0A", $0} END {print ""}' | while IFS= read -r line; do echo "::error::$line"; done
    exit 1
  fi
  python3 scripts/smoke_test.py
fi
python3 scripts/live_flow_test.py
