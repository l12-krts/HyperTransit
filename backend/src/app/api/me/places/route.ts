import { randomUUID } from "node:crypto";
import { authed } from "@/lib/auth";
import { getDb } from "@/lib/db";
import { HttpError, json } from "@/lib/http";

export const dynamic = "force-dynamic";

const list = (email: string) =>
  getDb()
    .prepare("SELECT id, kind, name, address, lat, lon, created_at AS createdAt FROM places WHERE email = ? ORDER BY kind, created_at")
    .all(email);

export const GET = authed(async (_req, user) => json({ places: list(user.email) }));

export const POST = authed(async (req, user) => {
  const b = (await req.json()) as { kind?: string; name?: string; address?: string; lat?: number; lon?: number };
  if (!b.kind || !["home", "work", "favorite"].includes(b.kind) || !b.name || typeof b.lat !== "number" || typeof b.lon !== "number") {
    throw new HttpError(400, "kind, name, lat, lon required");
  }
  const db = getDb();
  // Home and Work are singletons.
  if (b.kind !== "favorite") db.prepare("DELETE FROM places WHERE email = ? AND kind = ?").run(user.email, b.kind);
  db.prepare("INSERT INTO places (id, email, kind, name, address, lat, lon) VALUES (?, ?, ?, ?, ?, ?, ?)").run(
    randomUUID(), user.email, b.kind, b.name, b.address ?? null, b.lat, b.lon,
  );
  return json({ places: list(user.email) });
});

export const DELETE = authed(async (req, user) => {
  const id = new URL(req.url).searchParams.get("id");
  if (!id) throw new HttpError(400, "id required");
  getDb().prepare("DELETE FROM places WHERE email = ? AND id = ?").run(user.email, id);
  return json({ places: list(user.email) });
});
