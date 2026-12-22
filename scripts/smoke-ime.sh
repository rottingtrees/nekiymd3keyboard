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
echo "::notice::Starting IME checks on $apk"
adb install "$apk" | grep Success
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put secure show_ime_with_hard_keyboard 1
timeout 60s adb shell am start -W dev.neki/.MainActivity
# PackageManager delivers the IME registration asynchronously after installation.
for attempt in {1..30}; do
    component=$(adb shell ime list -a -s | tr -d '\r' | grep '^dev.neki/' | head -1 || true)
    if [[ -n "$component" ]]; then break; fi
    sleep 1
done
test -n "$component"
adb shell ime enable --user 0 "$component"
adb shell ime set --user 0 "$component"
sleep 4
adb shell pidof dev.neki
# Reopen the activity after switching the system IME so onResume sees
# the selected keyboard and the onboarding controls have settled.
adb shell input keyevent KEYCODE_HOME
timeout 60s adb shell am start -W dev.neki/.MainActivity
for attempt in {1..4}; do
    sleep 2
    timeout 40s adb shell uiautomator dump /sdcard/window.xml || continue
    adb exec-out cat /sdcard/window.xml > window.xml
    if grep -q 'class="android.widget.EditText"' window.xml; then break; fi
    python3 -c 'import xml.etree.ElementTree as et; print("::notice::UI classes",list(dict.fromkeys((x.get("package"),x.get("class")) for x in et.parse("window.xml").iter("node")))[:12])'
done
read -r x y < <(python3 - <<'PY'
import re, xml.etree.ElementTree as ET
field = ET.parse('window.xml').find('.//node[@class="android.widget.EditText"]')
assert field is not None, "No test editor in accessibility tree"
l,t,r,b = map(int,re.findall(r'\d+',field.attrib['bounds']))
print((l+r)//2,(t+b)//2)
PY
)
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

echo "::notice::Neki: installed and opened $apk"
if [[ -f app-debug-androidTest.apk ]]; then
    if [[ -n "$GITHUB_ACTIONS" ]]; then
        adb shell settings put global animator_duration_scale 1.0
        adb shell settings get global animator_duration_scale | grep -Eq "^1(\.0)?[[:space:]]*$"
        echo "::notice::Neki: Android animator scale 1x"
    fi
    adb install app-debug-androidTest.apk | grep Success
    echo "::notice::Neki: starting input and settings checks"
    trap 'cat result.txt 2>/dev/null | head -c 1000 | sed "s|^|::error::|" || true; diagnose "$LINENO"' ERR
    timeout 150s adb shell am instrument -w -r dev.neki.test/dev.neki.test.KeyboardCheck > result.txt
    if ! grep -Fq 'Neki: OK, settings and live preview verified' result.txt; then
        python3 -c 'print("::error::"+open("result.txt").read()[-6000:].replace("%","%25").replace("\n","%0A"))'
        exit 1
    fi
    grep 'Neki: ' result.txt | cut -c1-490 | sed 's/^/::notice::/'
fi
