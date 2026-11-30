#!/bin/bash
# Demo-mode screenshots on the emulator: Today and Sleep, dark then light. Not for main.
set -x
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
mkdir -p shots
size=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); w=${size%x*}; h=${size#*x}
shoot() { adb exec-out screencap -p > "shots/$1.png"; }
scroll() { adb shell input swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 4)) 800; sleep 2; }
tap() {
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null
  b=$(adb shell cat /data/local/tmp/ui.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"$1" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ')
  set -- $b
  [ -n "$4" ] && adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
  sleep 3
}
for theme in dark light; do
  if [ $theme = dark ]; then adb shell cmd uimode night yes; else adb shell cmd uimode night no; fi
  adb shell am force-stop dev.heartline
  adb shell am start -n dev.heartline/.MainActivity --ez demo true
  sleep 12
  for i in 1 2 3 4; do shoot today-$theme-$i; scroll; done
  adb shell am force-stop dev.heartline
  adb shell am start -n dev.heartline/.MainActivity --ez demo true
  sleep 10
  tap "Sleep"
  for i in 1 2 3 4 5 6 7 8 9 10 11 12; do shoot sleep-$theme-$i; scroll; done
done
ls -la shots
