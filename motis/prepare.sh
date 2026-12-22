#!/usr/bin/env bash
# Downloads routing inputs and runs the MOTIS import into ./data. CI does this twice a month and
# publishes the result as an image (.github/workflows/motis.yml), so the Pi never has to.
# Needs: node (after `npm ci` in ../backend), osmium-tool, zip, docker.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p input data
# master, not latest: release 2.11.4 skips bike stations on squares and footpaths (fixed in MOTIS
# #1681). Go back to latest here and in the Dockerfile once a newer release is out.
IMAGE="${MOTIS_IMAGE:-ghcr.io/motis-project/motis:master}"
get() { curl -fL --retry 4 --retry-all-errors -sS -o "$1" "$2"; }

echo "→ Timetables: OSY buses (data.gov.gr; a zip despite the .rar name), Hellenic Train, STASY"
get input/oasa.zip "https://data.gov.gr/dataset/fb049bb1-aea6-4443-95fa-8b941dd6a057/resource/119db488-16ea-4c76-b560-41c472872390/download/osy_gtfs.rar" & oasa=$!
get input/ose.zip "https://jbb.ghsq.de/gtfs/gr-hellenic-train.gtfs.zip" & ose=$!
(cd ../backend && node scripts/build-gtfs.mjs ../motis/input/stasy.zip) & stasy=$!
# Dates are written out for as long as the routing covers, with a few to spare.
(cd ../backend && node scripts/build-local-gtfs.mjs ../motis/input/local.zip 100)
if [[ ! -f input/attica.osm.pbf ]]; then
  echo "→ OSM: Greece extract, clipped to Attica"
  get input/greece.osm.pbf https://download.geofabrik.de/europe/greece-latest.osm.pbf
  osmium extract --no-progress -b 23.20,37.60,24.20,38.40 input/greece.osm.pbf -o input/attica.osm.pbf --overwrite
  rm input/greece.osm.pbf
fi
wait $oasa; wait $ose; wait $stasy

echo "→ Timetables that have run out are repeated"
for feed in oasa stasy ose; do
  node extend.mjs "input/$feed.zip" > input/calendar_dates.txt
  if [[ -s input/calendar_dates.txt ]]; then (cd input && zip -q "$feed.zip" calendar_dates.txt); fi
  rm input/calendar_dates.txt
done

echo "→ MOTIS import"
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/work" -w /work "$IMAGE" /motis import
echo "✓ Done"
