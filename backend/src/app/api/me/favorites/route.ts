import { authed } from "@/lib/auth";
import { getDb } from "@/lib/db";
import { HttpError, json } from "@/lib/http";

export const dynamic = "force-dynamic";

const list = (email: string) =>
  getDb().prepare("SELECT kind, ref, created_at AS createdAt FROM favorites WHERE email = ? ORDER BY created_at").all(email);

function parse(kind: unknown, ref: unknown): { kind: string; ref: string } {
  if ((kind !== "line" && kind !== "stop") || typeof ref !== "string" || !ref) throw new HttpError(400, "kind (line|stop) and ref required");
  return { kind, ref };
}

export const GET = authed(async (_req, user) => json({ favorites: list(user.email) }));

export const POST = authed(async (req, user) => {
  const b = (await req.json()) as { kind?: string; ref?: string };
  const f = parse(b.kind, b.ref);
  getDb().prepare("INSERT OR IGNORE INTO favorites (email, kind, ref) VALUES (?, ?, ?)").run(user.email, f.kind, f.ref);
  return json({ favorites: list(user.email) });
});

export const DELETE = authed(async (req, user) => {
  const q = new URL(req.url).searchParams;
  const f = parse(q.get("kind"), q.get("ref"));
  getDb().prepare("DELETE FROM favorites WHERE email = ? AND kind = ? AND ref = ?").run(user.email, f.kind, f.ref);
  return json({ favorites: list(user.email) });
});
