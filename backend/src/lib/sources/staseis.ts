// staseis-rt (https://angelospk.github.io/staseis-rt/): line catalog with official colors,
// patterns + shapes, stop index, STASY metro/tram schedule-estimated positions, Proastiakos,
// alerts, and a MOTIS-backed planner we use as a fallback.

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

export function lines(): Promise<Line[]> {
  return cached("staseis:lines", 6 * 3600_000, async () => {
    const d = await fetchJson<{ lines: SLine[] }>(`${base()}/v2/lines`);
    return d.lines.map(mapLine);
  });
}

export function lineDetail(id: string): Promise<LineDetail> {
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
    return d.stops.map(([id, name, lat, lon, modes, ls]) => ({
      id,
      name,
      nameEn: null,
      code: id.startsWith("oasa:") ? id.slice(5) : null,
      lat,
      lon,
      modes: modes.map(toMode),
      lines: ls,
    }));
  });
}

export function stopDetail(id: string): Promise<{ stop: Stop | null; arrivals: Arrival[] }> {
  return cached(`staseis:stop:${id}`, 15_000, async () => {
    const d = await fetchJson<{ stop?: SStop; arrivals?: SArrival[] }>(
      `${base()}/v2/stops/${encodeURIComponent(id)}`,
    );
    return {
      stop: d.stop ? mapStop(d.stop) : null,
      arrivals: (d.arrivals ?? []).map((a) => ({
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
/** Proastiakos: GPS where available. */
export const suburbanVehicles = () => vehiclesFrom("/v2/vehicles/suburban", 5_000);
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
