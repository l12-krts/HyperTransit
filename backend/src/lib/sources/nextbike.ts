// nextbike GBFS v2 (Greece system). Station info changes rarely; status every minute.

import { cached } from "../cache";
import { env } from "../env";
import { fetchJson } from "../http";
import type { BikeStation } from "../types";

interface Feeds {
  data: Record<string, { feeds: { name: string; url: string }[] }>;
}

async function feedUrls(): Promise<Record<string, string>> {
  return cached("nextbike:feeds", 24 * 3600_000, async () => {
    const d = await fetchJson<Feeds>(env.nextbikeUrl);
    const lang = d.data.en ?? d.data.gr ?? Object.values(d.data)[0];
    return Object.fromEntries(lang.feeds.map((f) => [f.name, f.url]));
  });
}

export function bikeStations(): Promise<BikeStation[]> {
  return cached("nextbike:stations", 60_000, async () => {
    const urls = await feedUrls();
    const [info, status] = await Promise.all([
      fetchJson<{ data: { stations: { station_id: string; name: string; lat: number; lon: number; capacity?: number }[] } }>(
        urls.station_information,
      ),
      fetchJson<{ data: { stations: { station_id: string; num_bikes_available: number; num_docks_available: number }[] } }>(
        urls.station_status,
      ),
    ]);
    const byId = new Map(status.data.stations.map((s) => [s.station_id, s]));
    return info.data.stations.map((s) => {
      const st = byId.get(s.station_id);
      return {
        id: `nextbike:${s.station_id}`,
        name: s.name,
        lat: s.lat,
        lon: s.lon,
        bikes: st?.num_bikes_available ?? 0,
        docks: st?.num_docks_available ?? 0,
        capacity: s.capacity ?? null,
      };
    });
  });
}
