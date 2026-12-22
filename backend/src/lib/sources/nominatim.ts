// Place search via Nominatim, strictly bounded to the Athens area. Replaces Mapbox Search
// to keep Mapbox usage to the Maps SDK only. Nominatim's usage policy is max 1 req/s with a
// descriptive User-Agent, so calls are serialized through a 1.1 s gate and cached for a day.

import { cached } from "../cache";
import { haversine } from "../geo";
import { numberedAddresses } from "./overpass";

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

export interface Address {
  /** "Τοσίτσα 1", or just the street when nothing nearby has a number. */
  street: string | null;
  houseNumber: string | null;
  area: string | null;
}

/** How far to look for a numbered building. */
const NUMBER_RADIUS_M = 75;
/** Nominatim's own nearest object still counts as "here" up to this far. */
const HIT_RADIUS_M = 120;
/** The nearest number is a bonus on top of the street, so a busy Overpass can't hold up the answer. */
const NUMBER_WAIT_MS = 3_000;

function reverse(la: string, lo: string, lang: string, zoom: number): Promise<{ found: NResult | null }> {
  return cached(`nominatim:rev:${zoom}:${lang}:${la},${lo}`, 24 * 3600_000, async () => {
    await throttle();
    const u = new URL(`${BASE}/reverse`);
    u.searchParams.set("lat", la);
    u.searchParams.set("lon", lo);
    u.searchParams.set("format", "jsonv2");
    u.searchParams.set("addressdetails", "1");
    u.searchParams.set("layer", "address");
    u.searchParams.set("zoom", String(zoom));
    u.searchParams.set("accept-language", lang === "el" ? "el,en" : "en,el");
    const res = await fetch(u, {
      headers: { "user-agent": UA, referer: "https://github.com/hypertransit" },
      signal: AbortSignal.timeout(8_000),
    });
    if (!res.ok) throw new Error(`Nominatim ${res.status}`);
    const r = (await res.json()) as NResult & { error?: string };
    return { found: r.error ? null : r }; // open sea and the like
  });
}

/** The closest street number to a point on the map (a dropped pin). */
export async function reverseGeocode(lat: number, lon: number, lang: string): Promise<Address> {
  // 4 decimals is about 10 m: fine for an address, and it makes the caches useful.
  const [la, lo] = [lat.toFixed(4), lon.toFixed(4)];
  const here: [number, number] = [lon, lat];
  const road = (r: NResult | null) => r?.address?.road ?? r?.address?.pedestrian ?? r?.address?.footway ?? null;

  // Nominatim answers with the nearest object, numbered or not; Overpass finds the nearest number.
  // If Overpass is late it still fills the cache for the next look at this spot.
  const numbers = cached(`overpass:numbers:${la},${lo}`, 24 * 3600_000, () =>
    numberedAddresses(Number(la), Number(lo), NUMBER_RADIUS_M),
  ).catch(() => []);
  const late = new Promise<Awaited<typeof numbers>>((r) => setTimeout(() => r([]), NUMBER_WAIT_MS));
  const [{ found: hit }, near] = await Promise.all([reverse(la, lo, lang, 18), Promise.race([numbers, late])]);

  const a = hit?.address ?? {};
  const area = a.suburb ?? a.neighbourhood ?? a.quarter ?? a.city_district ?? a.city ?? a.town ?? a.village ?? null;
  const hitDistance = hit ? haversine(here, [Number(hit.lon), Number(hit.lat)]) : Infinity;

  const options = near.map((n) => ({ ...n, distance: haversine(here, [n.lon, n.lat]) }));
  if (a.house_number && road(hit) && hitDistance <= HIT_RADIUS_M) {
    options.push({ street: road(hit), houseNumber: a.house_number, lat, lon, distance: hitDistance });
  }
  // Some numbers come without their street's name; those belong to the street we are on.
  const best = options
    .map((o) => ({ ...o, street: o.street ?? road(hit) }))
    .filter((o) => o.street)
    .sort((x, y) => x.distance - y.distance)[0];
  if (best) return { street: `${best.street} ${best.houseNumber}`, houseNumber: best.houseNumber, area };

  const street = hitDistance <= HIT_RADIUS_M || !hit ? road(hit) : (road((await reverse(la, lo, lang, 17)).found) ?? road(hit));
  return { street, houseNumber: null, area };
}
