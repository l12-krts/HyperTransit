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
