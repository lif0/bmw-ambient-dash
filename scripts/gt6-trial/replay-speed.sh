#!/usr/bin/env bash
# Read existing GT6 buffer only. No UI, device writes or mirror commands.
set -euo pipefail
cd "$(dirname "$0")/../.."
serial=${1:?Specify the connected GT6 serial}
gt6_shell() { "${ADB:-adb}" -s "$serial" shell "$@"; }
[[ $(gt6_shell getprop ro.product.model) == GT6-CAR ]]
[[ $(gt6_shell getprop ro.build.display.id) == GT6-EAU-T16.00.050-userdebug-20260912.155629 ]]
since=$(gt6_shell date +%s)
gt6_shell "logcat -b main -d -v epoch -T $((since-1800)).000 -s SerialPortData:D" |
  java -cp build/can-probe io.github.lif0.ambientdash.Gt6SpeedReplay
