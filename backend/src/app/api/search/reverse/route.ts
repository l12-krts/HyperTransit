import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { reverseGeocode } from "@/lib/sources/nominatim";

export const dynamic = "force-dynamic";

/** GET /api/search/reverse?lat=&lon=&lang= — closest street number to a dropped pin. */
export const GET = authed(async (req) => {
  const q = new URL(req.url).searchParams;
  const [lat, lon] = [Number(q.get("lat") ?? NaN), Number(q.get("lon") ?? NaN)];
  if (!(Math.abs(lat) <= 90) || !(Math.abs(lon) <= 180)) throw new HttpError(400, "lat and lon required");
  return json(await reverseGeocode(lat, lon, q.get("lang") === "el" ? "el" : "en"), { maxAge: 3600 });
});
