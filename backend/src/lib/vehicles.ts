// Picks the right live source per line/stop and merges arrivals.
//   oasa:*         → OASA Telematics GPS (fallback: staseis, which also uses OASA)
//   stasy:*        → staseis schedule estimates (metro/tram have no public GPS)
//   proastiakos:*  → staseis suburban (GPS from railway.gov.gr)
//   ose:*          → railway.gov.gr stream directly

import { haversine } from "./geo";
import { nowSec } from "./http";
import * as oasa from "./sources/oasa";
import * as staseis from "./sources/staseis";
import { trainVehicles } from "./sources/railway";
import type { Arrival, Stop, Vehicle, VehiclesResponse } from "./types";

export async function vehiclesForLine(lineId: string): Promise<VehiclesResponse> {
  const now = nowSec();
  if (lineId.startsWith("oasa:")) {
    try {
      const detail = await staseis.lineDetail(lineId);
      const vehicles = await oasa.lineVehicles(detail);
      if (vehicles.length > 0) return { updatedAt: now, nextUpdateAt: now + 10, vehicles };
    } catch (err) {
      console.warn(`OASA ${lineId}:`, (err as Error).message);
    }
    return staseis.lineVehicles(lineId);
  }
  if (lineId.startsWith("stasy:")) {
    const r = await staseis.railVehicles();
    return { ...r, vehicles: r.vehicles.filter((v) => v.line === lineId) };
  }
  if (lineId.startsWith("proastiakos:")) {
    const r = await staseis.suburbanVehicles();
    return { ...r, vehicles: r.vehicles.filter((v) => v.line === lineId) };
  }
  if (lineId.startsWith("ose:")) {
    const r = trainVehicles();
    return { updatedAt: r.updatedAt, nextUpdateAt: now + 5, vehicles: r.vehicles.filter((v) => v.line === lineId) };
  }
  return { updatedAt: now, nextUpdateAt: now + 60, vehicles: [] };
}

/** All live OSE trains (intercity + suburban) — shown on the map when the rail layer is selected. */
export function allTrains(): VehiclesResponse {
  const r = trainVehicles();
  return { updatedAt: r.updatedAt, nextUpdateAt: nowSec() + 5, vehicles: r.vehicles };
}

export async function arrivalsForStop(stopId: string): Promise<{ stop: Stop | null; arrivals: Arrival[] }> {
  const base = await staseis.stopDetail(stopId);
  if (!stopId.startsWith("oasa:") || !base.stop) return base;

  // Overlay OASA live predictions on top of the timetable.
  try {
    const details = await Promise.all(base.stop.lines.map((l) => staseis.lineDetail(l).catch(() => null)));
    const routeToLine = new Map<string, string>();
    const headsignByRoute = new Map<string, string>();
    for (const d of details) {
      if (!d) continue;
      for (const p of d.patterns) {
        const rc = p.id.replace(/^oasa:/, "");
        routeToLine.set(rc, d.line.id);
        headsignByRoute.set(rc, p.headsign);
      }
    }
    const live = await oasa.stopArrivals(stopId.slice(5), routeToLine);
    if (live.length === 0) return base;
    const liveLines = new Set(live.map((a) => a.line));
    const horizon = Math.max(...live.map((a) => a.at));
    // Live predictions replace timetable rows for the same line within the live horizon.
    const rest = base.arrivals.filter((a) => !(liveLines.has(a.line) && a.at <= horizon + 60));
    const enriched = live.map((a) => ({
      ...a,
      headsign: a.headsign ?? headsignByRoute.get(a.vehicle ?? "") ?? null,
    }));
    return { stop: base.stop, arrivals: [...enriched, ...rest].sort((a, b) => a.at - b.at) };
  } catch (err) {
    console.warn(`OASA arrivals ${stopId}:`, (err as Error).message);
    return base;
  }
}

/** Vehicles that will pass through a stop soon (next 30 min). */
export async function vehiclesForStop(stopId: string): Promise<VehiclesResponse> {
  const now = nowSec();
  const { stop, arrivals } = await arrivalsForStop(stopId);
  if (!stop) return { updatedAt: now, nextUpdateAt: now + 30, vehicles: [] };
  const soon = arrivals.filter((a) => a.at - now < 30 * 60);
  const wantedIds = new Set(soon.map((a) => a.vehicle).filter((v): v is string => !!v));
  const lines = [...new Set(soon.map((a) => a.line))];
  const results = await Promise.all(lines.map((l) => vehiclesForLine(l).catch(() => null)));
  const here: [number, number] = [stop.lon, stop.lat];
  const vehicles: Vehicle[] = [];
  for (const r of results) {
    for (const v of r?.vehicles ?? []) {
      if (wantedIds.has(v.id)) vehicles.push(v);
      // Without vehicle IDs, keep vehicles whose path ahead passes the stop.
      else if (v.path?.some((p) => haversine(p, here) < 60)) vehicles.push(v);
    }
  }
  const nextUpdateAt = Math.min(now + 15, ...results.filter(Boolean).map((r) => r!.nextUpdateAt));
  return { updatedAt: now, nextUpdateAt, vehicles };
}
