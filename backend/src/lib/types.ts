// Normalized schema served to the apps. Every upstream source maps into these.

export type Mode = "metro" | "tram" | "suburban" | "rail" | "bus" | "trolley" | "municipal";

export interface Line {
  id: string; // "oasa:040", "stasy:M1", "proastiakos:CHALKIDA", "muni:marousi:10", "ktel:marathon"
  mode: Mode;
  label: string;
  name: string;
  nameEn: string | null;
  color: string;
  textColor: string;
  source: string;
  /** Who runs it and what to know about its times; only on lines from data/municipal. */
  operator?: string;
  operatorEn?: string;
  note?: string;
  noteEn?: string;
}

export interface Pattern {
  id: string;
  headsign: string;
  direction: number;
  stops: string[];
  /** [lon, lat] pairs (GeoJSON order). */
  shape: [number, number][];
}

export interface Stop {
  id: string;
  name: string;
  nameEn: string | null;
  code: string | null;
  lat: number;
  lon: number;
  modes: Mode[];
  lines: string[];
}

/** One real route of a line: 314, 314Β, or 314 "via Panorama". See lib/variants.ts. */
export interface Variant {
  id: string;
  label: string; // "314Β"
  title: string; // the route's name without its letter and notes
  note: string | null; // "ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ"
  /** Market-day, school or temporary routing. */
  occasional: boolean;
  /** Pattern ids, one per direction. */
  patterns: string[];
}

export interface LineDetail {
  line: Line;
  patterns: Pattern[];
  /** Main route first. */
  variants?: Variant[];
  stops: Record<string, Stop>;
}

/** "gps": a real fix from the vehicle. "estimate": interpolated from the timetable. */
export type PositionKind = "gps" | "estimate";

export interface Vehicle {
  id: string;
  line: string;
  mode: Mode;
  label: string | null;
  headsign: string | null;
  /** The pattern it is running, when the source says (OASA buses). */
  pattern?: string | null;
  lat: number;
  lon: number;
  bearing: number | null;
  /** Unix seconds of the fix or estimate. */
  at: number;
  kind: PositionKind;
  delaySec: number | null;
  speed: number | null; // m/s
  nextStop: string | null;
  /** Upcoming path for client-side interpolation, [lon, lat]. */
  path: [number, number][] | null;
}

export interface VehiclesResponse {
  updatedAt: number;
  /** When the client should poll next (unix seconds). */
  nextUpdateAt: number;
  vehicles: Vehicle[];
}

export interface Arrival {
  line: string;
  stop: string;
  headsign: string | null;
  at: number;
  scheduledAt: number | null;
  delaySec: number | null;
  kind: PositionKind | "timetable";
  vehicle: string | null;
  platform: string | null;
}

export interface Alert {
  id: string;
  title: string;
  url: string | null;
  published: number;
  from: string | null;
  until: string | null;
  modes: Mode[];
  lines: string[];
}

export interface BikeStation {
  id: string;
  name: string;
  lat: number;
  lon: number;
  bikes: number;
  docks: number;
  capacity: number | null;
  /** The scheme it belongs to: "Bike Sharing Glyfada". */
  scheme?: string | null;
  operator?: string | null;
  /** false: the place is known but nobody publishes its bikes, so `bikes` and `docks` mean nothing. */
  live?: boolean;
}

export interface PointOfService {
  id: string;
  kind: "ticket" | "card" | "elevator";
  name: string;
  lat: number;
  lon: number;
  note: string | null;
}

export interface User {
  email: string;
  name: string | null;
  picture: string | null;
  isAdmin: boolean;
}
