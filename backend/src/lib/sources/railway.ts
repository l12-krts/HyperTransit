// Live Hellenic Train / OSE positions from railway.gov.gr's server-sent event stream.
// One long-lived connection per backend process; the latest snapshot lives in memory.

import { env } from "../env";
import type { Mode, Vehicle } from "../types";

interface TrainPosition {
  id: string;
  scheduleId: string | null;
  trainNumber: string | null;
  serviceType: string | null; // "Suburban", "InterCity", …
  origin: string | null;
  destination: string | null;
  nextStation: string | null;
  nextStationId: string | null;
  delay: number | null; // minutes
  corridor: string | null;
  lat: number | null;
  lng: number | null;
  speed: number | null; // m/s
  course: number | null;
  timestamp: string;
  approximate?: boolean;
  locomotiveStatus?: string;
}

const state = {
  positions: new Map<string, TrainPosition>(),
  updatedAt: 0,
  started: false,
};

function ingest(event: string, data: string) {
  if (event !== "trainPositionsUx") return;
  try {
    const { positions } = JSON.parse(data) as { positions: TrainPosition[] };
    const fresh = new Map<string, TrainPosition>();
    for (const p of positions) if (p.lat != null && p.lng != null) fresh.set(p.id, p);
    state.positions = fresh;
    state.updatedAt = Math.floor(Date.now() / 1000);
  } catch {
    /* partial frame; ignore */
  }
}

async function connect(): Promise<void> {
  const res = await fetch(env.railwayStreamUrl, {
    headers: { accept: "text/event-stream", "user-agent": "HyperTransit/0.1" },
  });
  if (!res.ok || !res.body) throw new Error(`railway stream ${res.status}`);
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  let buf = "";
  for (;;) {
    const { value, done } = await reader.read();
    if (done) return;
    buf += value;
    let idx: number;
    while ((idx = buf.indexOf("\n\n")) >= 0) {
      const frame = buf.slice(0, idx);
      buf = buf.slice(idx + 2);
      let event = "message";
      const data: string[] = [];
      for (const line of frame.split("\n")) {
        if (line.startsWith("event:")) event = line.slice(6).trim();
        else if (line.startsWith("data:")) data.push(line.slice(5).trimStart());
      }
      ingest(event, data.join("\n"));
    }
  }
}

/** Starts the stream once and keeps it alive with backoff. */
export function ensureRailwayStream() {
  if (state.started) return;
  state.started = true;
  (async () => {
    let backoff = 2_000;
    for (;;) {
      try {
        await connect();
        backoff = 2_000;
      } catch (err) {
        console.warn("railway stream:", (err as Error).message);
      }
      await new Promise((r) => setTimeout(r, backoff));
      backoff = Math.min(backoff * 2, 60_000);
    }
  })();
}

const modeFor = (p: TrainPosition): Mode => (p.serviceType?.toLowerCase() === "suburban" ? "suburban" : "rail");

export function trainVehicles(): { updatedAt: number; vehicles: Vehicle[] } {
  ensureRailwayStream();
  const vehicles = [...state.positions.values()]
    // Positions without a schedule are idle/unassigned locomotives, not services.
    .filter((p) => p.scheduleId && p.trainNumber && p.locomotiveStatus !== "inactive")
    .map(
      (p): Vehicle => ({
        id: `ose:${p.id}`,
        line: `ose:${p.corridor ?? "unknown"}`,
        mode: modeFor(p),
        label: p.trainNumber,
        headsign: p.destination,
        lat: p.lat!,
        lon: p.lng!,
        bearing: p.course,
        at: Math.floor(new Date(p.timestamp).getTime() / 1000),
        kind: p.approximate ? "estimate" : "gps",
        delaySec: p.delay != null ? p.delay * 60 : null,
        speed: p.speed,
        nextStop: p.nextStation,
        path: null,
      }),
    );
  return { updatedAt: state.updatedAt, vehicles };
}
