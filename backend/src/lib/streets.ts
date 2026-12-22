// Street lines for the minimap in Live Activities, which can't load a real map.

export type Box = [minLon: number, minLat: number, maxLon: number, maxLat: number];

export interface Street {
  /** How wide to draw it: 3 main road, 2 through street, 1 the rest. */
  w: 1 | 2 | 3;
  /** [lon, lat] */
  p: [number, number][];
}

const M_PER_DEG = 111_320;

/** Reads "minLon,minLat,maxLon,maxLat" and grows it to a ~100 m grid, so nearby walks share one cached answer. */
export function parseBox(raw: string | null): Box | null {
  const n = (raw ?? "").split(",").map((x) => (x.trim() === "" ? NaN : Number(x)));
  if (n.length !== 4 || !n.every(Number.isFinite)) return null;
  const [w, s, e, t] = n;
  if (w >= e || s >= t || s < -85 || t > 85 || w < -180 || e > 180) return null;
  if ((t - s) * M_PER_DEG > 5000 || (e - w) * M_PER_DEG * Math.cos((s * Math.PI) / 180) > 5000) return null;
  const down = (x: number) => Math.floor(x * 1000) / 1000;
  const up = (x: number) => Math.ceil(x * 1000) / 1000;
  return [down(w), down(s), up(e), up(t)];
}

export function streetWidth(highway: string): Street["w"] {
  if (/^(motorway|trunk|primary|secondary)/.test(highway)) return 3;
  return /^tertiary/.test(highway) ? 2 : 1;
}

/** Drops points that stray less than `tolerance` metres from the line (Douglas-Peucker). */
export function simplify(p: [number, number][], tolerance = 3): [number, number][] {
  if (p.length < 3) return p;
  const k = Math.cos((p[0][1] * Math.PI) / 180);
  const at = (i: number) => [p[i][0] * M_PER_DEG * k, p[i][1] * M_PER_DEG];
  const keep = new Set([0, p.length - 1]);
  const todo: [number, number][] = [[0, p.length - 1]];
  while (todo.length) {
    const [a, b] = todo.pop()!;
    const [ax, ay] = at(a);
    const [bx, by] = at(b);
    const len2 = (bx - ax) ** 2 + (by - ay) ** 2;
    let worst = tolerance;
    let index = -1;
    for (let i = a + 1; i < b; i++) {
      const [x, y] = at(i);
      const t = len2 ? Math.min(1, Math.max(0, ((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / len2)) : 0;
      const d = Math.hypot(x - ax - t * (bx - ax), y - ay - t * (by - ay));
      if (d > worst) (worst = d), (index = i);
    }
    if (index > 0) {
      keep.add(index);
      todo.push([a, index], [index, b]);
    }
  }
  return p.filter((_, i) => keep.has(i));
}

// ---------- The packed file (scripts/build-streets.mjs) ----------
// Per street: width (u8), point count (u8), first point (2 × i32), then steps (2 × i16), in 1e-5 degrees.

const UNIT = 1e5;
/** What data/streets.bin.gz covers. */
export const COVERED: Box = [23.46, 37.76, 24.09, 38.24];

export function packStreets(streets: Street[]): Buffer {
  const parts: Buffer[] = [];
  for (const { w, p } of streets) {
    const q = p.map(([x, y]) => [Math.round(x * UNIT), Math.round(y * UNIT)]);
    let i = 0;
    while (i < q.length - 1) {
      // Cut where the count or a step wouldn't fit; the next part starts on the same point.
      let end = i + 1;
      while (end < q.length && end - i < 255 && Math.abs(q[end][0] - q[end - 1][0]) < 32_768 && Math.abs(q[end][1] - q[end - 1][1]) < 32_768) end++;
      const n = end - i;
      if (n < 2) {
        i++;
        continue;
      }
      const b = Buffer.alloc(10 + (n - 1) * 4);
      b.writeUInt8(w, 0);
      b.writeUInt8(n, 1);
      b.writeInt32LE(q[i][0], 2);
      b.writeInt32LE(q[i][1], 6);
      for (let k = 1; k < n; k++) {
        b.writeInt16LE(q[i + k][0] - q[i + k - 1][0], 6 + k * 4);
        b.writeInt16LE(q[i + k][1] - q[i + k - 1][1], 8 + k * 4);
      }
      parts.push(b);
      i = end - 1;
    }
  }
  return Buffer.concat(parts);
}

/** Every packed street that touches a box. One pass over the bytes, so nothing stays unpacked in memory. */
export function streetsInside(b: Buffer, [w, s, e, n]: Box): Street[] {
  const [x0, y0, x1, y1] = [w, s, e, n].map((v) => Math.round(v * UNIT));
  const out: Street[] = [];
  for (let at = 0; at < b.length; ) {
    const count = b[at + 1];
    let x = b.readInt32LE(at + 2);
    let y = b.readInt32LE(at + 6);
    let [loX, hiX, loY, hiY] = [x, x, y, y];
    const p: [number, number][] = [[x / UNIT, y / UNIT]];
    for (let k = 1; k < count; k++) {
      x += b.readInt16LE(at + 6 + k * 4);
      y += b.readInt16LE(at + 8 + k * 4);
      if (x < loX) loX = x;
      else if (x > hiX) hiX = x;
      if (y < loY) loY = y;
      else if (y > hiY) hiY = y;
      p.push([x / UNIT, y / UNIT]);
    }
    if (hiX >= x0 && loX <= x1 && hiY >= y0 && loY <= y1) out.push({ w: b[at] as Street["w"], p });
    at += 10 + (count - 1) * 4;
  }
  return out;
}
