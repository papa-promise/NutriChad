#!/usr/bin/env bash
set -euo pipefail
capture() {
  local name="$1" theme="$2" mode="$3"
  adb shell pm clear app.nutrichad.debug
  adb shell am instrument -w -e class app.nutrichad.MealGroupsCaptureTest -e theme "$theme" -e mode "$mode" -e capture "$name" app.nutrichad.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "captures/$name.log"
  grep -F 'OK (1 test)' "captures/$name.log"
  adb exec-out run-as app.nutrichad.debug cat "files/meal-groups-$name.png" > "captures/meal-groups-$name.png"
  python3 -c 'from pathlib import Path; import sys; assert Path(sys.argv[1]).read_bytes().startswith(bytes.fromhex("89504e470d0a1a0a"))' "captures/meal-groups-$name.png"
}
capture Gruvbox-ByTime Gruvbox 1
capture Gruvbox-NoGroups Gruvbox 0
capture Polar-Manual Polar 2
capture MaterialYou-Manual Gruvbox 2
