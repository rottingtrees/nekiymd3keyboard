#!/usr/bin/env bash
# Only on a disposable CI runner. No private key or locally re-signed APK is uploaded.
set -euo pipefail
trap 'echo "::error::Offline signing check failed at line $LINENO"' ERR
: "${RUNNER_TEMP:?}" "${GITHUB_WORKSPACE:?}" "${ANDROID_HOME:?}"
[[ ${GITHUB_ACTIONS:-} == true ]]
apk="$1"
expected="$2"
script="$GITHUB_WORKSPACE/scripts/sign-offline.sh"
export HOME
HOME=$(mktemp -d "$RUNNER_TEMP/neki-sign.XXXXXXXX")
cd "$HOME"
password=$(openssl rand -hex 24)
printf '%s\n%s\n' "$password" "$password" | bash "$script" --init
if bash "$script" --init; then exit 1; fi
if bash "$script" "$apk" "$(printf '0%.0s' {1..64})"; then exit 1; fi
printf '%s\n' "$password" | bash "$script" "$apk" "$expected"
unset password
signed=(Neki-*-personal.apk)
[[ ${#signed[@]} == 1 && -s "${signed[0]}" ]]
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose "${signed[0]}"
python3 - "$apk" "${signed[0]}" <<'PY'
import hashlib, re, sys, zipfile

def payload(path):
    with zipfile.ZipFile(path) as archive:
        return {name: hashlib.sha256(archive.read(name)).digest() for name in archive.namelist()
                if not re.fullmatch(r'META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))', name, re.I)}

if payload(sys.argv[1]) != payload(sys.argv[2]):
    raise SystemExit("APK contents changed after signing")
print("::notice::Offline signing verified. APK contents match the tested build.")
PY
