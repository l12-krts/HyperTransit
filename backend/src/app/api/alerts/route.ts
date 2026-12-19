import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import * as staseis from "@/lib/sources/staseis";

export const dynamic = "force-dynamic";
export const GET = authed(async () => json({ alerts: await staseis.alerts() }, { maxAge: 300 }));
