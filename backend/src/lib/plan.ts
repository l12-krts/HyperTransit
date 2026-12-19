// Trip planning. Primary: our self-hosted MOTIS (OASA + STASY + OSE GTFS, staseis GTFS-RT,
// OSM street graph, nextbike GBFS). Fallback: staseis-rt's planner. Both normalize to `Itinerary`.

import { env } from "./env";
import * as staseis from "./sources/staseis";
import type { Mode } from "./types";

export interface PlanQuery {
  from: [number, number]; // lat, lon
  to: [number, number];
  time?: number; // unix seconds
  arriveBy?: boolean;
  modes?: Mode[]; // allowed transit modes; empty = all
  bike?: boolean; // allow nextbike legs
  n?: number;
}

export interface LegPlace {
  name: string | null;
  stop: string | null;
  lat: number;
  lon: number;
}

export interface Leg {
  kind: "walk" | "ride" | "bike";
  mode: Mode | "walk" | "bike";
  line: string | null;
  lineLabel: string | null;
  color: string | null;
  textColor: string | null;
  headsign: string | null;
  from: LegPlace;
  to: LegPlace;
  departAt: number;
  arriveAt: number;
  realtime: boolean;
  delaySec: number | null;
  distanceM: number | null;
  stops: number | null;
  shape: [number, number][]; // [lon, lat]
  steps: { turn: string; street: string; distanceM: number }[];
}

export interface Itinerary {
  departAt: number;
  arriveAt: number;
  durationSec: number;
  transfers: number;
  walkM: number;
  legs: Leg[];
}

export interface PlanResult {
  planner: "motis" | "staseis";
  itineraries: Itinerary[];
}

// ---------- MOTIS v2 ----------

/** Google encoded polyline with configurable precision (MOTIS uses 6 or 7). */
function decodePolyline(str: string, precision: number): [number, number][] {
  const factor = 10 ** precision;
  const out: [number, number][] = [];
  let lat = 0,
    lon = 0,
    i = 0;
  while (i < str.length) {
    for (const which of [0, 1]) {
      let result = 0,
        shift = 0,
        b: number;
      do {
        b = str.charCodeAt(i++) - 63;
        result |= (b & 0x1f) << shift;
        shift += 5;
      } while (b >= 0x20);
      const delta = result & 1 ? ~(result >> 1) : result >> 1;
      if (which === 0) lat += delta;
      else lon += delta;
    }
    out.push([lon / factor, lat / factor]);
  }
  return out;
}

const MOTIS_MODE: Record<string, Mode | "walk" | "bike"> = {
  WALK: "walk",
  BIKE: "bike",
  RENTAL: "bike",
  SUBWAY: "metro",
  METRO: "metro",
  TRAM: "tram",
  BUS: "bus",
  COACH: "bus",
  TROLLEYBUS: "trolley",
  SUBURBAN: "suburban",
  RAIL: "rail",
  REGIONAL_RAIL: "suburban",
  REGIONAL_FAST_RAIL: "rail",
  LONG_DISTANCE: "rail",
  HIGHSPEED_RAIL: "rail",
  NIGHT_RAIL: "rail",
};

const TO_MOTIS: Record<Mode, string[]> = {
  metro: ["SUBWAY"],
  tram: ["TRAM"],
  bus: ["BUS", "COACH"],
  trolley: ["BUS"], // OSY GTFS tags trolleys as bus (route_type 3/11)
  municipal: ["BUS"],
  suburban: ["SUBURBAN", "REGIONAL_RAIL"],
  rail: ["RAIL", "LONG_DISTANCE", "REGIONAL_FAST_RAIL", "HIGHSPEED_RAIL", "NIGHT_RAIL"],
};

interface MotisPlace {
  name?: string;
  stopId?: string;
  lat: number;
  lon: number;
}

interface MotisLeg {
  mode: string;
  from: MotisPlace;
  to: MotisPlace;
  startTime: string;
  endTime: string;
  scheduledStartTime?: string;
  realTime?: boolean;
  distance?: number;
  routeShortName?: string;
  routeColor?: string;
  routeTextColor?: string;
  headsign?: string;
  routeId?: string;
  intermediateStops?: unknown[];
  legGeometry?: { points: string; precision?: number };
  rental?: unknown;
  steps?: { relativeDirection?: string; streetName?: string; distance?: number }[];
}

const toSec = (iso: string) => Math.floor(new Date(iso).getTime() / 1000);

function mapMotisLeg(l: MotisLeg): Leg {
  const mode = l.rental ? "bike" : (MOTIS_MODE[l.mode] ?? "bus");
  const kind: Leg["kind"] = mode === "walk" ? "walk" : mode === "bike" ? "bike" : "ride";
  const place = (p: MotisPlace): LegPlace => ({ name: p.name ?? null, stop: p.stopId ?? null, lat: p.lat, lon: p.lon });
  const departAt = toSec(l.startTime);
  return {
    kind,
    mode,
    line: l.routeId ?? null,
    lineLabel: l.routeShortName ?? null,
    color: l.routeColor ? `#${l.routeColor.replace("#", "")}` : null,
    textColor: l.routeTextColor ? `#${l.routeTextColor.replace("#", "")}` : null,
    headsign: l.headsign ?? null,
    from: place(l.from),
    to: place(l.to),
    departAt,
    arriveAt: toSec(l.endTime),
    realtime: !!l.realTime,
    delaySec: l.scheduledStartTime ? departAt - toSec(l.scheduledStartTime) : null,
    distanceM: l.distance ?? null,
    stops: l.intermediateStops ? l.intermediateStops.length + 1 : null,
    shape: l.legGeometry ? decodePolyline(l.legGeometry.points, l.legGeometry.precision ?? 7) : [],
    steps: (l.steps ?? []).map((s) => ({
      turn: (s.relativeDirection ?? "CONTINUE").toLowerCase(),
      street: s.streetName ?? "",
      distanceM: Math.round(s.distance ?? 0),
    })),
  };
}

async function planMotis(q: PlanQuery): Promise<PlanResult> {
  const u = new URL("/api/v1/plan", env.motisUrl);
  u.searchParams.set("fromPlace", q.from.join(","));
  u.searchParams.set("toPlace", q.to.join(","));
  if (q.time) u.searchParams.set("time", new Date(q.time * 1000).toISOString());
  if (q.arriveBy) u.searchParams.set("arriveBy", "true");
  if (q.modes?.length) u.searchParams.set("transitModes", [...new Set(q.modes.flatMap((m) => TO_MOTIS[m]))].join(","));
  const access = q.bike ? "WALK,RENTAL" : "WALK";
  u.searchParams.set("preTransitModes", access);
  u.searchParams.set("postTransitModes", access);
  u.searchParams.set("directModes", access);
  u.searchParams.set("numItineraries", String(q.n ?? 4));
  const res = await fetch(u, { signal: AbortSignal.timeout(15_000) });
  if (!res.ok) throw new Error(`MOTIS ${res.status}`);
  const d = (await res.json()) as {
    itineraries: { startTime: string; endTime: string; duration: number; transfers: number; legs: MotisLeg[] }[];
    direct?: { startTime: string; endTime: string; duration: number; transfers: number; legs: MotisLeg[] }[];
  };
  const all = [...(d.itineraries ?? []), ...(d.direct ?? [])];
  return {
    planner: "motis",
    itineraries: all.map((it) => {
      const legs = it.legs.map(mapMotisLeg);
      return {
        departAt: toSec(it.startTime),
        arriveAt: toSec(it.endTime),
        durationSec: it.duration,
        transfers: it.transfers,
        walkM: Math.round(legs.filter((l) => l.kind === "walk").reduce((s, l) => s + (l.distanceM ?? 0), 0)),
        legs,
      };
    }),
  };
}

// ---------- staseis fallback ----------

interface SLeg {
  kind: "walk" | "ride";
  line?: string;
  mode?: string;
  headsign?: string;
  from: { stop: string | null; lat: number; lon: number };
  to: { stop: string | null; lat: number; lon: number };
  depart_at: number;
  arrive_at: number;
  distance_m?: number;
  hops?: number;
  source?: string;
  shape?: [number, number][];
  steps?: { turn: string; street: string; distance_m: number }[];
}

async function planStaseis(q: PlanQuery): Promise<PlanResult> {
  const d = (await staseis.plan({ from: q.from, to: q.to, after: q.time, n: q.n })) as {
    itineraries: { depart_at: number; arrive_at: number; duration_s: number; transfers: number; walk_m: number; legs: SLeg[] }[];
  };
  const lineIndex = new Map((await staseis.lines()).map((l) => [l.id, l]));
  return {
    planner: "staseis",
    itineraries: d.itineraries.map((it) => ({
      departAt: it.depart_at,
      arriveAt: it.arrive_at,
      durationSec: it.duration_s,
      transfers: it.transfers,
      walkM: it.walk_m,
      legs: it.legs.map((l): Leg => {
        const line = l.line ? lineIndex.get(l.line) : undefined;
        return {
          kind: l.kind,
          mode: l.kind === "walk" ? "walk" : ((l.mode as Mode) ?? "bus"),
          line: l.line ?? null,
          lineLabel: line?.label ?? null,
          color: line?.color ?? null,
          textColor: line?.textColor ?? null,
          headsign: l.headsign ?? null,
          from: { name: null, stop: l.from.stop, lat: l.from.lat, lon: l.from.lon },
          to: { name: null, stop: l.to.stop, lat: l.to.lat, lon: l.to.lon },
          departAt: l.depart_at,
          arriveAt: l.arrive_at,
          realtime: l.source != null && l.source !== "timetable",
          delaySec: null,
          distanceM: l.distance_m ?? null,
          stops: l.hops ?? null,
          shape: (l.shape ?? []).map(([la, lo]) => [lo, la]),
          steps: (l.steps ?? []).map((s) => ({ turn: s.turn, street: s.street, distanceM: s.distance_m })),
        };
      }),
    })),
  };
}

export async function plan(q: PlanQuery): Promise<PlanResult> {
  try {
    const r = await planMotis(q);
    if (r.itineraries.length > 0) return r;
  } catch (err) {
    console.warn("MOTIS unavailable, falling back:", (err as Error).message);
  }
  // The fallback can't filter modes, plan bike legs, or arrive-by; it is only a safety net.
  return planStaseis(q);
}
