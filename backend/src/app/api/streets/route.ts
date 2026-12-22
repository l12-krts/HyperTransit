import { readFile } from "node:fs/promises";
import path from "node:path";
import { gunzipSync } from "node:zlib";
import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { streetsIn } from "@/lib/sources/overpass";
import { COVERED, parseBox, streetsInside, type Box, type Street } from "@/lib/streets";

export const dynamic = "force-dynamic";

let packed: Promise<Buffer | null> | undefined;

/** Greater Athens ships with the backend; the public OpenStreetMap servers, often down, cover the rest. */
async function find(box: Box): Promise<Street[]> {
  const [w, s, e, n] = box;
  if (w >= COVERED[0] && s >= COVERED[1] && e <= COVERED[2] && n <= COVERED[3]) {
    packed ??= readFile(path.join(process.cwd(), "data", "streets.bin.gz")).then(gunzipSync, () => null);
    const file = await packed;
    if (file) return streetsInside(file, box);
  }
  return streetsIn(box);
}

/** The streets around a walk (?bbox=minLon,minLat,maxLon,maxLat), for the small map on the phone's Lock Screen. */
export const GET = authed(async (req) => {
  const box = parseBox(new URL(req.url).searchParams.get("bbox"));
  if (!box) throw new HttpError(400, "bbox must be minLon,minLat,maxLon,maxLat, at most 5 km across");
  return json({ streets: await find(box) }, { maxAge: 86400 });
});
