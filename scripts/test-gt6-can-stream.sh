#!/usr/bin/env bash
# Local GT6 diagnostic only. Reads the MCU receive log over ADB; never opens
# ttyHS1 or sends vehicle frames. --capture uses the stock diagnostic UI.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=${1:?Usage: test-gt6-can-stream.sh --offline [logcat ...] | IP:port [--capture]}
mkdir -p build/can-probe
javac --release 8 -d build/can-probe app/src/main/java/io/github/lif0/ambientdash/Gt6{CanStream,Sample,Speed}.java scripts/Gt6CanProbe.java scripts/Gt6SpeedReplay.java scripts/TestGt6CanProbe.java
java -cp build/can-probe io.github.lif0.ambientdash.TestGt6CanProbe
if [[ "$serial" == --offline ]]; then
    shift
    for sample in "$@"; do
        java -cp build/can-probe io.github.lif0.ambientdash.Gt6CanProbe < "$sample"
    done
    exit 0
fi
mode=${2:---listen}
case "$mode" in --capture|--listen) ;; *) exit 2 ;; esac
adb_bin=${ADB:-adb}
gt6_shell() { "$adb_bin" -s "$serial" shell "$@"; }
[[ $(gt6_shell getprop ro.product.model) == GT6-CAR ]]
[[ $(gt6_shell getprop ro.build.display.id) == GT6-EAU-T16.00.050-userdebug-20260912.155629 ]]
# Only start at the current end of logcat, never replay a previous trip.
monitor_gt6() {
    local status
    if gt6_shell 'timeout 32 logcat -b main -T 1 -v epoch -s SerialPortData:D FeedbackActivity:D' |
        java -cp build/can-probe io.github.lif0.ambientdash.Gt6CanProbe; then return 0; else status=${PIPESTATUS[*]}; fi
    case "$status" in '0 0'|'124 0'|'143 0') return 0 ;; *) echo "Monitor failed ($status)" >&2; return 1 ;; esac
}
if [[ "$mode" == --listen ]]; then
    monitor_gt6
    exit $?
fi
[[ $(gt6_shell wm size) == 'Physical size: 1920x720' ]]
[[ $(gt6_shell 'dumpsys window | grep mFocusedApp') == *io.github.lif0.ambientdash/.ClockActivity* ]]
[[ $(gt6_shell 'content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar | grep KSW_COLLECT_CAN_DATA_SWITCH_INDEX') == *keyvalue=0 ]]
monitor_gt6 &
monitor=$!
# Keep start and stop in one bounded device-side session. Do not send taps
# when another activity takes focus. Keep all logs local. No upload action.
gt6_shell '
focused() { dumpsys window | grep mFocusedApp | grep -qF "com.szchoiceway.settings/.FeedbackActivity"; }
active() {
    content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar |
        grep KSW_COLLECT_CAN_DATA_SWITCH_INDEX | grep -q "keyvalue=1$"
}
close_menu() {
    if test "$started" = 1 && active; then
        if focused; then input tap 1310 596; sleep 4; fi
        if active; then echo "CAN1 is still active. Stop it in FeedbackActivity." >&2; return 1; fi
    fi
    if test -n "$layout"; then rm -f "$layout"; fi
    if focused; then input keyevent BACK; sleep 0.6; fi
    if focused; then input keyevent BACK; sleep 0.6; fi
}
trap close_menu EXIT
am start -W -n com.szchoiceway.settings/.FeedbackActivity >/dev/null || exit 1
sleep 0.6
focused || exit 2
input tap 1310 440
sleep 0.5
focused || exit 3
layout=$(mktemp /data/local/tmp/bmw-screen-ui.XXXXXX) || exit 4
uiautomator dump "$layout" >/dev/null || exit 4
grep -qF "com.szchoiceway.settings:id/btnStart" "$layout" || exit 4
grep -qF "com.szchoiceway.settings:id/btnEnd" "$layout" || exit 5
grep -qF "com.szchoiceway.settings:id/chkCan1" "$layout" || exit 6
focused || exit 7
input tap 208 331
sleep 0.3
focused || exit 8
started=1
input tap 595 600
sleep 5
date +%s
ls -lt /sdcard/mlog/CANBus_Log_CAN1_* | head -1
sleep 7
focused || exit 9
input tap 1310 596
sleep 4.5
date +%s
ls -lt /sdcard/mlog/CANBus_Log_CAN1_* | head -1
content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar | grep KSW_COLLECT_CAN_DATA_SWITCH_INDEX | grep "keyvalue=0$" || exit 10
started=0
'
gt6_shell 'dumpsys window | grep mFocusedApp'
wait "$monitor"
