import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { localStops } from "@/lib/sources/municipal";
import * as staseis from "@/lib/sources/staseis";

export const dynamic = "force-dynamic";

/** Compact stop index (~8.5k) for local station search and the bus-stop map layer. */
export const GET = authed(async () => {
  const stops = (await Promise.all([staseis.allStops(), localStops()])).flat();
  // Rows: [id, name, lat, lon, modes, lines] — about 4x smaller than objects.
  return json({ stops: stops.map((s) => [s.id, s.name, s.lat, s.lon, s.modes, s.lines]) }, { maxAge: 6 * 3600 });
});
