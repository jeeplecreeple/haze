#!/usr/bin/env bash
# Installs the APK on the emulator, opens screens and saves a picture of each (CI only).
set -uo pipefail
apk=$1
out=$2
pkg=io.github.jeeplecreeple.haze
mkdir -p "$out"
adb install -r "$apk"
adb logcat -c

shot() {
    local name=$1
    shift
    adb shell am force-stop "$pkg"
    adb shell am start -W -n "$pkg/haze.android.MainActivity" "$@" >/dev/null
    sleep "${WAIT:-8}"
    adb exec-out screencap -p > "$out/$name.png"
}

shot launch
for screen in $(cat "$(dirname "$0")/ci_screens.txt" 2>/dev/null); do
    shot "$screen" --es demo "$screen"
done

adb logcat -d -v time > "$out/logcat-all.txt"
grep -E "haze|Haze|AndroidRuntime|FATAL|libc|DEBUG" "$out/logcat-all.txt" > "$out/logcat.txt" || true
