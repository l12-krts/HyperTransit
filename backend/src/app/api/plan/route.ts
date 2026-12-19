import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { plan } from "@/lib/plan";
import type { Mode } from "@/lib/types";

export const dynamic = "force-dynamic";

const coord = (s: string | null): [number, number] => {
  const [lat, lon] = (s ?? "").split(",").map(Number);
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) throw new HttpError(400, "from/to must be lat,lon");
  return [lat, lon];
};

/** GET /api/plan?from=lat,lon&to=lat,lon&time=unix&arriveBy=1&modes=metro,bus&bike=1 */
export const GET = authed(async (req) => {
  const q = new URL(req.url).searchParams;
  const result = await plan({
    from: coord(q.get("from")),
    to: coord(q.get("to")),
    time: q.get("time") ? Number(q.get("time")) : undefined,
    arriveBy: q.get("arriveBy") === "1",
    modes: (q.get("modes")?.split(",").filter(Boolean) as Mode[]) ?? undefined,
    bike: q.get("bike") === "1",
    n: q.get("n") ? Math.min(6, Number(q.get("n"))) : undefined,
  });
  return json(result);
});
