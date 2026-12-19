import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { placeDetails } from "@/lib/sources/overpass";

export const dynamic = "force-dynamic";
type Ctx = { params: Promise<{ osm: string }> };

/** GET /api/places/node:123 — OSM tags, hours, contact and images for a place. */
export const GET = authed<Ctx>(async (_req, _user, { params }) => {
  const [type, id] = decodeURIComponent((await params).osm).replace(/^osm:/, "").split(":");
  if (!["node", "way", "relation"].includes(type) || !/^\d+$/.test(id ?? "")) throw new HttpError(400, "Use node:123");
  const details = await placeDetails(type, Number(id));
  if (!details) throw new HttpError(404, "Not found");
  return json(details, { maxAge: 86400 });
});
