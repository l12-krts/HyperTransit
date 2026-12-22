// Turns a GBFS v2 system (its info, stations and their status) into the app's bike stations.

import type { BikeStation } from "./types";

export interface StationInfo {
  station_id: string;
  name: string;
  lat: number;
  lon: number;
  capacity?: number;
}

export interface StationStatus {
  station_id: string;
  num_bikes_available?: number;
  num_docks_available?: number;
  is_renting?: boolean | number;
}

export interface SystemInfo {
  name?: string;
  operator?: string;
}

export function gbfsStations(system: SystemInfo, info: StationInfo[], status: StationStatus[]): BikeStation[] {
  const byId = new Map(status.map((s) => [s.station_id, s]));
  return info.map((s) => {
    const st = byId.get(s.station_id);
    return {
      id: `nextbike:${s.station_id}`,
      name: s.name.trim(),
      lat: s.lat,
      lon: s.lon,
      bikes: st?.num_bikes_available ?? 0,
      docks: st?.num_docks_available ?? 0,
      capacity: s.capacity ?? null,
      scheme: system.name?.trim() || null,
      operator: system.operator?.trim() || null,
      live: true,
    };
  });
}
