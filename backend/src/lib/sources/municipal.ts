// Municipal (δημοτική συγκοινωνία) buses. No municipality in Attica publishes a public live
// feed or GTFS as of 2026-12, so lines are curated as GeoJSON in data/municipal/<area>.json:
//
// { "area": "athens", "operator": "Δήμος Αθηναίων",
//   "lines": [{ "id": "muni:athens:1", "label": "1", "name": "...", "nameEn": "...", "color": "#7a3db8",
//               "shape": [[lon,lat],...], "stops": [{ "id": "...", "name": "...", "lat": 0, "lon": 0 }],
//               "schedule": { "weekday": ["07:00", ...], "saturday": [...], "sunday": [...] } }] }
//
// Positions for these lines are schedule estimates only (kind "estimate"); see estimateVehicles.

import { readdir, readFile } from "node:fs/promises";
import path from "node:path";
import { cached } from "../cache";
import { haversine, type LonLat } from "../geo";
import type { Line, LineDetail, Vehicle } from "../types";

interface MuniLine {
  id: string;
  label: string;
  name: string;
  nameEn?: string;
  color?: string;
  shape: LonLat[];
  stops: { id: string; name: string; nameEn?: string; lat: number; lon: number }[];
  schedule?: { weekday?: string[]; saturday?: string[]; sunday?: string[] };
  /** Typical end-to-end run time, used for estimates. */
  runMinutes?: number;
}

interface MuniFile {
  area: string;
  operator: string;
  lines: MuniLine[];
}

const DIR = path.join(process.cwd(), "data", "municipal");

function load(): Promise<MuniFile[]> {
  return cached("municipal:files", 10 * 60_000, async () => {
    const names = await readdir(DIR).catch(() => [] as string[]);
    const files = await Promise.all(
      names.filter((n) => n.endsWith(".json")).map(async (n) => JSON.parse(await readFile(path.join(DIR, n), "utf8")) as MuniFile),
    );
    return files;
  });
}

const toLine = (l: MuniLine): Line => ({
  id: l.id,
  mode: "municipal",
  label: l.label,
  name: l.name,
  nameEn: l.nameEn ?? null,
  color: l.color ?? "#7a3db8",
  textColor: "#ffffff",
  source: "municipal",
});

export async function municipalLines(): Promise<(Line & { area: string; operator: string })[]> {
  return (await load()).flatMap((f) => f.lines.map((l) => ({ ...toLine(l), area: f.area, operator: f.operator })));
}

export async function municipalDetail(id: string): Promise<LineDetail | null> {
  for (const f of await load()) {
    const l = f.lines.find((x) => x.id === id);
    if (!l) continue;
    return {
      line: toLine(l),
      patterns: [{ id: `${l.id}-0`, headsign: l.stops.at(-1)?.name ?? l.name, direction: 0, stops: l.stops.map((s) => s.id), shape: l.shape }],
      stops: Object.fromEntries(
        l.stops.map((s) => [s.id, { id: s.id, name: s.name, nameEn: s.nameEn ?? null, code: null, lat: s.lat, lon: s.lon, modes: ["municipal"], lines: [l.id] }]),
      ),
    };
  }
  return null;
}

/** Places buses along the shape according to the timetable (Athens local time). */
export async function estimateVehicles(id: string): Promise<Vehicle[]> {
  const line = (await load()).flatMap((f) => f.lines).find((l) => l.id === id);
  if (!line?.schedule || line.shape.length < 2) return [];
  const now = new Date(new Date().toLocaleString("en-US", { timeZone: "Europe/Athens" }));
  const day = now.getDay();
  const times = (day === 0 ? line.schedule.sunday : day === 6 ? line.schedule.saturday : line.schedule.weekday) ?? [];
  const run = (line.runMinutes ?? 45) * 60;
  const nowS = now.getHours() * 3600 + now.getMinutes() * 60 + now.getSeconds();
  const cum: number[] = [0];
  for (let i = 1; i < line.shape.length; i++) cum.push(cum[i - 1] + haversine(line.shape[i - 1], line.shape[i]));
  const total = cum.at(-1)!;
  const out: Vehicle[] = [];
  for (const t of times) {
    const [h, m] = t.split(":").map(Number);
    const elapsed = nowS - (h * 3600 + m * 60);
    if (elapsed < 0 || elapsed > run) continue;
    const dist = (elapsed / run) * total;
    const i = Math.max(0, cum.findIndex((c) => c >= dist) - 1);
    const seg = cum[i + 1] - cum[i] || 1;
    const f = (dist - cum[i]) / seg;
    const [ax, ay] = line.shape[i];
    const [bx, by] = line.shape[i + 1];
    out.push({
      id: `${id}:${t}`,
      line: id,
      mode: "municipal",
      label: null,
      headsign: line.stops.at(-1)?.name ?? null,
      lat: ay + (by - ay) * f,
      lon: ax + (bx - ax) * f,
      bearing: null,
      at: Math.floor(Date.now() / 1000),
      kind: "estimate",
      delaySec: null,
      speed: total / run,
      nextStop: null,
      path: line.shape.slice(i + 1, i + 40),
    });
  }
  return out;
}
