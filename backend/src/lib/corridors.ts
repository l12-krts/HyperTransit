// Rail lines that share a track (A1/A2/A3/A4 out of Athens, the metro and Proastiakos to the
// airport) used to be painted on top of each other, so only the last one showed. This cuts each
// line where its companions change and gives every piece an `offset`: how many line widths to
// shift it sideways so the lines run next to each other, like on a printed transit map.

import { haversine, type LonLat } from "./geo";

export interface CorridorLine {
  id: string;
  color: string;
  shape: LonLat[];
}

export interface CorridorPiece {
  id: string;
  /** In line widths, positive to the right of the direction the piece is drawn in. */
  offset: number;
  coordinates: LonLat[];
}

/** Tracks closer than this and running the same way count as shared. */
const NEAR_M = 30;
/** Ignore companions that come and go for less than this. */
const MIN_RUN_M = 400;
const STEP_M = 40;

type XY = [number, number];
interface Seg {
  line: number;
  a: XY;
  b: XY;
}
interface Vertex {
  p: LonLat;
  /** Added while densifying; dropped again unless a piece starts or ends there. */
  added: boolean;
  /** Indices of the lines sharing the track here, this one included, sorted. */
  key: string;
}

export function corridorPieces(lines: CorridorLine[]): CorridorPiece[] {
  const lat0 = lines[0]?.shape[0]?.[1] ?? 38;
  const kx = Math.cos((lat0 * Math.PI) / 180) * 111_320;
  const ky = 110_574;
  const xy = (p: LonLat): XY => [p[0] * kx, p[1] * ky];

  // Grid of segments, so each vertex only looks at what is around it.
  const CELL = 200;
  const grid = new Map<string, Seg[]>();
  lines.forEach((l, line) => {
    for (let i = 1; i < l.shape.length; i++) {
      const a = xy(l.shape[i - 1]);
      const b = xy(l.shape[i]);
      const [x0, x1] = [Math.min(a[0], b[0]) - NEAR_M, Math.max(a[0], b[0]) + NEAR_M].map((v) => Math.floor(v / CELL));
      const [y0, y1] = [Math.min(a[1], b[1]) - NEAR_M, Math.max(a[1], b[1]) + NEAR_M].map((v) => Math.floor(v / CELL));
      for (let x = x0; x <= x1; x++) {
        for (let y = y0; y <= y1; y++) {
          const k = `${x},${y}`;
          const cell = grid.get(k);
          if (cell) cell.push({ line, a, b });
          else grid.set(k, [{ line, a, b }]);
        }
      }
    }
  });

  /** Closest parallel stretch of every other line around `p`: its point and the way it runs. */
  const around = (p: XY, dir: XY, self: number) => {
    const best = new Map<number, { d: number; q: XY; dot: number }>();
    for (const s of grid.get(`${Math.floor(p[0] / CELL)},${Math.floor(p[1] / CELL)}`) ?? []) {
      if (s.line === self) continue;
      const v: XY = [s.b[0] - s.a[0], s.b[1] - s.a[1]];
      const len = Math.hypot(...v);
      if (len === 0) continue;
      const dot = (v[0] * dir[0] + v[1] * dir[1]) / len;
      if (Math.abs(dot) < 0.85) continue; // crossing, not sharing
      const t = Math.max(0, Math.min(1, ((p[0] - s.a[0]) * v[0] + (p[1] - s.a[1]) * v[1]) / (len * len)));
      const q: XY = [s.a[0] + v[0] * t, s.a[1] + v[1] * t];
      const d = Math.hypot(p[0] - q[0], p[1] - q[1]);
      if (d <= NEAR_M && d < (best.get(s.line)?.d ?? Infinity)) best.set(s.line, { d, q, dot });
    }
    return best;
  };

  const out: CorridorPiece[] = [];
  lines.forEach((l, self) => {
    if (l.shape.length < 2) return;
    const vs: Vertex[] = [];
    const dirs: XY[] = [];
    for (let i = 0; i < l.shape.length; i++) {
      const p = l.shape[i];
      const next = l.shape[i + 1];
      const [a, b] = next ? [xy(p), xy(next)] : [xy(l.shape[i - 1]), xy(p)];
      const len = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1;
      const dir: XY = [(b[0] - a[0]) / len, (b[1] - a[1]) / len];
      const n = next ? Math.max(1, Math.ceil(len / STEP_M)) : 1;
      for (let j = 0; j < n; j++) {
        const q: LonLat = j === 0 || !next ? p : [p[0] + ((next[0] - p[0]) * j) / n, p[1] + ((next[1] - p[1]) * j) / n];
        const members = [self, ...around(xy(q), dir, self).keys()].sort((x, y) => x - y);
        vs.push({ p: q, added: j > 0, key: members.join(",") });
        dirs.push(dir);
      }
    }

    // Runs of vertices with the same companions; short ones join the run before (or after) them.
    let runs: { key: string; from: number; to: number }[] = [];
    const push = (key: string, from: number, to: number) => {
      const last = runs.at(-1);
      if (last && last.key === key) last.to = to;
      else runs.push({ key, from, to });
    };
    vs.forEach((v, i) => push(v.key, i, i));
    const metres = (r: { from: number; to: number }) => {
      let m = 0;
      for (let i = r.from + 1; i <= r.to; i++) m += haversine(vs[i - 1].p, vs[i].p);
      return m;
    };
    for (;;) {
      if (runs.length < 2) break;
      const lengths = runs.map(metres);
      const i = lengths.indexOf(Math.min(...lengths));
      if (lengths[i] >= MIN_RUN_M) break;
      // Join the longer neighbour, then merge equal runs that now touch.
      const into = i === 0 ? 1 : i === runs.length - 1 ? i - 1 : lengths[i - 1] >= lengths[i + 1] ? i - 1 : i + 1;
      const old = runs.map((r, k) => (k === i ? { ...r, key: runs[into].key } : r));
      runs = [];
      for (const r of old) push(r.key, r.from, r.to);
    }

    let joint: LonLat | null = null;
    for (const r of runs) {
      const members = r.key.split(",").map(Number);
      const ref = members[0];
      // Lines in the same colour (the two trams) share one lane.
      const colors = [...new Set(members.map((m) => lines[m].color.toLowerCase()))];
      const lane = colors.indexOf(l.color.toLowerCase()) - (colors.length - 1) / 2;
      const coordinates: LonLat[] = joint ? [joint] : [];
      let along = 0;
      for (let i = r.from; i <= r.to; i++) {
        let p = vs[i].p;
        if (ref !== self) {
          // Draw on the first line's track, so real 5 m gaps between tracks don't fight the offset.
          const near = around(xy(p), dirs[i], self).get(ref);
          if (near) {
            p = [near.q[0] / kx, near.q[1] / ky];
            along += near.dot;
          }
        }
        if (!vs[i].added || i === r.from || i === r.to) coordinates.push(p);
      }
      joint = coordinates.at(-1) ?? joint;
      if (coordinates.length < 2) continue;
      // Lanes are numbered along the first line's direction; flip them if we run against it.
      out.push({ id: l.id, offset: lane === 0 ? 0 : along < 0 ? -lane : lane, coordinates });
    }
  });
  return out;
}
