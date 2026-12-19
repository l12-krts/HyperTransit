// Place search via Nominatim, strictly bounded to the Athens area. Replaces Mapbox Search
// to keep Mapbox usage to the Maps SDK only. Nominatim's usage policy is max 1 req/s with a
// descriptive User-Agent, so calls are serialized through a 1.1 s gate and cached for a day.

import { cached } from "../cache";

const ATHENS_VIEWBOX = "23.35,38.30,24.15,37.70"; // left,top,right,bottom
const BASE = process.env.NOMINATIM_URL ?? "https://nominatim.openstreetmap.org";
const UA = "HyperTransit/0.1 (self-hosted transit app)";

let gate: Promise<void> = Promise.resolve();
function throttle(): Promise<void> {
  const next = gate.then(() => new Promise<void>((r) => setTimeout(r, 1100)));
  const mine = gate;
  gate = next;
  return mine;
}

export interface Place {
  id: string; // "osm:node:123"
  name: string;
  street: string | null;
  area: string | null;
  lat: number;
  lon: number;
  category: string | null;
  osmType: "node" | "way" | "relation";
  osmId: number;
}

interface NResult {
  osm_type: "node" | "way" | "relation";
  osm_id: number;
  lat: string;
  lon: string;
  name?: string;
  display_name: string;
  category?: string;
  type?: string;
  address?: Record<string, string>;
}

export function searchPlaces(query: string, lang: string): Promise<Place[]> {
  const q = query.trim().toLowerCase().replace(/\s+/g, " ");
  if (q.length < 2) return Promise.resolve([]);
  return cached(`nominatim:${lang}:${q}`, 24 * 3600_000, async () => {
    await throttle();
    const u = new URL(`${BASE}/search`);
    u.searchParams.set("q", q);
    u.searchParams.set("format", "jsonv2");
    u.searchParams.set("addressdetails", "1");
    u.searchParams.set("limit", "12");
    u.searchParams.set("countrycodes", "gr");
    u.searchParams.set("viewbox", ATHENS_VIEWBOX);
    u.searchParams.set("bounded", "1");
    u.searchParams.set("accept-language", lang === "el" ? "el,en" : "en,el");
    const res = await fetch(u, {
      headers: { "user-agent": UA, referer: "https://github.com/hypertransit" },
      signal: AbortSignal.timeout(10_000),
    });
    if (!res.ok) throw new Error(`Nominatim ${res.status}`);
    const rows = (await res.json()) as NResult[];
    return rows.map((r) => {
      const a = r.address ?? {};
      const street = [a.road ?? a.pedestrian ?? a.footway, a.house_number].filter(Boolean).join(" ") || null;
      return {
        id: `osm:${r.osm_type}:${r.osm_id}`,
        name: r.name || r.display_name.split(",")[0],
        street,
        area: a.suburb ?? a.neighbourhood ?? a.city_district ?? a.city ?? a.town ?? null,
        lat: Number(r.lat),
        lon: Number(r.lon),
        category: r.type ?? r.category ?? null,
        osmType: r.osm_type,
        osmId: r.osm_id,
      };
    });
  });
}
