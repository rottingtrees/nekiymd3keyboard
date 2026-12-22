#!/usr/bin/env bash
set -euo pipefail
if [[ -d baseline ]]; then
    # Test the archived release with its matching instrumentation signature.
    (
        cd baseline
        cp release/app-release.apk .
        cp androidTest/debug/app-debug-androidTest.apk .
        echo "e255fdf397b0512f15c72fdc43bfa58fd420318da31166667e3eb16bf73f4410  app-release.apk" | sha256sum -c -
        BUILD_LABEL=1.11 bash ../scripts/smoke-ime.sh
    )
    adb uninstall dev.neki.test
    adb uninstall dev.neki
    adb shell settings put global animator_duration_scale 0
fi
BUILD_LABEL=current bash scripts/smoke-ime.sh
