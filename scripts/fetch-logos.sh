#!/usr/bin/env bash
# Downloads public-domain transit logos from Wikimedia Commons into the iOS asset catalog
# as vector imagesets (logo-<mode>). MapIcons uses them automatically over its placeholders.
set -euo pipefail
cd "$(dirname "$0")/.."
A=ios/HyperTransit/Resources/Assets.xcassets
UA="HyperTransit/0.1 (logo fetch)"

fetch() { # name url
  local name="$1" url="$2" dir="$A/logo-$1.imageset"
  mkdir -p "$dir"
  curl -fsSL -A "$UA" -o "$dir/logo-$name.svg" "$url"
  head -c 200 "$dir/logo-$name.svg" | grep -q "<svg\|<?xml" || { echo "✗ $name: not an SVG"; rm -rf "$dir"; return 1; }
  cat > "$dir/Contents.json" <<JSON
{
  "images" : [ { "filename" : "logo-$name.svg", "idiom" : "universal" } ],
  "info" : { "author" : "xcode", "version" : 1 },
  "properties" : { "preserves-vector-representation" : true }
}
JSON
  echo "✓ logo-$name ($(wc -c < "$dir/logo-$name.svg") B)"
}

# All four are marked Public domain on Commons (checked 2026-12-19).
fetch metro       "https://upload.wikimedia.org/wikipedia/commons/6/6b/Athens_transit_icons_-_OASA_Metro.svg"
fetch tram        "https://upload.wikimedia.org/wikipedia/commons/4/40/Logo_of_the_Athens_Tram_%28icon_only%29.svg"
fetch proastiakos "https://upload.wikimedia.org/wikipedia/commons/f/f4/Proastiakos_icon_%28no_text%29.svg"
fetch ose         "https://upload.wikimedia.org/wikipedia/commons/c/cd/Hellenic_Train_Symbol.svg"
