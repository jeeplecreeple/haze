#!/usr/bin/env bash
# Installs the APK on the emulator, opens screens and saves a picture of each (CI only).
# The first picture is the real app (the sign-in page, as there's no Spotify login on CI); the
# rest use the made-up demo library: am start --es demo 1 --es screen <name>.
set -uo pipefail
apk=$1
out=$2
pkg=io.github.jeeplecreeple.haze
mkdir -p "$out"

# Every adb call gets a time limit: when the emulator dies, adb would otherwise wait for it forever.
a() { timeout "${LIMIT:-60}" adb "$@"; }
alive() { [ "$(timeout 10 adb get-state 2>/dev/null)" = device ]; }

# A freshly booted emulator often shows "System UI isn't responding" and the like; hide those.
a shell settings put global hide_error_dialogs 1
sleep 25
a shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
a shell input keyevent KEYCODE_HOME

LIMIT=180 a install -r "$apk"
a logcat -c
# Kept running the whole time, so the log survives even if the emulator doesn't.
adb logcat -v time > "$out/logcat-all.txt" 2>/dev/null &
logger=$!

shot() {
    local name=$1
    shift
    a shell am force-stop "$pkg"
    a shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
    a shell am start -W -n "$pkg/haze.android.MainActivity" "$@" >/dev/null
    sleep "${WAIT:-6}"
    a exec-out screencap -p > "$out/$name.png.part"
    if [ -s "$out/$name.png.part" ]; then mv "$out/$name.png.part" "$out/$name.png"; else rm -f "$out/$name.png.part"; fi
}

shot launch
for screen in $(cat "$(dirname "$0")/ci_screens.txt" 2>/dev/null); do
    if ! alive; then
        echo "The emulator stopped before '$screen'; skipping the rest." | tee "$out/emulator-stopped.txt"
        # Whether the machine ran out of memory and killed it.
        sudo dmesg -T 2>/dev/null | grep -iE "out of memory|oom|killed process" | tail -20 >> "$out/emulator-stopped.txt"
        break
    fi
    echo "$screen"
    shot "$screen" --es demo 1 --es screen "$screen"
done

kill "$logger" 2>/dev/null
grep -E "haze|Haze|AndroidRuntime|FATAL|libc|DEBUG" "$out/logcat-all.txt" > "$out/logcat.txt" || true
exit 0
