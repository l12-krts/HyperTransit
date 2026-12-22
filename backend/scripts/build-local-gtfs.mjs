#!/usr/bin/env node
// Turns data/municipal/*.json (municipal lines and KTEL Attikis) into a GTFS zip MOTIS can import.
// Trips are written out per date, so public holidays need no extra rules there.
//   node scripts/build-local-gtfs.mjs local.zip [days] [from YYYY-MM-DD]
import { readdir, readFile, writeFile } from "node:fs/promises";
import { strToU8, zipSync } from "fflate";
import { departures, minutesOf } from "../src/lib/timetable.ts";

const [out = "local.zip", days = "100", from = new Date().toISOString().slice(0, 10)] = process.argv.slice(2);
const dir = new URL("../data/municipal/", import.meta.url);
const files = await Promise.all(
  (await readdir(dir)).filter((n) => n.endsWith(".json")).sort().map(async (n) => JSON.parse(await readFile(new URL(n, dir), "utf8"))),
);
const dates = Array.from({ length: Number(days) }, (_, i) => new Date(Date.parse(from) + i * 86400e3).toISOString().slice(0, 10));

const cell = (v) => (/[",\n]/.test(String(v)) ? `"${String(v).replaceAll('"', '""')}"` : String(v));
const table = (head, rows) => strToU8([head, ...rows].map((r) => r.map(cell).join(",")).join("\n") + "\n");
const clock = (sec) => [Math.floor(sec / 3600), Math.floor(sec / 60) % 60, sec % 60].map((n) => String(n).padStart(2, "0")).join(":");

const agencies = [];
const stops = [];
const routes = [];
const trips = [];
const times = [];
const shapes = [];
const services = new Map(); // "20261223 20261224 …" → id

for (const f of files) {
  const agency = f.lines[0].id.split(":").slice(0, -1).join(":");
  const used = new Set();
  for (const l of f.lines) {
    let runs = 0;
    for (const p of l.patterns) {
      if (!p.minutes) continue;
      // The same clock time can belong to more than one day type: one trip, with the dates of both.
      const when = new Map();
      for (const d of dates) for (const t of departures(f, p, d)) when.set(t, [...(when.get(t) ?? []), d.replaceAll("-", "")]);
      for (const [t, on] of when) {
        const key = on.join(" ");
        if (!services.has(key)) services.set(key, `s${services.size + 1}`);
        const id = `${p.id}:${t}`;
        trips.push([l.id, services.get(key), id, p.headsign, p.direction, p.id]);
        p.stops.forEach((s, i) => {
          const at = clock(minutesOf(t) * 60 + Math.round(p.minutes[i] * 60));
          times.push([id, at, at, s, i + 1, i === 0 || p.timed === "official" ? 1 : 0]);
          used.add(s);
        });
        runs++;
      }
      if (when.size) p.shape.forEach(([lon, lat], i) => shapes.push([p.id, lat, lon, i + 1]));
    }
    if (runs) routes.push([l.id, agency, l.label, l.name, 3, l.color.slice(1), "FFFFFF"]);
  }
  if (!used.size) continue;
  agencies.push([agency, f.operator, f.sources[0].url, "Europe/Athens"]);
  for (const s of used) stops.push([s, f.stops[s].name, f.stops[s].lat, f.stops[s].lon]);
}
if (!trips.length) throw new Error("no trips in data/municipal");

await writeFile(
  out,
  zipSync({
    "agency.txt": table(["agency_id", "agency_name", "agency_url", "agency_timezone"], agencies),
    "stops.txt": table(["stop_id", "stop_name", "stop_lat", "stop_lon"], stops),
    "routes.txt": table(["route_id", "agency_id", "route_short_name", "route_long_name", "route_type", "route_color", "route_text_color"], routes),
    "trips.txt": table(["route_id", "service_id", "trip_id", "trip_headsign", "direction_id", "shape_id"], trips),
    "stop_times.txt": table(["trip_id", "arrival_time", "departure_time", "stop_id", "stop_sequence", "timepoint"], times),
    "shapes.txt": table(["shape_id", "shape_pt_lat", "shape_pt_lon", "shape_pt_sequence"], shapes),
    "calendar_dates.txt": table(["service_id", "date", "exception_type"], [...services].flatMap(([k, id]) => k.split(" ").map((d) => [id, d, 1]))),
  }),
);
console.log(`✓ ${out}: ${agencies.length} operators, ${routes.length} lines, ${stops.length} stops, ${trips.length} trips`);
