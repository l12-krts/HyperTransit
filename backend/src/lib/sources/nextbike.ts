// Attica's public bike schemes with an open feed. AMCO runs them for the municipalities on nextbike's
// platform, one GBFS v2 system each. Station info changes rarely; status every minute.
// AMCO's newer "E-Bike Sharing" app (Megara, Ilion, Korydallos …) has no public feed.

import { readFile } from "node:fs/promises";
import path from "node:path";
import { cached } from "../cache";
import { env } from "../env";
import { gbfsStations, type StationInfo, type StationStatus, type SystemInfo } from "../gbfs";
import { fetchJson, PLAIN_AGENT } from "../http";
import type { BikeStation } from "../types";

interface Feeds {
  data: Record<string, { feeds: { name: string; url: string }[] }>;
}

const get = <T>(url: string) => fetchJson<T>(url, { headers: PLAIN_AGENT });

function feedUrls(root: string): Promise<Record<string, string>> {
  return cached(`gbfs:feeds:${root}`, 24 * 3600_000, async () => {
    const d = await get<Feeds>(root);
    const lang = d.data.en ?? d.data.gr ?? Object.values(d.data)[0];
    return Object.fromEntries(lang.feeds.map((f) => [f.name, f.url]));
  });
}

function systemStations(root: string): Promise<BikeStation[]> {
  return cached(`gbfs:stations:${root}`, 60_000, async () => {
    const urls = await feedUrls(root);
    const [system, info, status] = await Promise.all([
      cached(`gbfs:system:${root}`, 24 * 3600_000, () => get<{ data: SystemInfo }>(urls.system_information)),
      get<{ data: { stations: StationInfo[] } }>(urls.station_information),
      get<{ data: { stations: StationStatus[] } }>(urls.station_status),
    ]);
    return gbfsStations(system.data, info.data.stations, status.data.stations);
  });
}

/** Stations of every scheme with live counts. One scheme being down doesn't hide the others. */
export async function bikeStations(): Promise<BikeStation[]> {
  const all = await Promise.allSettled(env.bikeFeeds.map(systemStations));
  const failed = all.filter((r) => r.status === "rejected");
  for (const r of failed) console.warn("Bikes:", (r.reason as Error).message);
  if (failed.length === all.length && failed.length > 0) throw failed[0].reason;
  return all.flatMap((r) => (r.status === "fulfilled" ? r.value : []));
}

/** Docking stations whose place is known but whose bikes aren't counted anywhere public. */
export function unlistedStations(): Promise<BikeStation[]> {
  return cached("bikes:static", 3600_000, async () => {
    const file = JSON.parse(await readFile(path.join(process.cwd(), "data", "bike-stations.json"), "utf8")) as {
      stations: { id: string; name: string; lat: number; lon: number; capacity: number; scheme?: string }[];
    };
    return file.stations.map((s) => ({ ...s, scheme: s.scheme ?? null, operator: null, bikes: 0, docks: 0, live: false }));
  });
}
