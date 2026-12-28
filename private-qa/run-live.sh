#!/usr/bin/env bash
set -euo pipefail
component=app.nutrichad.debug.test/androidx.test.runner.AndroidJUnitRunner
if [[ "$1" == 30 ]]; then
  adb shell am instrument -w -e class app.nutrichad.SystemThemeScreenTest "$component" | tee /tmp/instrument.log
  grep -F 'OK (2 tests)' /tmp/instrument.log
  exit
fi
seed='{"android.theme.customization.system_palette":"397f75","android.theme.customization.accent_color":"397f75","android.theme.customization.color_source":"preset","android.theme.customization.theme_style":"TONAL_SPOT"}'
adb shell "settings put secure theme_customization_overlay_packages '$seed'"
adb shell cmd overlay lookup android android:color/system_accent1_200
sleep 5
adb shell am instrument -w -e class app.nutrichad.LivePaletteCaptureTest "$component" | tee /tmp/instrument.log
mkdir -p private-frames
for name in static picker system-a-diary system-a-dialog system-a-android-light system-b-diary system-b-dialog; do
  adb exec-out run-as app.nutrichad.debug cat "files/qa-$name.png" > "private-frames/$name.png" || true
  if ! file "private-frames/$name.png" | grep 'PNG image data'; then mv "private-frames/$name.png" "private-frames/$name.unavailable"; fi
done
tar -C private-frames -czf - . | openssl cms -encrypt -binary -aes-256-cbc -outform DER -out private-frames.p7m harness/private-qa/live-public.pem
grep -F 'OK (1 test)' /tmp/instrument.log
[[ "$(find private-frames -type f -name '*.png' | wc -l)" == 7 ]]
