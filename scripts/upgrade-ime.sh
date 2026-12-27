#!/usr/bin/env bash
# Run only in CI on a disposable emulator with both APKs signed by the same key.
set -eu -o pipefail

installed_version() {
    adb shell dumpsys package dev.neki | sed -nE 's/^[[:space:]]*versionName=([[:alnum:].-]+).*$/\1/p' | sed -n '1p'
}

adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global animator_duration_scale 1.0
adb install app-previous.apk | grep Success
previous=$(installed_version)
test -n "$previous"
adb install app-debug-androidTest.apk | grep Success
timeout 60s adb shell am start -W dev.neki/.MainActivity
for retry in {1..30}; do
    component=$(adb shell ime list -a -s | tr -d '\r' | grep '^dev.neki/' | head -1 || true)
    if [[ -n "$component" ]]; then break; fi
    sleep 1
done
test -n "$component"
adb shell ime enable "$component"
adb shell ime set "$component"
sleep 4
adb shell settings get secure default_input_method | grep -F "$component"
for phase in before after; do
    if [[ $phase == after ]]; then
        adb install -r app-release.apk | grep Success
        current=$(installed_version)
        [[ -n "$current" && "$previous" != "$current" ]]
        timeout 60s adb shell am start -W dev.neki/.MainActivity
        adb shell settings get secure default_input_method | grep -F "$component"
    fi
    echo "::notice::Neki upgrade check — $phase"
    timeout 180s adb shell am instrument -w -r -e scenario "$phase" dev.neki.test/dev.neki.test.KeyboardCheck > "update-$phase.txt"
    if ! grep -Fq "Neki: OK $phase API" "update-$phase.txt"; then
        python3 -c 'import sys; print("::error::" + sys.stdin.read()[-3500:].replace("%","%25").replace("\n","%0A"))' < "update-$phase.txt"
        exit 1
    fi
done
echo "::notice::Neki: in-place update from $previous to $current preserved the selected IME, lower-case preference, English layout, bare macro with undo and Room clipboard"
