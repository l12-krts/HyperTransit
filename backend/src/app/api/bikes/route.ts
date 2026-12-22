import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { bikeStations, unlistedStations } from "@/lib/sources/nextbike";

export const dynamic = "force-dynamic";

/** `?all=1` adds stations without live counts, for apps that know the `live` field and won't show them as empty. */
export const GET = authed(async (req) => {
  const all = new URL(req.url).searchParams.get("all") === "1";
  const [live, rest] = await Promise.all([bikeStations(), all ? unlistedStations() : []]);
  return json({ stations: [...live, ...rest] }, { maxAge: 60 });
});
