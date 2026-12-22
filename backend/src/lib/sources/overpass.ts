// OpenStreetMap via Overpass: place details (hours, phone, images) and station indoor data
// (levels, platforms, corridors, entrances, lifts, escalators, ticket machines).

import { cached } from "../cache";
import { env } from "../env";
import { UpstreamError } from "../http";

export interface OsmElement {
  type: "node" | "way" | "relation";
  id: number;
  lat?: number;
  lon?: number;
  center?: { lat: number; lon: number };
  geometry?: { lat: number; lon: number }[];
  tags?: Record<string, string>;
}

// Public Overpass servers are often at capacity; try mirrors in order.
const MIRRORS = [
  env.overpassUrl,
  "https://overpass.kumi.systems/api/interpreter",
  "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
];

async function overpass(query: string, timeoutMs = 25_000): Promise<OsmElement[]> {
  let last: UpstreamError | null = null;
  for (const url of [...new Set(MIRRORS)]) {
    try {
      const res = await fetch(url, {
        method: "POST",
        headers: {
          "content-type": "application/x-www-form-urlencoded",
          accept: "application/json",
          "user-agent": "HyperTransit/0.1 (self-hosted transit app)",
        },
        body: `data=${encodeURIComponent(query)}`,
        signal: AbortSignal.timeout(timeoutMs),
      });
      if (!res.ok) {
        last = new UpstreamError(url, res.status);
        continue;
      }
      return ((await res.json()) as { elements: OsmElement[] }).elements;
    } catch {
      last = new UpstreamError(url, 504);
    }
  }
  throw last ?? new UpstreamError(env.overpassUrl, 504);
}

export interface PlaceDetails {
  id: string;
  name: string | null;
  tags: {
    openingHours: string | null;
    phone: string | null;
    website: string | null;
    wheelchair: string | null;
    cuisine: string | null;
    description: string | null;
  };
  images: string[];
  raw: Record<string, string>;
}

/** Resolves image-ish OSM tags into direct image URLs. */
function imagesFromTags(t: Record<string, string>): string[] {
  const out: string[] = [];
  if (t.image?.startsWith("http")) out.push(t.image);
  const commons = t.wikimedia_commons ?? (t.image?.startsWith("File:") ? t.image : undefined);
  if (commons?.startsWith("File:")) {
    out.push(`https://commons.wikimedia.org/wiki/Special:FilePath/${encodeURIComponent(commons.slice(5))}?width=1024`);
  }
  if (t.mapillary) out.push(`mapillary:${t.mapillary}`); // resolved client-side via Mapillary embed
  return out;
}

export function placeDetails(osmType: string, osmId: number): Promise<PlaceDetails | null> {
  return cached(`osm:place:${osmType}:${osmId}`, 24 * 3600_000, async () => {
    const [el] = await overpass(`[out:json][timeout:20];${osmType}(${osmId});out tags center;`);
    if (!el) return null;
    const t = el.tags ?? {};
    let images = imagesFromTags(t);
    // Wikidata often carries a lead image (P18) when OSM doesn't.
    if (images.length === 0 && t.wikidata) {
      try {
        const wd = (await (
          await fetch(`https://www.wikidata.org/wiki/Special:EntityData/${t.wikidata}.json`, {
            signal: AbortSignal.timeout(8000),
          })
        ).json()) as { entities: Record<string, { claims?: { P18?: { mainsnak: { datavalue: { value: string } } }[] } }> };
        const file = wd.entities[t.wikidata]?.claims?.P18?.[0]?.mainsnak.datavalue.value;
        if (file) images = [`https://commons.wikimedia.org/wiki/Special:FilePath/${encodeURIComponent(file)}?width=1024`];
      } catch {
        /* optional */
      }
    }
    return {
      id: `osm:${osmType}:${osmId}`,
      name: t.name ?? null,
      tags: {
        openingHours: t.opening_hours ?? null,
        phone: t.phone ?? t["contact:phone"] ?? null,
        website: t.website ?? t["contact:website"] ?? null,
        wheelchair: t.wheelchair ?? null,
        cuisine: t.cuisine ?? null,
        description: t.description ?? null,
      },
      images,
      raw: t,
    };
  });
}

// ---------- Indoor ----------

export type IndoorKind =
  | "platform"
  | "corridor"
  | "room"
  | "area"
  | "entrance"
  | "elevator"
  | "escalator"
  | "stairs"
  | "ticket"
  | "validator"
  | "toilets"
  | "shop"
  | "info";

export interface IndoorFeature {
  type: "Feature";
  id: string;
  properties: { kind: IndoorKind; level: string | null; name: string | null; ref: string | null; extra: Record<string, string> };
  geometry:
    | { type: "Point"; coordinates: [number, number] }
    | { type: "LineString"; coordinates: [number, number][] }
    | { type: "Polygon"; coordinates: [number, number][][] };
}

function classify(t: Record<string, string>): IndoorKind | null {
  if (t.railway === "platform" || t.public_transport === "platform") return "platform";
  if (t.railway === "subway_entrance" || t.entrance) return "entrance";
  if (t.highway === "elevator" || t.elevator === "yes") return "elevator";
  if (t.conveying || t.highway === "escalator") return "escalator";
  if (t.highway === "steps") return "stairs";
  if (t.vending === "public_transport_tickets" || t.amenity === "ticket_validator") return t.amenity === "ticket_validator" ? "validator" : "ticket";
  if (t.shop === "ticket" || t.amenity === "ticket_office") return "ticket";
  if (t.amenity === "toilets") return "toilets";
  if (t.shop) return "shop";
  if (t.tourism === "information" || t.information) return "info";
  if (t.indoor === "corridor" || t.highway === "corridor") return "corridor";
  if (t.indoor === "room") return "room";
  if (t.indoor === "area" || t.indoor === "level") return "area";
  return null;
}

/** Converts raw OSM elements into the indoor GeoJSON the app renders. */
export function toIndoorGeoJSON(els: OsmElement[]) {
  const features: IndoorFeature[] = [];
  const levels = new Set<string>();
  for (const el of els) {
    const t = el.tags ?? {};
    const kind = classify(t);
    if (!kind) continue;
    const level = t.level ?? t["level:ref"] ?? (t.layer ? String(t.layer) : null);
    if (level) level.split(";").forEach((l) => levels.add(l.trim()));
    let geometry: IndoorFeature["geometry"] | null = null;
    if (el.type === "node" && el.lat != null && el.lon != null) {
      geometry = { type: "Point", coordinates: [el.lon, el.lat] };
    } else if (el.geometry && el.geometry.length > 1) {
      const coords = el.geometry.map((g) => [g.lon, g.lat] as [number, number]);
      const closed = coords.length > 3 && coords[0][0] === coords.at(-1)![0] && coords[0][1] === coords.at(-1)![1];
      geometry = closed && kind !== "stairs" ? { type: "Polygon", coordinates: [coords] } : { type: "LineString", coordinates: coords };
    } else if (el.center) {
      geometry = { type: "Point", coordinates: [el.center.lon, el.center.lat] };
    }
    if (!geometry) continue;
    features.push({
      type: "Feature",
      id: `${el.type}/${el.id}`,
      properties: {
        kind,
        level,
        name: t.name ?? t["name:en"] ?? null,
        ref: t.ref ?? t["local_ref"] ?? null,
        extra: Object.fromEntries(
          Object.entries(t).filter(([k]) => ["wheelchair", "conveying", "incline", "opening_hours", "name:en", "description"].includes(k)),
        ),
      },
      geometry,
    });
  }
  const sortedLevels = [...levels].filter((l) => l !== "").sort((x, y) => Number(y) - Number(x));
  return { type: "FeatureCollection" as const, levels: sortedLevels, features };
}

/** All indoor-relevant OSM features within `radius` m of a station, live from Overpass. */
export function stationIndoor(lat: number, lon: number, radius = 220) {
  const key = `osm:indoor:${lat.toFixed(5)},${lon.toFixed(5)}:${radius}`;
  return cached(key, 7 * 24 * 3600_000, async () => {
    const a = `(around:${radius},${lat},${lon})`;
    const els = await overpass(`[out:json][timeout:30];
      (
        nwr["indoor"]${a};
        nwr["railway"~"^(platform|subway_entrance)$"]${a};
        nwr["public_transport"="platform"]${a};
        nwr["highway"~"^(elevator|steps|corridor|escalator)$"]${a};
        nwr["conveying"]${a};
        nwr["entrance"]${a};
        nwr["vending"="public_transport_tickets"]${a};
        nwr["amenity"~"^(ticket_validator|toilets)$"]${a};
        nwr["shop"="ticket"]${a};
      );
      out geom tags;`);
    return toIndoorGeoJSON(els);
  });
}

export interface NumberedAddress {
  street: string | null;
  houseNumber: string;
  lat: number;
  lon: number;
}

/** Everything with a street number within `radius` metres. */
export async function numberedAddresses(lat: number, lon: number, radius: number): Promise<NumberedAddress[]> {
  const rows = await overpass(
    `[out:json][timeout:5];nwr["addr:housenumber"](around:${radius},${lat},${lon});out tags center 80;`,
    5_000,
  );
  return rows.flatMap((e) => {
    const at = e.center ?? (e.lat !== undefined && e.lon !== undefined ? { lat: e.lat, lon: e.lon } : null);
    const houseNumber = e.tags?.["addr:housenumber"];
    return at && houseNumber ? [{ street: e.tags?.["addr:street"] ?? null, houseNumber, ...at }] : [];
  });
}
