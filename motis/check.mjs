#!/usr/bin/env node
// Asks a running backend for a few real trips and fails unless our own MOTIS answered them.
//   BASE=http://127.0.0.1:3000 TOKEN=… node motis/check.mjs
import { readdirSync, readFileSync } from "node:fs";
import { athensTime, departures, minutesOf } from "../backend/src/lib/timetable.ts";

const { BASE, TOKEN } = process.env;
const TRIPS = [
  ["Syntagma → Piraeus", "37.9755,23.7348", "37.9430,23.6470"],
  ["Syntagma → Airport", "37.9755,23.7348", "37.9364,23.9475"],
  ["Pl. Kaniggos → Gkyzi (021)", "37.9853,23.7302", "37.9915,23.7440"],
  ["D. Plakentias → Rafina (314)", "38.0240,23.8335", "38.0225,24.0085"],
  ["Piraeus → Acharnes (Proastiakos)", "37.9481,23.6430", "38.0802,23.7430"],
  ["Syntagma → Glyfada (tram)", "37.9755,23.7348", "37.8650,23.7440"],
];
// Tomorrow, 10:00 in Athens: a time when everything runs.
const day = new Date(Date.now() + 86400e3).toISOString().slice(0, 10);
const time = Math.floor(Date.parse(`${day}T08:00:00Z`) / 1000);
let bad = 0;
for (const [name, from, to] of TRIPS) {
  for (const extra of [`&time=${time}`, `&time=${time}&modes=metro`]) {
    const t0 = Date.now();
    const res = await fetch(`${BASE}/api/plan?from=${from}&to=${to}${extra}`, { headers: { authorization: `Bearer ${TOKEN}` } });
    const d = await res.json();
    console.log(`\n${name}${extra.includes("modes") ? " [metro only]" : ""}: ${d.planner} ${d.itineraries?.length} routes, ${Date.now() - t0} ms`);
    for (const it of (d.itineraries ?? []).slice(0, 3))
      console.log(
        `  ${Math.round(it.durationSec / 60)} min: ` +
          it.legs.map((l) => (l.kind === "walk" ? `walk ${l.distanceM}m` : `${l.mode} ${l.lineLabel} [${l.line} ${l.color}] ${l.from.stop} "${l.from.name}" → ${l.to.stop} "${l.to.name}" ${l.shape.length}pt`)).join(" | "),
      );
    if (extra.includes("modes")) {
      const rides = (d.itineraries ?? []).flatMap((i) => i.legs).filter((l) => l.kind === "ride");
      if (d.planner !== "motis" || rides.some((l) => l.mode !== "metro")) bad++;
    } else if (d.planner !== "motis" || !d.itineraries?.some((i) => i.legs.some((l) => l.kind === "ride"))) bad++;
  }
}

// Municipal buses and KTEL: ride each line with a timetable from its first stop to halfway along, just
// before a departure. Another way can be better for some, so not all of them have to come back.
const dir = new URL("../backend/data/municipal/", import.meta.url);
const found = { muni: [0, 0], ktel: [0, 0] };
for (const name of readdirSync(dir).filter((n) => n.endsWith(".json"))) {
  const f = JSON.parse(readFileSync(new URL(name, dir), "utf8"));
  for (const l of f.lines) {
    const p = l.patterns.find((x) => x.minutes);
    if (!p) continue;
    let when;
    for (let d = 1; d < 9 && !when; d++) {
      const date = new Date(Date.now() + d * 86400e3).toISOString().slice(0, 10);
      const at = departures(f, p, date)[0];
      if (at) when = athensTime(date, minutesOf(at)) - 120;
    }
    const at = (id) => `${f.stops[id].lat},${f.stops[id].lon}`;
    const res = await fetch(
      `${BASE}/api/plan?from=${at(p.stops[0])}&to=${at(p.stops[p.stops.length > 5 ? p.stops.length >> 1 : p.stops.length - 1])}&time=${when}`,
      { headers: { authorization: `Bearer ${TOKEN}` } },
    );
    const legs = ((await res.json()).itineraries ?? []).flatMap((i) => i.legs);
    const leg = legs.find((x) => x.line === l.id);
    const kind = found[l.id.split(":")[0]];
    kind[1]++;
    if (leg) kind[0]++;
    console.log(leg ? `✓ ${l.id}: ${leg.lineLabel} ${leg.mode}, ${leg.from.stop} → ${leg.to.stop}` : `· ${l.id}: other ways only`);
  }
}
console.log(`municipal ${found.muni.join("/")}, KTEL ${found.ktel.join("/")}`);
if (found.muni[0] < found.muni[1] / 2 || found.ktel[0] < found.ktel[1] / 2) bad++;

// Every bike scheme's stations reach the router, whether or not a bike is free right now.
const bikes = await (await fetch(`${BASE}/api/plan?from=37.8622,23.7500&to=37.8800,23.7430&bike=1`, { headers: { authorization: `Bearer ${TOKEN}` } })).json();
console.log("bike legs in Glyfada:", [...new Set((bikes.itineraries ?? []).flatMap((i) => i.legs).filter((l) => l.kind === "bike").map((l) => l.scheme))]);

if (bad) {
  console.error(`\n✗ ${bad} trips were not answered by MOTIS`);
  process.exit(1);
}
