#!/usr/bin/env bash
# Installs the APK on the emulator, opens screens and saves a picture of each (CI only).
# Usage: ci_screens.sh APK OUT [PART PARTS]: with PART and PARTS, only every PARTS-th screen of
# ci_screens.txt, starting at the PART-th, so several emulators can share the list.
# The first picture (part 1, "launch") is the real app: the welcome page, as there's no Spotify
# login on CI. The rest use the made-up demo library: am start --es demo 1 --es screen <name>.
set -uo pipefail
apk=$1
out=$2
part=${3:-1}
parts=${4:-1}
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
adb logcat -v time > "$out/logcat-all-$part.txt" 2>/dev/null &
logger=$!

shot() {
    local name=$1
    shift
    echo "$name"
    a shell am force-stop "$pkg"
    a shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
    a shell am start -W -n "$pkg/haze.android.MainActivity" "$@" >/dev/null
    sleep "${WAIT:-6}"
    a exec-out screencap -p > "$out/$name.png.part"
    if [ -s "$out/$name.png.part" ]; then mv "$out/$name.png.part" "$out/$name.png"; else rm -f "$out/$name.png.part"; fi
}

[ "$part" = 1 ] && shot launch
i=0
for screen in $(cat "$(dirname "$0")/ci_screens.txt" 2>/dev/null); do
    i=$((i + 1))
    [ $(((i - 1) % parts + 1)) = "$part" ] || continue
    if ! alive; then
        echo "The emulator stopped before '$screen'; skipping the rest." | tee "$out/emulator-stopped-$part.txt"
        # Whether the machine ran out of memory and killed it.
        sudo dmesg -T 2>&1 | grep -iE "out of memory|oom|killed process|dmesg" | tail -20 >> "$out/emulator-stopped-$part.txt"
        break
    fi
    shot "$screen" --es demo 1 --es screen "$screen"
done

kill "$logger" 2>/dev/null
grep -E "haze|Haze|AndroidRuntime|FATAL|libc|DEBUG" "$out/logcat-all-$part.txt" > "$out/logcat-$part.txt" || true
exit 0
