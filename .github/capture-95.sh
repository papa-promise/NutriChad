#!/usr/bin/env bash
set -euo pipefail
adb shell cmd connectivity airplane-mode enable
adb shell wm size 393x850
adb shell wm density 160
adb shell settings put system font_scale 1.0
adb install app-source/app/build/outputs/apk/debug/app-debug.apk
adb install app-source/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
mkdir -p captures
capture() {
  local name="$1" theme="$2" mode="$3"
  adb shell pm clear app.nutrichad.debug
  adb shell am instrument -w -e class app.nutrichad.MealGroupsCaptureTest -e theme "$theme" -e mode "$mode" -e capture "$name" app.nutrichad.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "captures/$name.log"
  grep -F 'OK (1 test)' "captures/$name.log"
  adb exec-out run-as app.nutrichad.debug cat "files/meal-groups-$name.png" > "captures/meal-groups-$name.png"
  if [[ "$name" != narrow ]]; then
    adb exec-out run-as app.nutrichad.debug cat "files/meal-groups-$name-bounds.txt" > "captures/meal-groups-$name-bounds.txt"
  fi
}
capture manual-amoled AMOLED 2
capture manual-gruvbox Gruvbox 2
capture none-gruvbox Gruvbox 0
if [[ "$1" == after ]]; then
  adb shell wm size 320x850
  adb shell settings put system font_scale 1.6
  capture narrow AMOLED 2
fi
