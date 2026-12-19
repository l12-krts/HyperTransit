import { issueSession, verifyGoogleIdToken } from "@/lib/auth";
import { isWhitelisted, upsertUser } from "@/lib/db";
import { env } from "@/lib/env";
import { errorResponse, HttpError, json } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Exchanges a Google ID token for a HyperTransit session, if the email is whitelisted. */
export async function POST(req: Request) {
  try {
    const body = (await req.json().catch(() => ({}))) as { idToken?: string };
    if (!body.idToken) throw new HttpError(400, "idToken required");
    const id = await verifyGoogleIdToken(body.idToken);
    if (!isWhitelisted(id.email)) throw new HttpError(403, "Not on the whitelist");
    upsertUser(id.email, id.name, id.picture);
    const token = await issueSession(id.email);
    return json({ token, user: { ...id, isAdmin: id.email === env.adminEmail } });
  } catch (err) {
    if (err instanceof Error && /JWS|JWT|signature|audience|issuer/i.test(err.message)) {
      return json({ error: "Invalid Google token" }, { status: 401 });
    }
    return errorResponse(err);
  }
}
