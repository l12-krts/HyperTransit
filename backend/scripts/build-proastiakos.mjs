#!/usr/bin/env node
// Proastiakos lines that staseis-rt does not publish (it only has A1, A3 and A4), rebuilt from
// Hellenic Train's GTFS: stop order, track shape and the train numbers that run each line.
// Output: data/proastiakos-extra.json, merged into the line catalog by src/lib/sources/staseis.ts.
//   node scripts/build-proastiakos.mjs
import { writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { strFromU8, unzipSync } from "fflate";

const GTFS = "https://jbb.ghsq.de/gtfs/gr-hellenic-train.gtfs.zip";
const STASEIS = process.env.STASEIS_URL ?? "https://transit.haroldpoi.dev";
const out = path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "data", "proastiakos-extra.json");

/** Lines to build: terminals (GTFS stop names, either direction) and how the app shows them. */
const LINES = [
  {
    // Upstream files A2's trains under A1, which bends its shape through Ano Liosia.
    id: "proastiakos:PIRAIR",
    label: "A1",
    name: "Πειραιάς – Αεροδρόμιο",
    nameEn: "Piraeus – Airport",
    color: "#7E57C2",
    terminals: ["Πειραιάς", "Αεροδρόμιο"],
  },
  {
    id: "proastiakos:A2",
    label: "A2",
    name: "Άνω Λιόσια – Αεροδρόμιο",
    nameEn: "Ano Liosia – Airport",
    color: "#3F7FD8",
    terminals: ["Άνω Λιόσια", "Αεροδρόμιο"],
  },
];

function csv(text) {
  const rows = [];
  let row = [], cell = "", q = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (q) {
      if (c === '"' && text[i + 1] === '"') (cell += '"'), i++;
      else if (c === '"') q = false;
      else cell += c;
    } else if (c === '"') q = true;
    else if (c === ",") row.push(cell), (cell = "");
    else if (c === "\n" || c === "\r") {
      if (c === "\r" && text[i + 1] === "\n") i++;
      row.push(cell), rows.push(row), (row = []), (cell = "");
    } else cell += c;
  }
  if (cell || row.length) row.push(cell), rows.push(row);
  const [head, ...body] = rows.filter((r) => r.length > 1);
  return body.map((r) => Object.fromEntries(head.map((h, i) => [h.replace(/^﻿/, ""), r[i] ?? ""])));
}

const res = await fetch(GTFS);
if (!res.ok) throw new Error(`GTFS ${res.status}`);
const files = unzipSync(new Uint8Array(await res.arrayBuffer()));
const read = (n) => csv(strFromU8(files[n]));

const routes = new Map(read("routes.txt").map((r) => [r.route_id, r]));
const stops = new Map(read("stops.txt").map((s) => [s.stop_id, s]));
const trips = read("trips.txt");
const times = new Map();
for (const st of read("stop_times.txt")) {
  if (!times.has(st.trip_id)) times.set(st.trip_id, []);
  times.get(st.trip_id).push([Number(st.stop_sequence), st.stop_id]);
}
const shapes = new Map();
for (const p of read("shapes.txt")) {
  if (!shapes.has(p.shape_id)) shapes.set(p.shape_id, []);
  shapes.get(p.shape_id).push([Number(p.shape_pt_sequence), Number(p.shape_pt_lon), Number(p.shape_pt_lat)]);
}

// The GTFS lists some stations twice (Hellenic Train ids and UIC codes); use the staseis-rt
// station nearest to each GTFS stop so the line joins the stations the app already knows.
const known = (await (await fetch(`${STASEIS}/v2/stops`)).json()).stops
  .filter((r) => r[0].startsWith("proastiakos:"))
  .map(([id, name, lat, lon, modes, lines]) => ({ id, name, lat, lon, modes, lines }));
const metres = (a, b) => {
  const k = Math.PI / 180, x = (b.lon - a.lon) * k * Math.cos(((a.lat + b.lat) / 2) * k), y = (b.lat - a.lat) * k;
  return Math.hypot(x, y) * 6_371_000;
};
function station(gtfsId) {
  const s = stops.get(gtfsId);
  const here = { lat: Number(s.stop_lat), lon: Number(s.stop_lon) };
  const near = known.map((k) => [k, metres(here, k)]).sort((a, b) => a[1] - b[1])[0];
  if (near && near[1] < 600) return near[0];
  return { id: `proastiakos:${gtfsId}`, name: s.stop_name, ...here, modes: ["suburban"], lines: [] };
}

const result = [];
for (const def of LINES) {
  const byDir = new Map(); // "from|to" → longest trip
  const trainNumbers = new Set();
  for (const t of trips) {
    const route = routes.get(t.route_id);
    if (route?.agency_id !== "hellenic-train" || !["106", "109"].includes(route.route_type)) continue;
    const seq = (times.get(t.trip_id) ?? []).sort((a, b) => a[0] - b[0]).map((x) => x[1]);
    if (seq.length < 2) continue;
    const from = stops.get(seq[0])?.stop_name, to = stops.get(seq.at(-1))?.stop_name;
    if (!def.terminals.includes(from) || !def.terminals.includes(to) || from === to) continue;
    trainNumbers.add(route.route_short_name);
    const key = `${from}|${to}`;
    const best = byDir.get(key);
    if (!best || seq.length > best.seq.length || (seq.length === best.seq.length && !best.shape && t.shape_id)) {
      byDir.set(key, { seq, shape: t.shape_id, to });
    }
  }
  if (byDir.size === 0) throw new Error(`${def.id}: no trips`);

  const patterns = [];
  const lineStops = {};
  for (const { seq, shape, to } of byDir.values()) {
    const direction = to === def.terminals[1] ? 1 : 0;
    const pts = (shapes.get(shape) ?? []).sort((a, b) => a[0] - b[0]).map((p) => [p[1], p[2]]);
    const ids = [];
    for (const sid of seq) {
      const k = station(sid);
      ids.push(k.id);
      lineStops[k.id] = { id: k.id, name: k.name, nameEn: null, code: null, lat: k.lat, lon: k.lon, modes: k.modes, lines: [...new Set([...k.lines, def.id])] };
    }
    patterns.push({
      id: `${def.id}-${direction}`,
      headsign: to,
      direction,
      stops: ids,
      shape: pts.length > 1 ? pts : seq.map((s) => [Number(stops.get(s).stop_lon), Number(stops.get(s).stop_lat)]),
    });
  }
  patterns.sort((a, b) => a.direction - b.direction);
  result.push({
    line: {
      id: def.id,
      mode: "suburban",
      label: def.label,
      name: def.name,
      nameEn: def.nameEn,
      color: def.color,
      textColor: "#FFFFFF",
      source: "proastiakos",
    },
    patterns,
    stops: lineStops,
    trainNumbers: [...trainNumbers].sort(),
    headsigns: def.terminals,
  });
  console.log(`  ${def.label}: ${patterns.map((p) => `${p.stops.length} stops / ${p.shape.length} pts`).join(", ")}, ${trainNumbers.size} trains`);
}

await writeFile(out, JSON.stringify({ source: GTFS, lines: result }) + "\n");
console.log(`✓ ${path.relative(process.cwd(), out)}`);
