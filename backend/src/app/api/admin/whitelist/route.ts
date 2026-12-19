import { authed } from "@/lib/auth";
import { addToWhitelist, listWhitelist, removeFromWhitelist } from "@/lib/db";
import { env } from "@/lib/env";
import { HttpError, json } from "@/lib/http";

export const dynamic = "force-dynamic";
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export const GET = authed(async () => json({ admin: env.adminEmail, emails: listWhitelist() }), { admin: true });

export const POST = authed(
  async (req) => {
    const { email } = (await req.json()) as { email?: string };
    if (!email || !EMAIL.test(email)) throw new HttpError(400, "Valid email required");
    addToWhitelist(email.trim());
    return json({ emails: listWhitelist() });
  },
  { admin: true },
);

export const DELETE = authed(
  async (req) => {
    const email = new URL(req.url).searchParams.get("email");
    if (!email) throw new HttpError(400, "email required");
    removeFromWhitelist(email);
    return json({ emails: listWhitelist() });
  },
  { admin: true },
);
