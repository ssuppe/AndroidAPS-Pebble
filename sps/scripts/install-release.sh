#!/usr/bin/env bash
# Auto-connect to Pixel over Wireless ADB (LAN or WireGuard) and install the built AAPS release APK.
#
# Usage:
#   ./sps/scripts/install-release.sh [port] [apk_path]
#   APK_PATH=/path/to/app.apk ./sps/scripts/install-release.sh

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
ADB_BIN="${ADB_BIN:-$(command -v adb 2>/dev/null || echo "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}/platform-tools/adb")}"

port=""
apk_path="${APK_PATH:-${REPO_ROOT}/app/build/outputs/apk/full/release/app-full-release.apk}"

if [[ -n "${1:-}" ]]; then
    if [[ "$1" =~ ^[0-9]{4,5}$ ]]; then
        port="$1"
        if [[ -n "${2:-}" ]]; then
            apk_path="$2"
        fi
    else
        apk_path="$1"
    fi
fi

if [[ ! -f "$apk_path" ]]; then
    echo "[-] APK not found: ${apk_path}" >&2
    exit 1
fi

"${SCRIPT_DIR}/wg-adb-connect.sh" connect "${port}"

serial=$("$ADB_BIN" devices | awk 'NR>1 && $2 == "device" && $1 !~ /^emulator-/ {print $1; exit}')
if [[ -z "$serial" ]]; then
    echo "[-] No online hardware ADB device found." >&2
    exit 1
fi

remote_tmp="/data/local/tmp/aaps-full-release.apk"
echo "[*] Pushing $(basename "$apk_path") to ${serial}..."
"$ADB_BIN" -s "$serial" push "$apk_path" "$remote_tmp"

echo "[*] Installing ${remote_tmp} (in-place upgrade)..."
"$ADB_BIN" -s "$serial" shell "pm install -r '${remote_tmp}' && rm -f '${remote_tmp}' || { ret=\$?; rm -f '${remote_tmp}'; exit \$ret; }"

echo "[+] Installed version on ${serial}:"
"$ADB_BIN" -s "$serial" shell dumpsys package info.nightscout.androidaps | grep -E "versionName=|versionCode=" | head -n 2
