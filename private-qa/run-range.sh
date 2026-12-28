#!/usr/bin/env bash
set -euo pipefail
component=app.nutrichad.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class app.nutrichad.RangeShareCaptureTest "$component" | tee /tmp/instrument.log
mkdir -p private-frames
for name in diary share-menu txt date-picker; do
  adb exec-out run-as app.nutrichad.debug cat "files/qa-$name.png" > "private-frames/$name.png" || true
  if ! file "private-frames/$name.png" | grep 'PNG image data'; then mv "private-frames/$name.png" "private-frames/$name.unavailable"; fi
done
tar -C private-frames -czf - . | openssl cms -encrypt -binary -aes-256-cbc -outform DER -out private-frames.p7m harness/private-qa/holder.pem
grep -F 'OK (1 test)' /tmp/instrument.log
[[ "$(find private-frames -type f -name '*.png' | wc -l)" == 4 ]]
