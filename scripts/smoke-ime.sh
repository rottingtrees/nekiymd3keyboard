#!/usr/bin/env bash
set -eo pipefail
diagnose() {
    trap - ERR
    set +e
    echo "::error::IME check failed at line $1"
    {
        adb shell ime list -a -s
        adb shell dumpsys input_method | grep -E 'Shown=|mCurMethodId=|mShowInputRequested=|mInputViewStarted='
        adb logcat -d -b crash -b main -b system | grep -E "AndroidRuntime|dev.neki|Instrumentation" | tail -30
    } | python3 -c 'import sys; print("::error::"+sys.stdin.read().replace("%","%25").replace("\r","%0D").replace("\n","%0A"))'
    exit 1
}
trap 'diagnose "$LINENO"' ERR
apk=app-debug.apk
if [[ -f app-release.apk ]]; then apk=app-release.apk; fi
notice() {
    if [[ ${COMPARE:-0} == 1 || ${BENCH_ONLY:-0} == 1 ]]; then echo "$1"; else echo "::notice::$1"; fi
}
notice "Starting IME checks on $apk"
if [[ "$apk" == app-release.apk && -f app-debug.apk && ${COMPARE:-0} != 1 ]]; then
    # Disposable emulator only. Check package replacement preserves the app sandbox.
    adb install app-debug.apk | grep Success
    adb shell run-as dev.neki touch files-neki-upgrade-test
    adb install -r app-release.apk | grep Success
    adb install -r app-debug.apk | grep Success
    adb shell run-as dev.neki ls files-neki-upgrade-test | grep files-neki-upgrade-test
    adb install -r app-release.apk | grep Success
    notice "Neki: APK replacement preserved private app data"
else
    adb install "$apk" | grep Success
fi
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard || adb shell input keyevent KEYCODE_MENU
adb shell settings put secure show_ime_with_hard_keyboard 1
timeout 60s adb shell am start -W dev.neki/.MainActivity
# PackageManager delivers the IME registration asynchronously after installation.
for attempt in {1..30}; do
    component=$(adb shell ime list -a -s | tr -d '\r' | grep '^dev.neki/' | head -1 || true)
    if [[ -n "$component" ]]; then break; fi
    sleep 1
done
test -n "$component"
adb shell ime enable "$component"
adb shell ime set "$component"
sleep 4
adb shell pidof dev.neki
# Reopen the activity after switching the system IME so onResume sees
# the selected keyboard and the onboarding controls have settled.
adb shell input keyevent KEYCODE_HOME
for attempt in {1..4}; do
    timeout 60s adb shell am start -W dev.neki/.MainActivity
    sleep 2
    adb shell rm -f /sdcard/window.xml
    timeout 40s adb shell uiautomator dump /sdcard/window.xml || continue
    adb exec-out cat /sdcard/window.xml > window.xml || continue
    if coords=$(python3 - <<'PYTHON'
import re, xml.etree.ElementTree as ET
try:
    root = ET.parse('window.xml')
except ET.ParseError as error:
    raise SystemExit(f"Invalid UI dump: {error}")
field = root.find('.//node[@package="dev.neki"][@class="android.widget.EditText"]')
if field is None:
    raise SystemExit("Waiting for Neki test editor")
l,t,r,b = map(int,re.findall(r'-?\d+',field.attrib['bounds']))
if r <= l or b <= t:
    raise SystemExit("Waiting for editor layout")
print((l+r)//2,(t+b)//2)
PYTHON
    ); then break; fi
done
test -n "$coords"
read -r x y <<< "$coords"
adb shell input tap "$x" "$y"
sleep 4
adb shell settings get secure default_input_method | grep -F "$component"
adb shell dumpsys input_method > ime.txt
grep -E 'mInputShown=true|mIsInputViewShown=true|mInputViewStarted=true' ime.txt
adb shell pidof dev.neki
adb logcat -b crash -d > crashes.txt
if grep -Fq 'Process: dev.neki,' crashes.txt; then
    echo "::error::Neki crashed"
    exit 1
fi

notice "Neki: installed and opened $apk"
if [[ -f app-debug-androidTest.apk ]]; then
    if [[ -n "$GITHUB_ACTIONS" ]]; then
        adb shell settings put global animator_duration_scale 1.0
        adb shell settings get global animator_duration_scale | grep -Eq "^1(\.0)?[[:space:]]*$"
        notice "Neki: Android animator scale 1x"
    fi
    adb install app-debug-androidTest.apk | grep Success
    notice "Neki: starting input and settings checks"
    trap 'cat result.txt 2>/dev/null | head -c 1000 | sed "s|^|::error::|" || true; diagnose "$LINENO"' ERR
    scenario=full
    marker='Neki: OK, settings and live preview verified'
    if [[ ${BENCH_ONLY:-0} == 1 ]]; then
        scenario=benchmark
        marker='Neki: OK benchmark'
    elif [[ ${CHECK_API:-34} != 34 ]]; then
        scenario=compat
        marker="Neki: OK compat API $CHECK_API"
    fi
    args=(-e scenario "$scenario")
    if [[ -n "${TEST_CERT:-}" && ${COMPARE:-0} != 1 ]]; then args+=(-e certificate "$TEST_CERT"); fi
    timeout 1250s adb shell am instrument -w -r "${args[@]}" dev.neki.test/dev.neki.test.KeyboardCheck > result.txt
    if ! grep -Fq "$marker" result.txt; then
        python3 -c 'print("::error::"+open("result.txt").read()[-6000:].replace("%","%25").replace("\n","%0A"))'
        adb logcat -d -b crash | head -60 | python3 -c 'import sys; data=sys.stdin.read(); data and print("::error::"+data.replace("%","%25").replace("\n","%0A"))'
        exit 1
    fi
    summary=$(grep 'Neki: ' result.txt | sed 's/^.*Neki: //' | cut -c1-490 | tr -d '\r' | paste -sd '|' -)
    if [[ ${BENCH_ONLY:-0} == 1 ]]; then
        echo "::notice::${BASELINE_LABEL:-previous} $summary"
    else
        notice "${BUILD_LABEL:-current} $summary"
    fi
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
        label=${BUILD_LABEL:-current}
        if [[ ${BENCH_ONLY:-0} == 1 ]]; then label=${BASELINE_LABEL:-previous}; fi
        printf '### Neki %s\n\n' "$label" >> "$GITHUB_STEP_SUMMARY"
        grep 'Neki: ' result.txt | sed 's/^.*Neki: /- /' >> "$GITHUB_STEP_SUMMARY"
    fi
fi
