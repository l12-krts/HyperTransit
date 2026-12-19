import { randomUUID } from "node:crypto";
import { authed } from "@/lib/auth";
import { getDb } from "@/lib/db";
import { HttpError, json } from "@/lib/http";

export const dynamic = "force-dynamic";
const KEEP = 100;

const list = (email: string) =>
  (getDb()
    .prepare("SELECT id, kind, payload, created_at AS createdAt FROM history WHERE email = ? ORDER BY created_at DESC LIMIT 50")
    .all(email) as { id: string; kind: string; payload: string; createdAt: number }[]).map((r) => ({ ...r, payload: JSON.parse(r.payload) }));

export const GET = authed(async (_req, user) => json({ history: list(user.email) }));

export const POST = authed(async (req, user) => {
  const b = (await req.json()) as { kind?: string; payload?: unknown };
  if ((b.kind !== "search" && b.kind !== "trip") || b.payload == null) throw new HttpError(400, "kind (search|trip) and payload required");
  const payload = JSON.stringify(b.payload);
  if (payload.length > 8_000) throw new HttpError(413, "payload too large");
  const db = getDb();
  db.prepare("DELETE FROM history WHERE email = ? AND kind = ? AND payload = ?").run(user.email, b.kind, payload);
  db.prepare("INSERT INTO history (id, email, kind, payload) VALUES (?, ?, ?, ?)").run(randomUUID(), user.email, b.kind, payload);
  db.prepare(
    "DELETE FROM history WHERE email = ? AND id NOT IN (SELECT id FROM history WHERE email = ? ORDER BY created_at DESC LIMIT ?)",
  ).run(user.email, user.email, KEEP);
  return json({ history: list(user.email) });
});

export const DELETE = authed(async (req, user) => {
  const id = new URL(req.url).searchParams.get("id");
  if (id) getDb().prepare("DELETE FROM history WHERE email = ? AND id = ?").run(user.email, id);
  else getDb().prepare("DELETE FROM history WHERE email = ?").run(user.email);
  return json({ history: list(user.email) });
});
