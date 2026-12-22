import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { streetsIn } from "@/lib/sources/overpass";
import { parseBox } from "@/lib/streets";

export const dynamic = "force-dynamic";

/** The streets around a walk (?bbox=minLon,minLat,maxLon,maxLat), for the small map on the phone's Lock Screen. */
export const GET = authed(async (req) => {
  const box = parseBox(new URL(req.url).searchParams.get("bbox"));
  if (!box) throw new HttpError(400, "bbox must be minLon,minLat,maxLon,maxLat, at most 5 km across");
  return json({ streets: await streetsIn(box) }, { maxAge: 86400 });
});
