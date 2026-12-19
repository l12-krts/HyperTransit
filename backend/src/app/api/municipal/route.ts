import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { municipalLines } from "@/lib/sources/municipal";

export const dynamic = "force-dynamic";
export const GET = authed(async () => json({ lines: await municipalLines() }, { maxAge: 3600 }));
