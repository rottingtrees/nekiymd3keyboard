#!/usr/bin/env bash
# Run once on the repository owner's machine. Never store this file's output in Git.
set -euo pipefail
umask 077
dir="${HOME}/.neki-signing"
key="$dir/debug.keystore"
mkdir -p "$dir"
if [[ ! -e "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storetype JKS -alias androiddebugkey \
        -dname 'CN=Neki Debug' -keyalg RSA -keysize 3072 -validity 10000 \
        -storepass android -keypass android
fi
keytool -list -keystore "$key" -alias androiddebugkey -storepass android
if gh secret list --repo rottingtrees/nekiymd3keyboard --json name --jq '.[].name' > "$dir/names"; then
    if grep -Fxq NEKI_DEBUG_KEYSTORE "$dir/names"; then
        echo "NEKI_DEBUG_KEYSTORE already exists. Refusing to rotate it." >&2
        exit 1
    fi
else
    exit 1
fi
base64 < "$key" | tr -d '\n' | gh secret set NEKI_DEBUG_KEYSTORE --repo rottingtrees/nekiymd3keyboard
