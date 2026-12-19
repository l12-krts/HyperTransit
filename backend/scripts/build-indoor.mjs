#!/usr/bin/env node
// Snapshots OSM indoor data for the hub stations into data/indoor/<hub>.geojson.
// The API serves these files first (they can be hand-edited), and falls back to live Overpass.
// Usage: node scripts/build-indoor.mjs [hub ...]

import { readFile, writeFile } from "node:fs/promises";
import path from "node:path";

const root = path.join(import.meta.dirname, "..");
const hubs = JSON.parse(await readFile(path.join(root, "data/indoor/hubs.json"), "utf8"));
const MIRRORS = [
  "https://overpass-api.de/api/interpreter",
  "https://overpass.kumi.systems/api/interpreter",
  "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
];
const STASEIS = "https://transit.haroldpoi.dev";

async function overpass(q) {
  for (let attempt = 0; attempt < 3; attempt++) {
    for (const url of MIRRORS) {
      try {
        const res = await fetch(url, {
          method: "POST",
          headers: {
            "content-type": "application/x-www-form-urlencoded",
            accept: "application/json",
            "user-agent": "HyperTransit/0.1 (indoor snapshot)",
          },
          body: `data=${encodeURIComponent(q)}`,
          signal: AbortSignal.timeout(90_000),
        });
        if (res.ok) return (await res.json()).elements;
        console.warn(`  ${new URL(url).host}: ${res.status}`);
      } catch (e) {
        console.warn(`  ${new URL(url).host}: ${e.name}`);
      }
    }
    await new Promise((r) => setTimeout(r, 10_000 * (attempt + 1)));
  }
  throw new Error("all Overpass mirrors failed");
}

const want = process.argv.slice(2);
for (const [key, hub] of Object.entries(hubs)) {
  if (want.length && !want.includes(key)) continue;
  const { stop } = await (await fetch(`${STASEIS}/v2/stops/${encodeURIComponent(hub.stop)}`)).json();
  const r = hub.radius ?? 220;
  const a = `(around:${r},${stop.lat},${stop.lon})`;
  console.log(`${key}: querying ${r} m around ${stop.name}`);
  const els = await overpass(`[out:json][timeout:80];
    (
      nwr["indoor"]${a};
      nwr["railway"~"^(platform|subway_entrance)$"]${a};
      nwr["public_transport"="platform"]${a};
      nwr["highway"~"^(elevator|steps|corridor|escalator)$"]${a};
      nwr["conveying"]${a};
      nwr["entrance"]${a};
      nwr["vending"="public_transport_tickets"]${a};
      nwr["amenity"~"^(ticket_validator|toilets)$"]${a};
      nwr["shop"="ticket"]${a};
    );
    out geom tags;`);
  await writeFile(
    path.join(root, `data/indoor/${key}.osm.json`),
    JSON.stringify({ station: hub.stop, center: [stop.lon, stop.lat], fetchedAt: new Date().toISOString(), elements: els }),
  );
  console.log(`  ✓ ${els.length} elements`);
}
