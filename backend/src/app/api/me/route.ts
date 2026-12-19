import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
export const dynamic = "force-dynamic";
export const GET = authed(async (_req, user) => json({ user }));
