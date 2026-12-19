// Small planar geometry helpers (fine at city scale).

export type LonLat = [number, number];

const R = 6371000;
const rad = (d: number) => (d * Math.PI) / 180;

export function haversine(a: LonLat, b: LonLat): number {
  const dLat = rad(b[1] - a[1]);
  const dLon = rad(b[0] - a[0]);
  const s = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a[1])) * Math.cos(rad(b[1])) * Math.sin(dLon / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(s));
}

export function bearing(a: LonLat, b: LonLat): number {
  const y = Math.sin(rad(b[0] - a[0])) * Math.cos(rad(b[1]));
  const x =
    Math.cos(rad(a[1])) * Math.sin(rad(b[1])) -
    Math.sin(rad(a[1])) * Math.cos(rad(b[1])) * Math.cos(rad(b[0] - a[0]));
  return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

/** Projects a point onto a polyline; returns the segment index and the snapped point. */
export function snapToLine(p: LonLat, line: LonLat[]): { index: number; point: LonLat; distance: number } {
  let best = { index: 0, point: line[0] ?? p, distance: Infinity };
  const kx = Math.cos(rad(p[1]));
  for (let i = 0; i < line.length - 1; i++) {
    const [ax, ay] = line[i];
    const [bx, by] = line[i + 1];
    const dx = (bx - ax) * kx;
    const dy = by - ay;
    const len2 = dx * dx + dy * dy;
    let t = len2 === 0 ? 0 : (((p[0] - ax) * kx) * dx + (p[1] - ay) * dy) / len2;
    t = Math.max(0, Math.min(1, t));
    const q: LonLat = [ax + (bx - ax) * t, ay + (by - ay) * t];
    const d = haversine(p, q);
    if (d < best.distance) best = { index: i, point: q, distance: d };
  }
  return best;
}

/** The rest of the polyline from the snapped point, trimmed to `maxMeters`. */
export function pathAhead(p: LonLat, line: LonLat[], maxMeters = 2500): LonLat[] | null {
  if (line.length < 2) return null;
  const snap = snapToLine(p, line);
  if (snap.distance > 120) return null; // off-route, don't fake a path
  const out: LonLat[] = [snap.point];
  let acc = 0;
  for (let i = snap.index + 1; i < line.length && acc < maxMeters; i++) {
    acc += haversine(out[out.length - 1], line[i]);
    out.push(line[i]);
  }
  return out.length > 1 ? out : null;
}
