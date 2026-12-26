#!/usr/bin/env bash
set -euo pipefail
umask 077
if [[ -z "${SIGNING_KEY:-}" ]]; then
    if [[ -n "${EXPECTED_CERT:-}" ]]; then
        echo "::error::Signing key missing. Restore NEKI_DEBUG_KEYSTORE from the original backup."
        exit 1
    fi
    echo "::warning::NEKI_DEBUG_KEYSTORE missing. Using ephemeral debug signing."
    exit 0
fi
key=$(mktemp "${RUNNER_TEMP:?}/neki.XXXXXXXX.keystore")
printf '%s' "$SIGNING_KEY" | base64 --decode > "$key"
unset SIGNING_KEY
cert=$(keytool -exportcert -keystore "$key" -alias androiddebugkey -storepass android |
    sha256sum | awk '{print $1}')
if [[ -n "${EXPECTED_CERT:-}" && "$cert" != "$EXPECTED_CERT" ]]; then
    echo "::error::Signing certificate does not match NEKI_SIGNING_SHA256."
    exit 1
fi
echo "NEKI_CERT=$cert" >> "$GITHUB_ENV"
echo "NEKI_STORE_FILE=$key" >> "$GITHUB_ENV"
