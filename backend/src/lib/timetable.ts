// Local buses kept in data/municipal: municipal lines and KTEL Attikis. This file is the plain
// arithmetic (which trips run when, and where each bus should be), without I/O, so the backend, the
// tests and scripts/build-local-gtfs.mjs share it.

import type { Arrival, Vehicle } from "./types";

type LonLat = [number, number];

export interface LocalStop {
  name: string;
  nameEn?: string;
  lat: number;
  lon: number;
  /** The stop's number in the municipality's own live system. */
  code?: string;
}

export interface LocalPattern {
  id: string;
  headsign: string;
  headsignEn?: string;
  direction: number;
  stops: string[];
  /** Metres from the first stop, along the shape, for each stop. */
  along: number[];
  /** Minutes from the first stop, for each stop. Missing where no timetable is published. */
  minutes?: number[];
  /** "official": the operator publishes times per stop. "estimate": only departures; the rest is worked out. */
  timed?: "official" | "estimate";
  /** Departures from the first stop. `days`: 1 = Monday … 7 = Sunday. */
  trips?: { days: string; at: string[] }[];
  /** This route's code in the municipality's own live system. */
  live?: string;
  shape: LonLat[];
}

export interface LocalLine {
  id: string;
  label: string;
  name: string;
  nameEn?: string;
  color: string;
  note?: string;
  noteEn?: string;
  patterns: LocalPattern[];
}

export interface LocalFile {
  area: string;
  areaEn?: string;
  operator: string;
  operatorEn?: string;
  mode: "municipal" | "bus";
  sources: { name: string; url: string; checked: string }[];
  live?: { provider: "3pi" | "topvision"; url: string };
  /** Dates ("12-25") without any service. */
  noService?: string[];
  /** Last departure on some dates ("12-24": "20:15"), for outbound trips. */
  lastTrip?: Record<string, string>;
  stops: Record<string, LocalStop>;
  lines: LocalLine[];
}

const DAY = 86400;

/** Orthodox Easter Sunday as UTC milliseconds (Meeus, Julian calendar + 13 days). */
function easter(y: number): number {
  const d = (19 * (y % 19) + 15) % 30;
  const e = (2 * (y % 4) + 4 * (y % 7) - d + 34) % 7;
  const n = d + e + 114;
  return Date.UTC(y, Math.floor(n / 31) - 1, (n % 31) + 1) + 13 * DAY * 1000;
}

/** Greek public holidays; `date` is "2026-12-25". */
export function isHoliday(date: string): boolean {
  if (["01-01", "01-06", "03-25", "05-01", "08-15", "10-28", "12-25", "12-26"].includes(date.slice(5))) return true;
  // Clean Monday, Good Friday, Easter Monday, Whit Monday.
  const days = Math.round((Date.parse(`${date}T00:00:00Z`) - easter(Number(date.slice(0, 4)))) / (DAY * 1000));
  return [-48, -2, 1, 50].includes(days);
}

export const minutesOf = (t: string) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3));

/**
 * Departures of a pattern on a date, "HH:MM". Municipal buses rest on public holidays; KTEL, which
 * only names the days it doesn't run, is taken to follow its Sunday timetable on the others.
 */
export function departures(file: LocalFile, p: LocalPattern, date: string): string[] {
  if (!p.trips || file.noService?.includes(date.slice(5))) return [];
  const holiday = isHoliday(date);
  if (holiday && file.mode === "municipal") return [];
  const day = holiday ? 7 : new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
  const last = p.direction === 0 ? file.lastTrip?.[date.slice(5)] : undefined;
  return p.trips
    .filter((t) => t.days.includes(String(day)))
    .flatMap((t) => t.at)
    .filter((t) => !last || t <= last)
    .sort();
}

const ATHENS = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Europe/Athens",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hourCycle: "h23",
});

function athens(sec: number): { date: string; clock: number } {
  const p = Object.fromEntries(ATHENS.formatToParts(sec * 1000).map((x) => [x.type, x.value]));
  return { date: `${p.year}-${p.month}-${p.day}`, clock: Number(p.hour) * 3600 + Number(p.minute) * 60 + Number(p.second) };
}

/** Unix seconds of "HH:MM" on a date in Athens. */
export function athensTime(date: string, minutes: number): number {
  const asUtc = Date.parse(`${date}T00:00:00Z`) / 1000 + minutes * 60;
  const at = athens(asUtc);
  return asUtc - (Date.parse(`${at.date}T00:00:00Z`) / 1000 + at.clock - asUtc);
}

export interface Run {
  id: string;
  line: LocalLine;
  pattern: LocalPattern;
  start: number;
}

/** Trips on the road at some moment between `from` and `to` (unix seconds). */
export function runsBetween(file: LocalFile, from: number, to: number, line?: string): Run[] {
  const dates: string[] = [];
  for (let t = from - DAY; t < to + DAY; t += DAY / 2) {
    const d = athens(t).date;
    if (!dates.includes(d)) dates.push(d);
  }
  const runs: Run[] = [];
  for (const l of file.lines) {
    if (line && l.id !== line) continue;
    for (const p of l.patterns) {
      if (!p.minutes || !p.trips) continue;
      const length = p.minutes[p.minutes.length - 1] * 60;
      for (const date of dates) {
        for (const at of departures(file, p, date)) {
          const start = athensTime(date, minutesOf(at));
          if (start <= to && start + length >= from) runs.push({ id: `${p.id}:${date}:${at}`, line: l, pattern: p, start });
        }
      }
    }
  }
  return runs.sort((a, b) => a.start - b.start);
}

/**
 * Buses at a stop in the next two hours, and each line's next one within a day if it has none by then:
 * a KTEL that leaves four times a day would otherwise look as if it doesn't exist.
 */
export function timetableArrivals(file: LocalFile, stop: string, now: number, windowSec = 2 * 3600): Arrival[] {
  if (!file.stops[stop]) return [];
  const out: Arrival[] = [];
  for (const r of runsBetween(file, now, now + DAY)) {
    const { stops, minutes, timed } = r.pattern;
    stops.forEach((s, i) => {
      // Nobody boards at the last stop.
      if (s !== stop || i === stops.length - 1) return;
      const at = r.start + Math.round(minutes![i] * 60);
      if (at < now - 30 || at > now + DAY) return;
      out.push({
        line: r.line.id,
        stop,
        headsign: r.pattern.headsign,
        at,
        scheduledAt: null,
        delaySec: null,
        kind: i === 0 || timed === "official" ? "timetable" : "estimate",
        vehicle: r.start <= now ? r.id : null,
        platform: null,
      });
    });
  }
  out.sort((a, b) => a.at - b.at);
  const shown = new Set<string>();
  return out.filter((a) => {
    const way = `${a.line}|${a.headsign}`;
    const keep = a.at <= now + windowSec || !shown.has(way);
    shown.add(way);
    return keep;
  });
}

const metres = (a: LonLat, b: LonLat) =>
  Math.hypot((b[1] - a[1]) * 111_195, (b[0] - a[0]) * 111_195 * Math.cos((a[1] * Math.PI) / 180));

/** Metres from a point to a shape. */
export function offShape(p: LonLat, shape: LonLat[]): number {
  const k = Math.cos((p[1] * Math.PI) / 180);
  let best = Infinity;
  for (let i = 1; i < shape.length; i++) {
    const [a, b] = [shape[i - 1], shape[i]];
    const [px, py, bx, by] = [(p[0] - a[0]) * k, p[1] - a[1], (b[0] - a[0]) * k, b[1] - a[1]];
    const t = Math.max(0, Math.min(1, (px * bx + py * by) / (bx * bx + by * by || 1)));
    best = Math.min(best, Math.hypot(px - bx * t, py - by * t) * 111_195);
  }
  return best;
}

/** The point `m` metres along a shape, and the index of the shape's next point. */
function pointAt(shape: LonLat[], m: number): { point: LonLat; next: number } {
  let left = Math.max(0, m);
  for (let i = 1; i < shape.length; i++) {
    const d = metres(shape[i - 1], shape[i]);
    if (left <= d && d > 0) {
      const f = left / d;
      const [ax, ay] = shape[i - 1];
      const [bx, by] = shape[i];
      return { point: [ax + (bx - ax) * f, ay + (by - ay) * f], next: i };
    }
    left -= d;
  }
  return { point: shape[shape.length - 1], next: shape.length - 1 };
}

/** Where the timetable says each bus of a line is right now. */
export function timetableVehicles(file: LocalFile, line: string, now: number): Vehicle[] {
  return runsBetween(file, now, now, line).flatMap((r): Vehicle[] => {
    const { minutes, along, stops, shape } = r.pattern;
    const t = (now - r.start) / 60;
    // Several stops can share a minute; the bus is before the first one it hasn't reached.
    const i = minutes!.findIndex((m) => m > t);
    if (i < 1 || shape.length < 2) return [];
    const part = (t - minutes![i - 1]) / (minutes![i] - minutes![i - 1]);
    const { point, next } = pointAt(shape, along[i - 1] + (along[i] - along[i - 1]) * part);
    const path: LonLat[] = [point];
    for (let k = next, m = 0; k < shape.length && m < 2500; k++) {
      m += metres(path[path.length - 1], shape[k]);
      path.push(shape[k]);
    }
    return [
      {
        id: r.id,
        line,
        mode: file.mode,
        label: null,
        headsign: r.pattern.headsign,
        pattern: r.pattern.id,
        lat: point[1],
        lon: point[0],
        bearing: null,
        at: now,
        kind: "estimate",
        delaySec: null,
        speed: (along[i] - along[i - 1]) / ((minutes![i] - minutes![i - 1]) * 60),
        nextStop: stops[i],
        path,
      },
    ];
  });
}

export interface Marker {
  icon_url?: string;
  lat: string | number;
  lon: string | number;
  description?: string;
}

/**
 * Buses among the markers of Glyfada's live map, which mixes them with the stops. Stops carry their own
 * icon; anything else counts as a bus only if it stands on the line.
 */
export function markerBuses(markers: Marker[], line: LocalLine, now: number): Vehicle[] {
  const p = line.patterns[0];
  return markers.flatMap((m, i): Vehicle[] => {
    const here: LonLat = [Number(m.lon), Number(m.lat)];
    if (!here[0] || !here[1] || /stop/i.test(m.icon_url ?? "")) return [];
    if (offShape(here, p.shape) > 150) return [];
    const label = (m.description ?? "").replace(/<[^>]*>/g, " ").replace(/\s+/g, " ").trim();
    return [
      {
        id: `${line.id}:bus:${label || i}`,
        line: line.id,
        mode: "municipal",
        label: null,
        headsign: p.headsign,
        pattern: p.id,
        lat: here[1],
        lon: here[0],
        bearing: null,
        at: now,
        kind: "gps",
        delaySec: null,
        speed: null,
        nextStop: null,
        path: null,
      },
    ];
  });
}
