// OASA Telematics (https://oasa-telematics-api.readthedocs.io). Preferred source for live
// bus/trolley GPS. Served over HTTPS here, so the phone never talks to the plain-HTTP host.
// Its fixes arrive every ~30 s, so we attach the route shape ahead of each bus and let the
// app interpolate between polls.

import { oasaRoutes, parsePredictions, type Prediction, type Routes, type StopArrivalRow, type StopRouteRow } from "../arrivals";
import { cached } from "../cache";
import { env } from "../env";
import { fetchJson } from "../http";
import { bearing, pathAhead, type LonLat } from "../geo";
import type { LineDetail, Vehicle } from "../types";

interface BusLocation {
  VEH_NO: string;
  CS_DATE: string; // "2026-12-19 23:05:25.000", Europe/Athens local time
  CS_LAT: string;
  CS_LNG: string;
  ROUTE_CODE: string;
  VEH_HEADING?: number;
}

function oasa<T>(act: string, p1?: string): Promise<T> {
  const u = new URL(env.oasaUrl);
  u.searchParams.set("act", act);
  if (p1) u.searchParams.set("p1", p1);
  return fetchJson<T>(u.toString(), { timeoutMs: 8_000 });
}

/** Parses OASA's Athens-local timestamp into unix seconds. */
function athensToUnix(s: string): number {
  const [d, t] = s.split(" ");
  const iso = `${d}T${t.slice(0, 8)}`;
  // Find the Athens UTC offset for that instant (handles DST).
  const guess = new Date(`${iso}Z`);
  const local = new Date(guess.toLocaleString("en-US", { timeZone: "Europe/Athens" }));
  const offsetMs = local.getTime() - guess.getTime();
  return Math.floor((guess.getTime() - offsetMs) / 1000);
}

export function busLocations(routeCode: string): Promise<BusLocation[]> {
  return cached(`oasa:loc:${routeCode}`, 10_000, async () => {
    // OASA answers "" or null when no bus is on the route.
    const r = await oasa<BusLocation[] | string | null>("getBusLocation", routeCode);
    return Array.isArray(r) ? r : [];
  });
}

/** Live vehicles for every pattern (route) of a line. */
export async function lineVehicles(detail: LineDetail): Promise<Vehicle[]> {
  const byRoute = await Promise.all(
    detail.patterns.map(async (p) => {
      const routeCode = p.id.replace(/^oasa:/, "");
      const locs = await busLocations(routeCode).catch(() => []);
      return locs.map((l): Vehicle => {
        const pos: LonLat = [Number(l.CS_LNG), Number(l.CS_LAT)];
        const path = pathAhead(pos, p.shape);
        const heading =
          typeof l.VEH_HEADING === "number" ? l.VEH_HEADING : path && path.length > 1 ? bearing(path[0], path[1]) : null;
        return {
          id: `oasa:${l.VEH_NO}`,
          line: detail.line.id,
          mode: detail.line.mode,
          label: l.VEH_NO,
          headsign: p.headsign,
          pattern: p.id,
          lat: pos[1],
          lon: pos[0],
          bearing: heading,
          at: athensToUnix(l.CS_DATE),
          kind: "gps",
          delaySec: null,
          speed: null,
          nextStop: null,
          path,
        };
      });
    }),
  );
  // A bus can be reported on two routes of the same line; keep the freshest fix.
  const seen = new Map<string, Vehicle>();
  for (const v of byRoute.flat()) {
    const prev = seen.get(v.id);
    if (!prev || prev.at < v.at) seen.set(v.id, v);
  }
  return [...seen.values()];
}

/** Live predictions for a stop (OASA stop code). */
export function stopPredictions(stopCode: string): Promise<Prediction[]> {
  return cached(`oasa:arr:${stopCode}`, 15_000, async () => {
    const r = await oasa<StopArrivalRow[] | string | null>("getStopArrivals", stopCode);
    return parsePredictions(Array.isArray(r) ? r : [], Math.floor(Date.now() / 1000));
  });
}

/** Every route OASA runs through a stop, with its line. Has the circular routes the timetable leaves out. */
export function stopRoutes(stopCode: string): Promise<Routes> {
  return cached(`oasa:routes:${stopCode}`, 6 * 3600_000, async () => {
    const r = await oasa<StopRouteRow[] | string | null>("webRoutesForStop", stopCode);
    // Only asked about stops with buses on the way, so "none" is a bad answer; throwing keeps it out of the cache.
    if (!Array.isArray(r) || r.length === 0) throw new Error(`OASA lists no routes for stop ${stopCode}`);
    return oasaRoutes(r);
  });
}
