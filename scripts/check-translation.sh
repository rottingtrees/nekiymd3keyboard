#!/usr/bin/env bash
# Disposable Android 15 or 16 emulator only. Use the actual R8 online APK and the
# same signing identity as release. No key for a cloud translation service.
set -euo pipefail
[[ $(adb shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
mkdir -p panel-shots
finish() {
    adb logcat -b crash -d -t 60 | grep -E "AndroidRuntime: (FATAL|Process: dev.neki|[a-zA-Z0-9.]+Exception|.*at dev.neki)" || true
    adb pull /sdcard/Android/data/dev.neki/files/panel-shots/. panel-shots/ || true
    adb shell cmd uimode night no
    adb shell cmd connectivity airplane-mode disable
    adb shell svc wifi enable
    adb shell svc data enable
    adb uninstall dev.neki.test || true
    adb uninstall dev.neki || true
}
trap finish EXIT
sha256sum optimized/online/app-online.apk
adb install optimized/online/app-online.apk | grep Success
adb install app-debug-androidTest.apk | grep Success
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global animator_duration_scale 1
if [[ $CHECK_API == 36 ]]; then adb shell cmd uimode night yes; fi
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell am start -W dev.neki/.MainActivity
adb shell input keyevent KEYCODE_HOME
adb shell ime enable dev.neki/.Keyboard
adb shell ime set dev.neki/.Keyboard
adb shell svc wifi enable
if [[ $CHECK_API == 35 ]]; then
    # Let the emulator validate Wi-Fi before starting the Wi-Fi-only download.
    for attempt in 1 2; do
        for poll in {1..10}; do
            if adb shell dumpsys connectivity | grep -E "Transports: WIFI.*VALIDATED" >/dev/null; then break 2; fi
            sleep 2
        done
        adb shell svc wifi disable
        sleep 2
        adb shell svc wifi enable
    done
fi
sleep 8
adb shell wm dismiss-keyguard
check() {
    timeout 265s adb shell am instrument -w -r -e scenario "$1" -e profile mlkit dev.neki.test/dev.neki.test.KeyboardCheck | tee translation-result.txt
    grep -Fq "Neki: OK $1 API $CHECK_API" translation-result.txt
}
if [[ $CHECK_API == 36 ]]; then check appdownload; else check download; fi
adb shell cmd connectivity airplane-mode enable
adb shell svc wifi disable
adb shell svc data disable
sleep 4
adb shell settings get global airplane_mode_on | grep 1
if adb shell ip route | grep -q '^default '; then exit 1; fi
check offline
