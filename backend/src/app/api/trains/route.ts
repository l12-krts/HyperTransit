import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { allTrains } from "@/lib/vehicles";

export const dynamic = "force-dynamic";
export const GET = authed(async () => json(allTrains()));
