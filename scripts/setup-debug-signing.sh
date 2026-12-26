#!/usr/bin/env bash
# Run on the owner's trusted computer. The local file is the recovery copy.
set -euo pipefail
umask 077
repo=rottingtrees/nekiymd3keyboard
dir="$HOME/.neki-signing"
key="$dir/debug.keystore"
for cmd in gh keytool openssl base64; do command -v "$cmd" >/dev/null; done

# Check permissions before generating anything. Don't rotate an existing identity.
names=$(gh secret list --repo "$repo" --json name --jq '.[].name')
if grep -Fxq NEKI_DEBUG_KEYSTORE <<< "$names"; then
    echo 'NEKI_DEBUG_KEYSTORE already exists. No changes made.' >&2
    exit 1
fi
pin=$(gh variable list --repo "$repo" --json name,value --jq '.[] | select(.name=="NEKI_SIGNING_SHA256") | .value')
if [[ -n "$pin" && ! -s "$key" ]]; then
    echo "Restore the original key to $key before retrying." >&2
    exit 1
fi
mkdir -p "$dir"
if [[ ! -e "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storetype JKS -alias androiddebugkey \
        -dname 'CN=Neki Debug' -keyalg RSA -keysize 3072 -validity 10000 \
        -storepass android -keypass android
fi
fingerprint=$(keytool -exportcert -keystore "$key" -alias androiddebugkey -storepass android |
    openssl dgst -sha256 -r | awk '{print $1}')
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]]
if [[ -n "$pin" && "$pin" != "$fingerprint" ]]; then
    echo 'Wrong signing identity. Restore the original keystore.' >&2
    exit 1
fi
echo "Keep a protected backup of $key"
echo "Certificate SHA-256 $fingerprint"
gh variable set NEKI_SIGNING_SHA256 --repo "$repo" --body "$fingerprint"
base64 < "$key" | tr -d '\n' | gh secret set NEKI_DEBUG_KEYSTORE --repo "$repo"
echo 'Signing configured. Check the fingerprint in the work build summary.'
# GitHub cannot dispatch a workflow until it is present on the default branch.
if ! gh workflow run build.yml --repo "$repo" --ref work; then
    rev=$(git rev-parse HEAD)
    run=$(gh run list --repo "$repo" --branch work --commit "$rev" --event push \
        --status success --limit 1 --json databaseId --jq '.[0].databaseId // empty') || run=
    if [[ -n "$run" ]]; then
        gh run rerun "$run" --repo "$repo"
    else
        echo 'The next push to work will use this identity.'
    fi
fi
