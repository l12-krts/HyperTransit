#!/usr/bin/env bash
# Copies the app build values from ./.env into GitHub Actions secrets via `gh`,
# piping each value on stdin so it never appears in argv or the terminal.
set -euo pipefail
cd "$(dirname "$0")/.."
for key in MAPBOX_PUBLIC_TOKEN GOOGLE_IOS_CLIENT_ID GOOGLE_WEB_CLIENT_ID BACKEND_URL; do
  value="$(grep -E "^$key=" .env | head -1 | cut -d= -f2- || true)"
  if [[ -z "$value" ]]; then echo "· $key missing in .env, skipped"; continue; fi
  printf '%s' "$value" | gh secret set "$key" >/dev/null
  echo "✓ $key"
done
