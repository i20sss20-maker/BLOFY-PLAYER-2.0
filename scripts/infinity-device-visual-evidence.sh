#!/usr/bin/env bash
set -euo pipefail
mkdir -p visual-evidence
pkg=tv.blofy.player.v2.stream.qa
apk="$(find app/build/outputs/apk/streamCodeDemo -name '*.apk' -type f -print -quit)"
testapk="$(find app/build/outputs/apk/androidTest/streamCodeDemo -name '*.apk' -type f -print -quit)"
test -n "$apk" && test -n "$testapk"
adb install -r "$apk"
adb install -r "$testapk"
adb shell wm size 1920x1080
adb shell wm density 160
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb shell am start -W -n "$pkg/tv.blofy.player.ui.login.SplashActivity"
for i in $(seq 1 30); do
  if adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | grep -Fq 'CodeOnlyLoginActivity'; then break; fi
  sleep 1
done
adb shell dumpsys activity activities > visual-evidence/activity.txt
adb exec-out screencap -p > visual-evidence/login-1920x1080.png
adb shell uiautomator dump /sdcard/infinity-window.xml >/dev/null
adb pull /sdcard/infinity-window.xml visual-evidence/login.xml
grep -Fq 'CodeOnlyLoginActivity' visual-evidence/activity.txt
grep -Fq 'M3U' visual-evidence/login.xml
adb shell input keyevent 19
adb exec-out screencap -p > visual-evidence/login-dpad.png
adb shell dumpsys meminfo "$pkg" > visual-evidence/memory.txt
adb shell am force-stop "$pkg"
runner="$(adb shell pm list instrumentation | tr -d '\r' | sed -n "s/^instrumentation:\([^ ]*\) (target=$pkg)$/\1/p" | head -n1)"
test -n "$runner"
adb shell am instrument -w -r -e class tv.blofy.player.ui.StreamOfflinePlaybackDeviceTest "$runner" | tee visual-evidence/offline-playback.txt
grep -Eq 'OK \([1-9][0-9]* tests?\)' visual-evidence/offline-playback.txt
printf 'offline_media=mp4,ts,hls\nphysical_tv=false\n4k8k_certified=false\nsource_commit=%s\n' "$GITHUB_SHA" > visual-evidence/coverage.txt
