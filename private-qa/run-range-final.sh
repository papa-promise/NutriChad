#!/usr/bin/env bash
set -euo pipefail
component=app.nutrichad.debug.test/androidx.test.runner.AndroidJUnitRunner
mkdir -p private-frames
for v in standard narrow large; do
  adb shell pm clear app.nutrichad.debug
  if [[ "$v" == standard ]]; then
    adb shell wm size 1080x2340
  else
    adb shell wm size 880x1536
  fi
  if [[ "$v" == large ]]; then adb shell settings put system font_scale 1.6; else adb shell settings put system font_scale 1.0; fi
  adb shell am instrument -w -e class app.nutrichad.RangeShareFinalCaptureTest -e variant "$v" "$component" | tee /tmp/instrument.log
  grep -F 'OK (1 test)' /tmp/instrument.log
  files=("$v")
  if [[ "$v" == standard ]]; then files+=("menu" "dates"); fi
  for name in "${files[@]}"; do
    adb exec-out run-as app.nutrichad.debug cat "files/qa-final-$name.png" > "private-frames/$name.png"
    file "private-frames/$name.png" | grep 'PNG image data'
  done
  tar -C private-frames -czf - . | openssl cms -encrypt -binary -aes-256-cbc -outform DER -out private-frames.p7m harness/private-qa/holder.pem
done
[[ "$(find private-frames -type f -name '*.png' | wc -l)" == 5 ]]
