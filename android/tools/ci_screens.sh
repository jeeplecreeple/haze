#!/usr/bin/env bash
# Installs the APK on the emulator, opens screens and saves a picture of each (CI only).
# The first picture is the real app (the sign-in page, as there's no Spotify login on CI); the
# rest use the made-up demo library: am start --es demo 1 --es screen <name>.
set -uo pipefail
apk=$1
out=$2
pkg=io.github.jeeplecreeple.haze
mkdir -p "$out"

# A freshly booted emulator often shows "System UI isn't responding" and the like; hide those.
adb shell settings put global hide_error_dialogs 1
sleep 25
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb shell input keyevent KEYCODE_HOME

adb install -r "$apk"
adb logcat -c

shot() {
    local name=$1
    shift
    adb shell am force-stop "$pkg"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
    adb shell am start -W -n "$pkg/haze.android.MainActivity" "$@" >/dev/null
    sleep "${WAIT:-6}"
    adb exec-out screencap -p > "$out/$name.png"
}

shot launch
for screen in $(cat "$(dirname "$0")/ci_screens.txt" 2>/dev/null); do
    shot "$screen" --es demo 1 --es screen "$screen"
done

adb logcat -d -v time > "$out/logcat-all.txt"
grep -E "haze|Haze|AndroidRuntime|FATAL|libc|DEBUG" "$out/logcat-all.txt" > "$out/logcat.txt" || true
