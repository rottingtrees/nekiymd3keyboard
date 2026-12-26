#!/usr/bin/env bash
set -euo pipefail
if [[ -f app-previous.apk ]]; then
    bash scripts/upgrade-ime.sh
    exit 0
fi
if [[ -d baseline-141 ]]; then
    export BASELINE_VERSION=1.14.1
    baseline=baseline-141
    digest=ea262fb1a277a2e15ae979c730b48b5302d528473327e40e6489c893edfed5f4
elif [[ -d baseline-113 ]]; then
    export BASELINE_VERSION=1.13
    baseline=baseline-113
    digest=223cc90cc0a6ad353ad0b9bc461d093f274ea941e6095ec5babf866184228eda
elif [[ -d baseline-121 ]]; then
    export BASELINE_VERSION=1.12.1
    baseline=baseline-121
    digest=9c949a9fac8ac8d0d487c70a965d0901c4026abb95f317073b296bff81e39ed4
else
    export BASELINE_VERSION=1.11
    baseline=baseline
    digest=e255fdf397b0512f15c72fdc43bfa58fd420318da31166667e3eb16bf73f4410
fi
compare_release() {
    local BASELINE_VERSION=$1 baseline=$2 digest=$3
    export COMPARE=1
    # Test the archived release with its matching instrumentation signature.
    (
        cd "$baseline"
        cp release/app-release.apk .
        cp androidTest/debug/app-debug-androidTest.apk .
        echo "$digest  app-release.apk" | sha256sum -c -
        BUILD_LABEL="$BASELINE_VERSION" bash ../scripts/smoke-ime.sh
    )
    adb uninstall dev.neki.test
    adb uninstall dev.neki
    adb shell settings put global animator_duration_scale 0
}

if [[ -d compare-previous ]]; then
    (
        cd compare-previous
        BUILD_LABEL=previous BENCH_ONLY=1 bash ../scripts/smoke-ime.sh
    )
    adb uninstall dev.neki.test
    adb uninstall dev.neki
    adb shell settings put global animator_duration_scale 0
elif [[ -d baseline-114 ]]; then
    compare_release 1.14 baseline-114 018627fbf114732555de4636425447e6f4cb6259fdd6259b3141a44d4e9b6d32
    compare_release 1.14.2 baseline-142 cc4447169dd51e7d69ae94ad798f64dd034364bef0861fa885bbcb6252d853cc
elif [[ -d "$baseline" ]]; then
    compare_release "$BASELINE_VERSION" "$baseline" "$digest"
fi
BUILD_LABEL=current bash scripts/smoke-ime.sh

if [[ ${COMPARE:-0} == 1 ]]; then
    # Keep both measurements in one annotation even when the runner caps notices.
    python3 - "$baseline" <<'PYTHON'
from pathlib import Path
import re, os, sys
lines = []
runs = [('1.14','baseline-114'),('1.14.2','baseline-142')] if Path('baseline-114').exists() else [(os.environ['BASELINE_VERSION'],sys.argv[1])]
for version, folder in runs + [('current','.')]:
    path = Path(folder)/'result.txt'
    results = re.findall(r'Neki: ((?:balanced|fast) verified [^\r\n]+)',Path(path).read_text())
    assert len(results) == 2, f"Missing latency measurements for {version}"
    lines.extend(f"{version} {result}" for result in results)
print("::notice::" + "%0A".join(lines))
PYTHON
fi
