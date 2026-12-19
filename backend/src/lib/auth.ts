import { createRemoteJWKSet, jwtVerify, SignJWT } from "jose";
import { env } from "./env";
import { getUser, isWhitelisted } from "./db";
import { HttpError } from "./http";
import type { User } from "./types";

const googleJwks = createRemoteJWKSet(new URL("https://www.googleapis.com/oauth2/v3/certs"));

export interface GoogleIdentity {
  email: string;
  name: string | null;
  picture: string | null;
}

/** Verifies a Google ID token minted for one of our OAuth clients. */
export async function verifyGoogleIdToken(idToken: string): Promise<GoogleIdentity> {
  const audiences = env.googleClientIds;
  if (audiences.length === 0) throw new HttpError(500, "Google client ID not configured");
  const { payload } = await jwtVerify(idToken, googleJwks, {
    issuer: ["https://accounts.google.com", "accounts.google.com"],
    audience: audiences,
  });
  if (typeof payload.email !== "string" || payload.email_verified !== true) {
    throw new HttpError(401, "Unverified Google account");
  }
  return {
    email: payload.email.toLowerCase(),
    name: typeof payload.name === "string" ? payload.name : null,
    picture: typeof payload.picture === "string" ? payload.picture : null,
  };
}

const SESSION_DAYS = 60;

export async function issueSession(email: string): Promise<string> {
  return new SignJWT({})
    .setProtectedHeader({ alg: "HS256" })
    .setSubject(email)
    .setIssuedAt()
    .setExpirationTime(`${SESSION_DAYS}d`)
    .setIssuer("hypertransit")
    .sign(env.sessionSecret);
}

/** Resolves the signed-in user from `Authorization: Bearer`, re-checking the whitelist each time. */
export async function requireUser(req: Request): Promise<User> {
  const header = req.headers.get("authorization") ?? "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : null;
  if (!token) throw new HttpError(401, "Sign in required");
  let email: string;
  try {
    const { payload } = await jwtVerify(token, env.sessionSecret, { issuer: "hypertransit" });
    email = String(payload.sub);
  } catch {
    throw new HttpError(401, "Session expired");
  }
  if (!isWhitelisted(email)) throw new HttpError(403, "Not on the whitelist");
  const row = getUser(email);
  return {
    email,
    name: row?.name ?? null,
    picture: row?.picture ?? null,
    isAdmin: email === env.adminEmail,
  };
}

export async function requireAdmin(req: Request): Promise<User> {
  const user = await requireUser(req);
  if (!user.isAdmin) throw new HttpError(403, "Admin only");
  return user;
}

/** Wraps a route handler with auth + uniform error handling. */
export function authed<C>(
  handler: (req: Request, user: User, ctx: C) => Promise<Response>,
  opts: { admin?: boolean } = {},
) {
  return async (req: Request, ctx: C): Promise<Response> => {
    const { errorResponse } = await import("./http");
    try {
      const user = opts.admin ? await requireAdmin(req) : await requireUser(req);
      return await handler(req, user, ctx);
    } catch (err) {
      return errorResponse(err);
    }
  };
}
