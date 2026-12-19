import { readFile } from "node:fs/promises";
import path from "node:path";
import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { stationIndoor, toIndoorGeoJSON, type OsmElement } from "@/lib/sources/overpass";
import * as staseis from "@/lib/sources/staseis";

export const dynamic = "force-dynamic";
type Ctx = { params: Promise<{ stopId: string }> };

interface Hub {
  stop: string;
  radius?: number;
  levels?: Record<string, string>; // OSM level → display label
  notes?: string[];
}

async function hubs(): Promise<Record<string, Hub>> {
  try {
    return JSON.parse(await readFile(path.join(process.cwd(), "data", "indoor", "hubs.json"), "utf8"));
  } catch {
    return {};
  }
}

async function readSnapshot(key: string): Promise<OsmElement[] | null> {
  try {
    const f = JSON.parse(await readFile(path.join(process.cwd(), "data", "indoor", `${key}.osm.json`), "utf8"));
    return f.elements as OsmElement[];
  } catch {
    return null;
  }
}

/** Indoor map for a station: OSM indoor features + curated level labels for the major hubs. */
export const GET = authed<Ctx>(async (_req, _user, { params }) => {
  const id = decodeURIComponent((await params).stopId);
  const { stop } = await staseis.stopDetail(id);
  if (!stop) throw new HttpError(404, "Unknown station");
  const entry = Object.entries(await hubs()).find(([, h]) => h.stop === id);
  const hub = entry?.[1];
  // Hubs ship a snapshot (scripts/build-indoor.mjs) that can be hand-edited; others go live.
  const snapshot = entry ? await readSnapshot(entry[0]) : null;
  const indoor = snapshot ? toIndoorGeoJSON(snapshot) : await stationIndoor(stop.lat, stop.lon, hub?.radius ?? 220);
  return json(
    {
      station: { id: stop.id, name: stop.name, nameEn: stop.nameEn, lat: stop.lat, lon: stop.lon },
      curated: !!hub,
      levelLabels: hub?.levels ?? {},
      ...indoor,
    },
    { maxAge: 86400 },
  );
});
