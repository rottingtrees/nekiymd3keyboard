#!/usr/bin/env bash
set -eo pipefail
trap 'echo "::error::IME check failed at line $LINENO"; adb logcat -b crash -d | tail -30' ERR
adb install app-debug.apk | grep Success
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell ime enable dev.neki/.Keyboard
adb shell ime set dev.neki/.Keyboard
adb shell am start -W dev.neki/.MainActivity
sleep 4
adb shell pidof dev.neki
adb shell uiautomator dump /sdcard/window.xml
adb exec-out cat /sdcard/window.xml > window.xml
read -r x y < <(python3 - <<'PY'
import re, xml.etree.ElementTree as ET
field = ET.parse('window.xml').find('.//node[@class="android.widget.EditText"]')
l,t,r,b = map(int,re.findall(r'\d+',field.attrib['bounds']))
print((l+r)//2,(t+b)//2)
PY
)
adb shell input tap "$x" "$y"
sleep 4
adb shell settings get secure default_input_method | grep -F dev.neki/.Keyboard
adb shell dumpsys input_method > ime.txt
grep -E 'mInputShown=true|mIsInputViewShown=true|mShowInputRequested=true' ime.txt
adb shell pidof dev.neki
adb logcat -b crash -d > crashes.txt
if grep -Fq 'Process: dev.neki,' crashes.txt; then
    echo "::error::Neki crashed"
    exit 1
fi
