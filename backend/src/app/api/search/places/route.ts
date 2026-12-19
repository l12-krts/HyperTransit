import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { searchPlaces } from "@/lib/sources/nominatim";

export const dynamic = "force-dynamic";

/** Athens-bounded Nominatim search. Stations are searched on-device, not here. */
export const GET = authed(async (req) => {
  const q = new URL(req.url).searchParams;
  const lang = q.get("lang") === "el" ? "el" : "en";
  return json({ places: await searchPlaces(q.get("q") ?? "", lang) }, { maxAge: 3600 });
});
