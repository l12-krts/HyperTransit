#!/usr/bin/env bash
# Creates the Android signing key once, keeps it on this PC (gitignored) and copies it to the
# GitHub Actions secrets, so every APK has the same signature. Then prints the SHA-1 that Google
# Cloud asks for. Run it again at any time: an existing key is kept, never replaced.
#
# Back up android/keystore/ and android/local.properties: with another key, updates do not install
# over the app and Google sign-in stops until the new SHA-1 is registered.
set -euo pipefail
cd "$(dirname "$0")/.."
key=android/keystore/hypertransit.jks
props=android/local.properties
command -v keytool >/dev/null || { echo "keytool not found: install a JDK (it comes with Android Studio too)"; exit 1; }

umask 077
password() { grep -E '^ANDROID_KEYSTORE_PASSWORD=' "$props" 2>/dev/null | head -1 | cut -d= -f2- | tr -d '\r' || true; }
if [[ ! -f "$key" ]]; then
  mkdir -p "$(dirname "$key")"
  touch "$props"
  # An old password without its key is of no use; every other line stays.
  { grep -v '^ANDROID_KEYSTORE_PASSWORD=' "$props" || true; echo "ANDROID_KEYSTORE_PASSWORD=$(openssl rand -hex 24)"; } > "$props.tmp"
  mv "$props.tmp" "$props"
  KS_PASS="$(password)" keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias hypertransit \
    -keyalg RSA -keysize 4096 -validity 20000 -dname "CN=HyperTransit" -storepass:env KS_PASS 2>/dev/null
  echo "✓ new signing key in $key"
fi
[[ -n "$(password)" ]] || { echo "$props has no ANDROID_KEYSTORE_PASSWORD for $key"; exit 1; }

if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
  base64 < "$key" | tr -d '\n' | gh secret set ANDROID_KEYSTORE_BASE64 >/dev/null
  password | tr -d '\n' | gh secret set ANDROID_KEYSTORE_PASSWORD >/dev/null
  echo "✓ copied to the GitHub Actions secrets"
else
  echo "· gh is not signed in: run 'gh auth login' and this script again to copy the key to GitHub"
fi

echo
echo "Google Cloud → Clients → Create client → Android:"
echo "  Package name  gr.hypertransit.app"
KS_PASS="$(password)" keytool -list -v -keystore "$key" -alias hypertransit -storepass:env KS_PASS 2>/dev/null \
  | sed -nE 's/^[[:space:]]*SHA1: /  SHA-1         /p'
