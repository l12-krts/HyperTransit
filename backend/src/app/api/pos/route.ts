import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { pointsOfService } from "@/lib/sources/opendata";

export const dynamic = "force-dynamic";
/** Ticket sales points, personalized card issuance points, Line 1 lifts. */
export const GET = authed(async () => json({ points: await pointsOfService() }, { maxAge: 86400 }));
