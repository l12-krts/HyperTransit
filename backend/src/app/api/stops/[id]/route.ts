import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { arrivalsForStop } from "@/lib/vehicles";

export const dynamic = "force-dynamic";
type Ctx = { params: Promise<{ id: string }> };

export const GET = authed<Ctx>(async (_req, _user, { params }) => {
  const id = decodeURIComponent((await params).id);
  return json(await arrivalsForStop(id));
});
