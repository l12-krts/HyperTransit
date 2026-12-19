#!/usr/bin/env bash
# Downloads routing inputs and runs the MOTIS import. Re-run monthly (GTFS expires).
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p input
ENV="../.env"; key=""; [[ -f $ENV ]] && key="$(grep -E '^TRANSITLAND_API_KEY=' "$ENV" | cut -d= -f2- || true)"

echo "→ OSY buses/trolleys GTFS (data.gov.gr; a zip despite the .rar name)"
curl -fL -o input/oasa.zip \
  "https://data.gov.gr/dataset/fb049bb1-aea6-4443-95fa-8b941dd6a057/resource/119db488-16ea-4c76-b560-41c472872390/download/osy_gtfs.rar"

echo "→ STASY metro + tram GTFS (catalog.growthfund.gr, assembled from .txt files)"
node ../backend/scripts/build-gtfs.mjs input/stasy.zip

if [[ -n "$key" ]]; then
  echo "→ Hellenic Train GTFS (Transitland)"
  curl -fL -o input/ose.zip -H "apikey: $key" \
    "https://transit.land/api/v2/rest/feeds/f-hellenic~train~gr/download_latest_feed_version"
else
  echo "! No TRANSITLAND_API_KEY in .env — skipping OSE; removing it from config."
  sed -i '/^    ose:/,/^      path: input\/ose.zip/d' config.yml
fi

if [[ ! -f input/attica.osm.pbf ]]; then
  echo "→ OSM: Greece extract, clipped to Attica"
  curl -fL -o input/greece.osm.pbf https://download.geofabrik.de/europe/greece-latest.osm.pbf
  docker run --rm -v "$PWD/input:/d" ghcr.io/osmcode/osmium-tool:latest \
    extract -b 23.20,37.60,24.20,38.40 /d/greece.osm.pbf -o /d/attica.osm.pbf --overwrite
  rm input/greece.osm.pbf
fi

echo "→ MOTIS import (takes a while on a Pi 5)"
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" -w /work \
  ghcr.io/motis-project/motis:latest /motis import
echo "✓ Done. Start the stack: docker compose up -d"
