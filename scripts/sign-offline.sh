#!/usr/bin/env bash
# Sign a verified offline release on a trusted computer. The key never leaves it.
set -euo pipefail
umask 077
dir="$HOME/.neki-signing"
key="$dir/personal.p12"
pin="$dir/personal.sha256"

fail() { printf '%s\n' "$1" >&2; exit 1; }
if [[ $# == 1 && $1 == --init ]]; then
    [[ ! -e "$key" && ! -e "$pin" ]] || fail "Existing identity found. Restore it from backup instead of replacing it."
    mkdir -p "$dir"
    keytool -genkeypair -alias neki -storetype PKCS12 -keystore "$key" \
        -dname "CN=Neki Personal" -keyalg RSA -keysize 3072 -validity 10000
    echo "Keep a private backup of $key and its password."
    exit 0
fi
[[ $# == 2 ]] || fail "Usage: bash scripts/sign-offline.sh --init | <app-release.apk> <SHA-256 of file>"
[[ -s "$key" ]] || fail "Missing $key. Restore your key or use --init for a first installation."
src=$1
expected=$2
[[ -s "$src" && "$expected" =~ ^[0-9a-f]{64}$ ]] || fail "Expected an APK and its lowercase SHA-256."
actual=$(openssl dgst -sha256 -r "$src" | awk '{print $1}')
[[ "$expected" == "$actual" ]] || fail "APK checksum mismatch. No changes made."
tools=${NEKI_BUILD_TOOLS:-"${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/build-tools/35.0.0"}
"$tools/apksigner" verify "$src"
badging=$("$tools/aapt" dump badging "$src")
[[ "$badging" == "package: name='dev.neki' "* ]] || fail "This is not a Neki APK."
if grep -Eq 'application-debuggable|android.permission.INTERNET' <<< "$badging"; then
    fail "Use the offline app-release.apk."
fi
version=$(sed -n "1s/.*versionName='\([a-zA-Z0-9.-]*\)'.*/\1/p" <<< "$badging")
[[ -n "$version" ]] || fail "Missing version name."
dest="Neki-$version-personal.apk"
[[ ! -e "$dest" ]] || fail "$dest already exists."
tmp=$(mktemp -d)
trap 'rm -f "$tmp/signed.apk"; rmdir "$tmp"' EXIT
"$tools/apksigner" sign --ks "$key" --ks-key-alias neki --v4-signing-enabled false --out "$tmp/signed.apk" "$src"
cert=$("$tools/apksigner" verify --print-certs "$tmp/signed.apk" |
    awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}')
[[ "$cert" =~ ^[0-9a-f]{64}$ ]] || fail "Expected exactly one signer."
if [[ -e "$pin" ]]; then
    [[ "$(cat "$pin")" == "$cert" ]] || fail "The signing certificate changed. Restore the original key."
else
    (set -C; printf '%s\n' "$cert" > "$pin")
fi
(set -C; cat "$tmp/signed.apk" > "$dest")
printf 'Certificate SHA-256 %s\n' "$cert"
openssl dgst -sha256 -r "$dest"
