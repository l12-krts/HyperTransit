import { DatabaseSync } from "node:sqlite";
import { mkdirSync } from "node:fs";
import path from "node:path";
import { env } from "./env";

let db: DatabaseSync | null = null;

export function getDb(): DatabaseSync {
  if (db) return db;
  mkdirSync(env.dataDir, { recursive: true });
  db = new DatabaseSync(path.join(env.dataDir, "hypertransit.db"));
  db.exec(`
    PRAGMA journal_mode = WAL;
    CREATE TABLE IF NOT EXISTS whitelist (
      email TEXT PRIMARY KEY,
      added_at INTEGER NOT NULL DEFAULT (unixepoch())
    );
    CREATE TABLE IF NOT EXISTS users (
      email TEXT PRIMARY KEY,
      name TEXT,
      picture TEXT,
      last_seen INTEGER NOT NULL DEFAULT (unixepoch())
    );
    CREATE TABLE IF NOT EXISTS places (
      id TEXT PRIMARY KEY,
      email TEXT NOT NULL,
      kind TEXT NOT NULL CHECK (kind IN ('home','work','favorite')),
      name TEXT NOT NULL,
      address TEXT,
      lat REAL NOT NULL,
      lon REAL NOT NULL,
      created_at INTEGER NOT NULL DEFAULT (unixepoch())
    );
    CREATE TABLE IF NOT EXISTS favorites (
      email TEXT NOT NULL,
      kind TEXT NOT NULL CHECK (kind IN ('line','stop')),
      ref TEXT NOT NULL,
      created_at INTEGER NOT NULL DEFAULT (unixepoch()),
      PRIMARY KEY (email, kind, ref)
    );
    CREATE TABLE IF NOT EXISTS history (
      id TEXT PRIMARY KEY,
      email TEXT NOT NULL,
      kind TEXT NOT NULL CHECK (kind IN ('search','trip')),
      payload TEXT NOT NULL,
      created_at INTEGER NOT NULL DEFAULT (unixepoch())
    );
    CREATE INDEX IF NOT EXISTS history_email ON history (email, created_at DESC);
  `);
  return db;
}

export function isWhitelisted(email: string): boolean {
  const e = email.toLowerCase();
  if (e === env.adminEmail) return true;
  return !!getDb().prepare("SELECT 1 FROM whitelist WHERE email = ?").get(e);
}

export function listWhitelist(): { email: string; addedAt: number }[] {
  return getDb()
    .prepare("SELECT email, added_at AS addedAt FROM whitelist ORDER BY added_at DESC")
    .all() as { email: string; addedAt: number }[];
}

export function addToWhitelist(email: string) {
  getDb().prepare("INSERT OR IGNORE INTO whitelist (email) VALUES (?)").run(email.toLowerCase());
}

export function removeFromWhitelist(email: string) {
  getDb().prepare("DELETE FROM whitelist WHERE email = ?").run(email.toLowerCase());
}

export function upsertUser(email: string, name: string | null, picture: string | null) {
  getDb()
    .prepare(
      `INSERT INTO users (email, name, picture) VALUES (?, ?, ?)
       ON CONFLICT(email) DO UPDATE SET name = excluded.name, picture = excluded.picture, last_seen = unixepoch()`,
    )
    .run(email.toLowerCase(), name, picture);
}

export function getUser(email: string): { email: string; name: string | null; picture: string | null } | null {
  return (getDb().prepare("SELECT email, name, picture FROM users WHERE email = ?").get(email) as never) ?? null;
}
