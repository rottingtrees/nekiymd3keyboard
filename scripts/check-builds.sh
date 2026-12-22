#!/usr/bin/env bash
set -euo pipefail
if [[ -d baseline ]]; then
    export COMPARE=1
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

if [[ ${COMPARE:-0} == 1 ]]; then
    # Keep both measurements in one annotation even when the runner caps notices.
    python3 - <<'PYTHON'
from pathlib import Path
import re
lines = []
for version, path in [('1.11','baseline/result.txt'),('current','result.txt')]:
    results = re.findall(r'Neki: ((?:balanced|fast) verified [^\r\n]+)',Path(path).read_text())
    assert len(results) == 2, f"Missing latency measurements for {version}"
    lines.extend(f"{version} {result}" for result in results)
print("::notice::" + "%0A".join(lines))
PYTHON
fi
