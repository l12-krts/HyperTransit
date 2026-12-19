import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { bikeStations } from "@/lib/sources/nextbike";

export const dynamic = "force-dynamic";
export const GET = authed(async () => json({ stations: await bikeStations() }, { maxAge: 60 }));
