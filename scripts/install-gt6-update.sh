#!/usr/bin/env bash
# Install an in-place update after the previous bounded mirror session finishes.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Usage: install-gt6-update.sh IP:port [--speed-trial]}
case "${2:-}" in
    "") apk=build/BMW-Screen.apk ;;
    --speed-trial) apk=build/BMW-Screen-speed-trial.apk ;;
    *) exit 2 ;;
esac
[[ -s $apk ]]
gt6_adb() { "${ADB:-adb}" -s "$serial" "$@"; }
app_visible() {
    gt6_adb shell 'dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity"' |
        grep -q 'io.github.lif0.ambientdash/.ClockActivity'
}
[[ $(gt6_adb shell getprop ro.product.model) == GT6-CAR ]]
[[ $(gt6_adb shell getprop ro.build.display.id) == GT6-EAU-T16.00.050-userdebug-20260912.155629 ]]
gt6_adb shell 'dumpsys package io.github.lif0.ambientdash | grep -E "versionName=|READ_LOGS:"'
# Pause this app first. Its two stop routines must have time to finish.
if app_visible; then
    gt6_adb shell input keyevent KEYCODE_HOME
fi
sleep 5
if app_visible; then echo "BMW Screen still active, update deferred" >&2; exit 1; fi
gt6_adb install -r "$apk"
gt6_adb shell date +%s
gt6_adb shell 'dumpsys package io.github.lif0.ambientdash | grep -E "versionName=|versionCode=|READ_LOGS:|POST_NOTIFICATIONS: granted"'
gt6_adb shell 'am start -W -n io.github.lif0.ambientdash/.ClockActivity | grep -E "Status:|Activity:"; sleep 3; dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -2; pidof io.github.lif0.ambientdash'
