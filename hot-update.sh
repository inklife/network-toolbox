#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 2 || ! -f "$2" ]]; then
    echo "用法: $0 ADB设备序列号 扩展文件" >&2
    exit 2
fi
serial="$1"
file="$2"
uri=content://cn.local.networktoolbox.updates
token=$(openssl rand -hex 16)
adb -s "$serial" shell content write --uri "$uri/$token" < "$file"
result=$(adb -s "$serial" shell content call --uri "$uri" --method apply --arg "$token")
printf '%s\n' "$result"
[[ "$result" == *"ok=true"* ]]
