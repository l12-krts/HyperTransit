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
# Athens Metro mark: green ring, white disc, dark-blue dot + three strokes (AMEL logo, public domain).
fetch metro       "https://upload.wikimedia.org/wikipedia/commons/7/78/Logo_of_the_Athens_Metro_Operating_Company_%28AMEL%29.svg"
# House style: drop the outer dark-blue ring and let the green ring reach the edge.
python3 - "$A/logo-metro.imageset/logo-metro.svg" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
s = re.sub(r'\s*<circle fill="#10069F" cx="100" cy="100" r="100"/>', '', s, flags=re.I)
s = re.sub(r'(<circle fill="#007A33" cx="100" cy="100" r=")95(")', r'\g<1>100\2', s, flags=re.I)
open(p, "w").write(s)
PY
# Tram: the app ships its own green "T" (logo-tram.svg); the official emblem is a pantograph roundel:
# fetch tram "https://upload.wikimedia.org/wikipedia/commons/4/40/Logo_of_the_Athens_Tram_%28icon_only%29.svg"
fetch proastiakos "https://upload.wikimedia.org/wikipedia/commons/f/f4/Proastiakos_icon_%28no_text%29.svg"
fetch ose         "https://upload.wikimedia.org/wikipedia/commons/c/cd/Hellenic_Train_Symbol.svg"
