import { authed } from "@/lib/auth";
import { json, nowSec } from "@/lib/http";
import { estimateVehicles } from "@/lib/sources/municipal";
import { vehiclesForLine } from "@/lib/vehicles";

export const dynamic = "force-dynamic";
type Ctx = { params: Promise<{ id: string }> };

export const GET = authed<Ctx>(async (_req, _user, { params }) => {
  const id = decodeURIComponent((await params).id);
  if (id.startsWith("muni:")) {
    const now = nowSec();
    return json({ updatedAt: now, nextUpdateAt: now + 30, vehicles: await estimateVehicles(id) });
  }
  return json(await vehiclesForLine(id));
});
