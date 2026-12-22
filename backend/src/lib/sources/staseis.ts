// staseis-rt (https://angelospk.github.io/staseis-rt/): line catalog with official colors,
// patterns + shapes, stop index, STASY metro/tram schedule-estimated positions, Proastiakos,
// alerts, and a MOTIS-backed planner we use as a fallback.

import { readFile } from "node:fs/promises";
import path from "node:path";
import { cached } from "../cache";
import { env } from "../env";
import { fetchJson } from "../http";
import type { Alert, Arrival, Line, LineDetail, Mode, Stop, Vehicle, VehiclesResponse } from "../types";

const base = () => env.staseisUrl;

type LatLon = [number, number];
const flip = (p: LatLon): [number, number] => [p[1], p[0]];

interface SLine {
  id: string;
  mode: string;
  label: string | null; // null for the Proastiakos lines
  name: string;
  name_en: string | null;
  color: string;
  text_color: string;
  source: string;
}

interface SStop {
  id: string;
  name: string;
  name_en?: string | null;
  code?: string | null;
  lat: number;
  lon: number;
  modes: string[];
  lines: string[];
}

interface SVehicle {
  id: string;
  line: string;
  mode: string;
  headsign: string | null;
  label: string | null;
  position: { kind: "gps" | "estimate"; lat: number; lon: number; bearing: number | null; at: number };
  delay_s: number | null;
  next_stop: string | null;
  motion?: { path?: LatLon[] | null; path_beyond?: LatLon[] | null; speed?: number | null } | null;
}

interface SArrival {
  line: string;
  stop: string;
  headsign: string | null;
  at: number;
  scheduled_at: number | null;
  delay_s: number | null;
  source: string;
  run?: string | null; // "proastiakos:run:4224:2026-12-20" — the middle part is the train number
  vehicle: string | null;
  platform: string | null;
  status: string;
}

const MODES: Mode[] = ["metro", "tram", "suburban", "rail", "bus", "trolley", "municipal"];
const toMode = (m: string): Mode => (MODES.includes(m as Mode) ? (m as Mode) : "bus");

/** Proastiakos lines arrive without a label upstream; these are Hellenic Train's own line numbers. */
const SUBURBAN_LABELS: Record<string, string> = {
  "proastiakos:PIRAIR": "A1",
  "proastiakos:CHALKIDA": "A3",
  "proastiakos:KIATO": "A4",
};

export const mapLine = (l: SLine): Line => ({
  id: l.id,
  mode: toMode(l.mode),
  label: l.label || SUBURBAN_LABELS[l.id] || l.id.split(":").pop() || l.id,
  name: l.name,
  nameEn: l.name_en,
  color: l.color,
  textColor: l.text_color,
  source: l.source,
});

const mapStop = (s: SStop): Stop => ({
  id: s.id,
  name: s.name,
  nameEn: s.name_en ?? null,
  code: s.code ?? null,
  lat: s.lat,
  lon: s.lon,
  modes: s.modes.map(toMode),
  lines: s.lines,
});

export function mapVehicle(v: SVehicle): Vehicle {
  const path = [...(v.motion?.path ?? []), ...(v.motion?.path_beyond?.slice(1) ?? [])];
  return {
    id: v.id,
    line: v.line,
    mode: toMode(v.mode),
    label: v.label,
    headsign: v.headsign,
    lat: v.position.lat,
    lon: v.position.lon,
    bearing: v.position.bearing,
    at: v.position.at,
    kind: v.position.kind,
    delaySec: v.delay_s,
    speed: v.motion?.speed ?? null,
    nextStop: v.next_stop,
    path: path.length > 1 ? path.map(flip) : null,
  };
}

/** Proastiakos lines missing (A2) or misdrawn (A1) upstream, built by scripts/build-proastiakos.mjs. */
interface ExtraLine extends LineDetail {
  trainNumbers: string[];
  headsigns: string[];
}

let extrasLoad: Promise<ExtraLine[]> | null = null;
function extras(): Promise<ExtraLine[]> {
  extrasLoad ??= readFile(path.join(process.cwd(), "data", "proastiakos-extra.json"), "utf8")
    .then((t) => (JSON.parse(t) as { lines: ExtraLine[] }).lines)
    .catch((err) => {
      console.warn("proastiakos-extra.json:", (err as Error).message);
      return [];
    });
  return extrasLoad;
}

/** Which extra line a Proastiakos train belongs to, from its train number ("proastiakos:2205" → A2). */
export async function extraLineForTrain(vehicleId: string | null, label?: string | null): Promise<string | null> {
  const n = label ?? vehicleId?.split(":").pop();
  if (!n) return null;
  return (await extras()).find((x) => x.trainNumbers.includes(n))?.line.id ?? null;
}

export function lines(): Promise<Line[]> {
  return cached("staseis:lines", 6 * 3600_000, async () => {
    const d = await fetchJson<{ lines: SLine[] }>(`${base()}/v2/lines`);
    const core = d.lines.map(mapLine);
    const have = new Set(core.map((l) => l.id));
    return [...core, ...(await extras()).map((x) => x.line).filter((l) => !have.has(l.id))];
  });
}

/** A stop's lines, with the extra lines added where they call and removed where they don't. */
async function stopLines(stopId: string, upstream: string[]): Promise<string[]> {
  const xs = await extras();
  const kept = upstream.filter((id) => xs.every((x) => x.line.id !== id || x.stops[stopId]));
  return [...new Set([...kept, ...xs.filter((x) => x.stops[stopId]).map((x) => x.line.id)])];
}

export async function lineDetail(id: string): Promise<LineDetail> {
  const extra = (await extras()).find((x) => x.line.id === id);
  if (extra) return { line: extra.line, patterns: extra.patterns, stops: extra.stops };
  return cached(`staseis:line:${id}`, 6 * 3600_000, async () => {
    const d = await fetchJson<{
      line: SLine;
      patterns: { id: string; headsign: string; direction: number; stops: string[]; shape?: LatLon[] }[];
      stops: Record<string, SStop>;
    }>(`${base()}/v2/lines/${encodeURIComponent(id)}`);
    return {
      line: mapLine(d.line),
      patterns: d.patterns.map((p) => ({
        id: p.id,
        headsign: p.headsign,
        direction: p.direction,
        stops: p.stops,
        shape: (p.shape ?? []).map(flip),
      })),
      stops: Object.fromEntries(Object.entries(d.stops).map(([k, s]) => [k, mapStop(s)])),
    };
  });
}

/** Compact stop index: ~8.5k stops. Rows are [id, name, lat, lon, modes, lines]. */
export function allStops(): Promise<Stop[]> {
  return cached("staseis:stops", 6 * 3600_000, async () => {
    const d = await fetchJson<{ stops: [string, string, number, number, string[], string[]][] }>(
      `${base()}/v2/stops`,
      { timeoutMs: 30_000 },
    );
    return Promise.all(d.stops.map(async ([id, name, lat, lon, modes, ls]) => ({
      id,
      name,
      nameEn: null,
      code: id.startsWith("oasa:") ? id.slice(5) : null,
      lat,
      lon,
      modes: modes.map(toMode),
      // Only Proastiakos stations can be on an extra line.
      lines: id.startsWith("proastiakos:") ? await stopLines(id, ls) : ls,
    })));
  });
}

export function stopDetail(id: string): Promise<{ stop: Stop | null; arrivals: Arrival[] }> {
  return cached(`staseis:stop:${id}`, 15_000, async () => {
    const d = await fetchJson<{ stop?: SStop; arrivals?: SArrival[] }>(
      `${base()}/v2/stops/${encodeURIComponent(id)}`,
    );
    const arrivals = await Promise.all(
      (d.arrivals ?? []).map(async (a) => ({
        ...a,
        // Upstream files A2 trains under A1; their train numbers say otherwise.
        line: a.line.startsWith("proastiakos:")
          ? ((await extraLineForTrain(a.vehicle, a.run?.split(":")[2])) ?? a.line)
          : a.line,
      })),
    );
    const stop = d.stop ? mapStop(d.stop) : null;
    if (stop) stop.lines = await stopLines(stop.id, stop.lines);
    return {
      stop,
      arrivals: arrivals.map((a) => ({
        line: a.line,
        stop: a.stop,
        headsign: a.headsign,
        at: a.at,
        scheduledAt: a.scheduled_at,
        delaySec: a.delay_s,
        kind: a.source === "timetable" ? "timetable" : a.source === "estimate" ? "estimate" : "gps",
        vehicle: a.vehicle,
        platform: a.platform,
      })),
    };
  });
}

function vehiclesFrom(path: string, ttl: number): Promise<VehiclesResponse> {
  return cached(`staseis:${path}`, ttl, async () => {
    const d = await fetchJson<{ updated_at: number; next_update_at: number; vehicles: SVehicle[] }>(
      `${base()}${path}`,
    );
    return { updatedAt: d.updated_at, nextUpdateAt: d.next_update_at, vehicles: d.vehicles.map(mapVehicle) };
  });
}

/** Metro + tram: schedule-estimated (STASY emits no live GPS). */
export const railVehicles = () => vehiclesFrom("/v2/vehicles/rail", 10_000);
/** Proastiakos: GPS where available. A2 trains come filed under A1; their train numbers re-file them. */
export async function suburbanVehicles(): Promise<VehiclesResponse> {
  const r = await vehiclesFrom("/v2/vehicles/suburban", 5_000);
  const vehicles = await Promise.all(
    r.vehicles.map(async (v) => ({ ...v, line: (await extraLineForTrain(v.id, v.label)) ?? v.line })),
  );
  return { ...r, vehicles };
}
/** Any line, used as a fallback for OASA when the telematics API is down. */
export const lineVehicles = (id: string) => vehiclesFrom(`/v2/lines/${encodeURIComponent(id)}/vehicles`, 10_000);

export function alerts(): Promise<Alert[]> {
  return cached("staseis:alerts", 5 * 60_000, async () => {
    const d = await fetchJson<{
      alerts: {
        id: string;
        title: string;
        url: string | null;
        published: number;
        from: string | null;
        until: string | null;
        modes: string[];
        lines: string[];
      }[];
    }>(`${base()}/v2/alerts`);
    return d.alerts.map((a) => ({ ...a, modes: a.modes.map(toMode) }));
  });
}

export interface StaseisPlanQuery {
  from: [number, number]; // lat, lon
  to: [number, number];
  after?: number;
  n?: number;
}

export async function plan(q: StaseisPlanQuery): Promise<unknown> {
  const u = new URL(`${base()}/v2/plan`);
  u.searchParams.set("from", q.from.join(","));
  u.searchParams.set("to", q.to.join(","));
  if (q.after) u.searchParams.set("after", String(q.after));
  u.searchParams.set("n", String(q.n ?? 3));
  return fetchJson(u.toString(), { timeoutMs: 20_000 });
}
