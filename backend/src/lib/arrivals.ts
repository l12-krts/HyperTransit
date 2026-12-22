// Turns OASA's live predictions, which only name a route code, into arrivals of a line we know.

import type { Arrival, LineDetail } from "./types";

/** OASA sends codes as numbers from some calls and as strings from others; here they are always strings. */
type Code = string | number;

export interface StopArrivalRow {
  route_code: Code;
  veh_code: Code;
  btime2: Code; // minutes until arrival
}

export interface StopRouteRow {
  RouteCode: Code;
  RouteDescr: string | null;
  LineID: string;
}

export interface Prediction {
  route: string;
  vehicle: string;
  at: number;
}

export interface RouteInfo {
  line: string;
  headsign: string | null;
}

export type Routes = Map<string, RouteInfo>;

/** Bus numbers have five digits ("07075"), as in OASA's positions; its arrivals drop the leading zero. */
const busId = (code: Code) => `oasa:${String(code).replace(/^oasa:/, "").padStart(5, "0")}`;

export function parsePredictions(rows: StopArrivalRow[], now: number): Prediction[] {
  const seen = new Map<string, Prediction>();
  for (const r of rows) {
    const p = { route: String(r.route_code), vehicle: busId(r.veh_code), at: now + Number(r.btime2) * 60 };
    // OASA repeats some rows word for word.
    seen.set(`${p.route}|${p.vehicle}|${p.at}`, p);
  }
  return [...seen.values()];
}

/** Routes the timetable knows, from the patterns of its lines. */
export function timetableRoutes(details: (LineDetail | null)[]): Routes {
  const routes: Routes = new Map();
  for (const d of details) {
    for (const p of d?.patterns ?? []) {
      routes.set(p.id.replace(/^oasa:/, ""), { line: d!.line.id, headsign: p.headsign });
    }
  }
  return routes;
}

/** "*** ΠΛ. ΧΟΛΑΡΓΟΥ -  ΑΚΑΔΗΜΙΑ [ΝΥΧΤΕΡΙΝΗ] " → "ΠΛ. ΧΟΛΑΡΓΟΥ - ΑΚΑΔΗΜΙΑ (ΝΥΧΤΕΡΙΝΗ)", as the timetable writes it. */
const cleanName = (s: string | null) =>
  (s ?? "")
    .replace(/^[\s*]+/, "")
    .replace(/\[/g, "(")
    .replace(/\]/g, ")")
    .replace(/\s+/g, " ")
    .trim() || null;

/** Routes OASA itself lists for a stop. */
export const oasaRoutes = (rows: StopRouteRow[]): Routes =>
  new Map(rows.map((r) => [String(r.RouteCode), { line: `oasa:${r.LineID.trim()}`, headsign: cleanName(r.RouteDescr) }]));

/**
 * Finds the line of every prediction: first in the timetable, then in OASA's own routes for the stop,
 * which are asked for only when the timetable lacks a code. A prediction whose line is still unknown
 * is left out: the apps could show neither its number nor its page.
 */
export async function resolveArrivals(
  stop: string,
  predictions: Prediction[],
  timetable: Routes,
  oasa: () => Promise<Routes>,
  isLine: (id: string) => Promise<boolean>,
): Promise<{ arrivals: Arrival[]; unresolved: string[] }> {
  const missing = predictions.some((p) => !timetable.has(p.route));
  const fallback: Routes = missing ? await oasa().catch(() => new Map()) : new Map();
  const arrivals: Arrival[] = [];
  const unresolved = new Set<string>();
  for (const p of predictions) {
    let route = timetable.get(p.route);
    if (!route) {
      const r = fallback.get(p.route);
      if (r && (await isLine(r.line))) route = r;
    }
    if (!route) {
      unresolved.add(p.route);
      continue;
    }
    arrivals.push({
      line: route.line,
      stop,
      headsign: route.headsign,
      at: p.at,
      scheduledAt: null,
      delaySec: null,
      kind: "gps",
      vehicle: p.vehicle,
      platform: null,
    });
  }
  return { arrivals, unresolved: [...unresolved] };
}

/** Line and direction. Notes in brackets and spacing differ between sources and variants, so they don't count. */
const wayOf = (a: Arrival) =>
  `${a.line}|${(a.headsign ?? "").replace(/\([^()]*\)/g, "").normalize("NFD").replace(/[^\p{L}\p{N}]/gu, "").toUpperCase()}`;

/**
 * Live arrivals replace the timetable's rows for the same bus, and those of the same line and direction
 * up to its last live bus. Later departures stay: OASA only predicts buses already on the road.
 */
export function mergeArrivals(live: Arrival[], base: Arrival[]): Arrival[] {
  const horizon = new Map<string, number>();
  for (const a of live) horizon.set(wayOf(a), Math.max(a.at, horizon.get(wayOf(a)) ?? 0));
  const buses = new Set(live.map((a) => a.vehicle));
  const rest = base.filter(
    (a) => !(a.vehicle && buses.has(busId(a.vehicle))) && a.at > (horizon.get(wayOf(a)) ?? -Infinity) + 60,
  );
  // OASA has no schedule, so keep what the timetable knew about the same bus.
  const merged = live.map((a) => {
    const known = base.find((b) => b.scheduledAt !== null && b.vehicle && busId(b.vehicle) === a.vehicle && b.line === a.line);
    return known ? { ...a, scheduledAt: known.scheduledAt, delaySec: known.delaySec } : a;
  });
  return [...merged, ...rest].sort((a, b) => a.at - b.at);
}
