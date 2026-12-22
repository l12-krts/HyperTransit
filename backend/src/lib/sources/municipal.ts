// Buses outside OASA: municipal lines (δημοτική συγκοινωνία, "muni:…") and KTEL Attikis ("ktel:…").
// Neither publishes GTFS, so lines, stops and timetables are kept in data/municipal/*.json with their
// source and date; see the README there. Three municipalities also have an open live system:
//   Metamorfosi, Nea Ionia → 3pi, which answers the same calls as OASA Telematics
//   Glyfada                → topvision's live map (positions only)

import { readdir, readFile } from "node:fs/promises";
import path from "node:path";
import { mergeArrivals, parsePredictions, type StopArrivalRow } from "../arrivals";
import { cached } from "../cache";
import { pathAhead, type LonLat } from "../geo";
import { fetchJson, nowSec, PLAIN_AGENT } from "../http";
import {
  markerBuses,
  timetableArrivals,
  timetableVehicles,
  type LocalFile,
  type LocalLine,
  type Marker,
} from "../timetable";
import type { Arrival, Line, LineDetail, Stop, Vehicle, VehiclesResponse } from "../types";

const DIR = path.join(process.cwd(), "data", "municipal");

export const isLocal = (id: string) => id.startsWith("muni:") || id.startsWith("ktel:");

function load(): Promise<LocalFile[]> {
  return cached("municipal:files", 10 * 60_000, async () => {
    const names = (await readdir(DIR).catch(() => [] as string[])).filter((n) => n.endsWith(".json")).sort();
    return Promise.all(names.map(async (n) => JSON.parse(await readFile(path.join(DIR, n), "utf8")) as LocalFile));
  });
}

const toLine = (f: LocalFile, l: LocalLine): Line => ({
  id: l.id,
  mode: f.mode,
  label: l.label,
  name: l.name,
  nameEn: l.nameEn ?? null,
  color: l.color,
  textColor: "#ffffff",
  source: l.id.split(":")[0],
  operator: f.operator,
  operatorEn: f.operatorEn,
  note: l.note,
  noteEn: l.noteEn,
});

/** Municipal and KTEL lines, for the catalog. */
export async function localLines(): Promise<Line[]> {
  return (await load()).flatMap((f) => f.lines.map((l) => toLine(f, l)));
}

export async function municipalLines(): Promise<(Line & { area: string; areaEn?: string })[]> {
  return (await load())
    .filter((f) => f.mode === "municipal")
    .flatMap((f) => f.lines.map((l) => ({ ...toLine(f, l), area: f.area, areaEn: f.areaEn })));
}

async function find(id: string): Promise<{ file: LocalFile; line: LocalLine } | null> {
  for (const file of await load()) {
    const line = file.lines.find((l) => l.id === id);
    if (line) return { file, line };
  }
  return null;
}

function stopsOf(f: LocalFile): Stop[] {
  const lines = new Map<string, Set<string>>();
  for (const l of f.lines) for (const p of l.patterns) for (const s of p.stops) lines.set(s, (lines.get(s) ?? new Set()).add(l.id));
  return Object.entries(f.stops).map(([id, s]) => ({
    id,
    name: s.name,
    nameEn: s.nameEn ?? null,
    code: s.code ?? null,
    lat: s.lat,
    lon: s.lon,
    modes: [f.mode],
    lines: [...(lines.get(id) ?? [])],
  }));
}

export function localStops(): Promise<Stop[]> {
  return cached("municipal:stops", 10 * 60_000, async () => (await load()).flatMap(stopsOf));
}

export async function localDetail(id: string): Promise<LineDetail | null> {
  const found = await find(id);
  if (!found) return null;
  const { file, line } = found;
  const used = new Set(line.patterns.flatMap((p) => p.stops));
  return {
    line: toLine(file, line),
    patterns: line.patterns.map((p) => ({ id: p.id, headsign: p.headsign, direction: p.direction, stops: p.stops, shape: p.shape })),
    stops: Object.fromEntries(stopsOf(file).filter((s) => used.has(s.id)).map((s) => [s.id, s])),
  };
}

// ---------- live ----------

interface Position {
  VEH_NO: string;
  CS_LAT: string;
  CS_LNG: string;
}

function threePi<T>(f: LocalFile, act: string, p1: string, ttl: number): Promise<T[]> {
  const u = new URL(f.live!.url);
  u.searchParams.set("act", act);
  u.searchParams.set("p1", p1);
  // It answers "" or null when there is nothing.
  return cached(`3pi:${u}`, ttl, async () => {
    const r = await fetchJson<T[] | string | null>(u.toString(), { timeoutMs: 6_000, headers: PLAIN_AGENT });
    return Array.isArray(r) ? r : [];
  });
}

const areaOf = (id: string) => id.split(":").slice(0, 2).join(":");

async function liveVehicles(f: LocalFile, line: LocalLine): Promise<Vehicle[]> {
  const now = nowSec();
  if (f.live?.provider === "topvision") {
    const url = `${f.live.url}?line=${line.patterns[0].live}`;
    const d = await cached(url, 15_000, () =>
      fetchJson<{ markers?: { marker?: Marker[] | Marker } } | null>(url, { timeoutMs: 6_000, headers: PLAIN_AGENT }),
    );
    return markerBuses([d?.markers?.marker ?? []].flat(), line, now);
  }
  if (f.live?.provider !== "3pi") return [];
  const byRoute = await Promise.all(
    line.patterns.filter((p) => p.live).map(async (p) =>
      (await threePi<Position>(f, "getBusLocation", p.live!, 10_000)).map((v): Vehicle => {
        const here: LonLat = [Number(v.CS_LNG), Number(v.CS_LAT)];
        return {
          id: `${areaOf(line.id)}:bus:${String(v.VEH_NO).replace(/^0+/, "")}`,
          line: line.id,
          mode: f.mode,
          label: String(v.VEH_NO),
          headsign: p.headsign,
          pattern: p.id,
          lat: here[1],
          lon: here[0],
          bearing: null,
          at: now,
          kind: "gps",
          delaySec: null,
          speed: null,
          nextStop: null,
          path: pathAhead(here, p.shape),
        };
      }),
    ),
  );
  return byRoute.flat().filter((v) => v.lat && v.lon);
}

/** Live buses where the municipality has them, else where the timetable puts them. */
export async function localVehicles(id: string): Promise<VehiclesResponse> {
  const now = nowSec();
  const found = await find(id);
  if (!found) return { updatedAt: now, nextUpdateAt: now + 60, vehicles: [] };
  const live = await liveVehicles(found.file, found.line).catch((err: Error) => {
    console.warn(`Live ${id}:`, err.message);
    return [];
  });
  return {
    updatedAt: now,
    nextUpdateAt: now + (found.file.live ? 15 : 30),
    vehicles: live.length > 0 ? live : timetableVehicles(found.file, id, now),
  };
}

export async function localArrivals(stopId: string): Promise<{ stop: Stop | null; arrivals: Arrival[] }> {
  const file = (await load()).find((f) => f.stops[stopId]);
  const stop = (await localStops()).find((s) => s.id === stopId) ?? null;
  if (!file || !stop) return { stop: null, arrivals: [] };
  const now = nowSec();
  const base = timetableArrivals(file, stopId, now);
  if (file.live?.provider !== "3pi" || !stop.code) return { stop, arrivals: base };
  try {
    const routes = new Map(file.lines.flatMap((l) => l.patterns.map((p) => [p.live, { line: l.id, headsign: p.headsign }] as const)));
    const live = parsePredictions(await threePi<StopArrivalRow>(file, "getStopArrivals", stop.code, 15_000), now).flatMap((p): Arrival[] => {
      const route = routes.get(p.route);
      if (!route) return [];
      const vehicle = p.vehicle.replace(/^oasa:0*/, `${areaOf(stopId)}:bus:`);
      return [{ ...route, stop: stopId, at: p.at, scheduledAt: null, delaySec: null, kind: "gps", vehicle, platform: null }];
    });
    return { stop, arrivals: live.length > 0 ? mergeArrivals(live, base) : base };
  } catch (err) {
    console.warn(`Live ${stopId}:`, (err as Error).message);
    return { stop, arrivals: base };
  }
}
