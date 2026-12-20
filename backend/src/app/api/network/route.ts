import { readFile } from "node:fs/promises";
import path from "node:path";
import { authed } from "@/lib/auth";
import { cached } from "@/lib/cache";
import { haversine } from "@/lib/geo";
import { json } from "@/lib/http";
import * as staseis from "@/lib/sources/staseis";
import type { Stop } from "@/lib/types";

export const dynamic = "force-dynamic";

/** Logo order in a stack (left → right). */
const ORDER = ["ose", "proastiakos", "metro", "tram"] as const;
type Logo = (typeof ORDER)[number];

async function oseNames(): Promise<Set<string>> {
  try {
    const f = JSON.parse(await readFile(path.join(process.cwd(), "data", "ose-stations.json"), "utf8"));
    return new Set(f.names as string[]);
  } catch {
    return new Set();
  }
}

interface Station {
  stop: Stop;
  logos: Set<Logo>;
  colors: Set<string>;
  members: string[];
}

/**
 * Always-on rail network: line shapes, plus stations clustered across operators (a metro
 * station and the Proastiakos station next to it become one marker) with a logo stack,
 * e.g. Σταθμός Λαρίσης → ["ose", "proastiakos", "metro"].
 */
export const GET = authed(async () => {
  const data = await cached("network:rail:v3", 6 * 3600_000, async () => {
    const rail = (await staseis.lines()).filter((l) => ["metro", "tram", "suburban"].includes(l.mode));
    const details = await Promise.all(rail.map((l) => staseis.lineDetail(l.id).catch(() => null)));
    const ose = await oseNames();

    const lines = [];
    const byStop = new Map<string, Station>();
    for (const d of details) {
      if (!d) continue;
      const p = [...d.patterns].sort((a, b) => b.shape.length - a.shape.length)[0];
      if (p?.shape.length) {
        lines.push({
          type: "Feature" as const,
          geometry: { type: "LineString" as const, coordinates: p.shape },
          properties: { id: d.line.id, mode: d.line.mode, label: d.line.label, color: d.line.color },
        });
      }
      const logo: Logo = d.line.mode === "suburban" ? "proastiakos" : (d.line.mode as Logo);
      for (const s of Object.values(d.stops)) {
        const st = byStop.get(s.id) ?? { stop: s, logos: new Set<Logo>(), colors: new Set<string>(), members: [s.id] };
        st.logos.add(logo);
        st.colors.add(d.line.color);
        if (logo === "proastiakos" && ose.has(s.name)) st.logos.add("ose");
        byStop.set(s.id, st);
      }
    }

    // Merge stations of different operators that sit within 180 m of each other.
    const clusters: Station[] = [];
    for (const st of byStop.values()) {
      const here: [number, number] = [st.stop.lon, st.stop.lat];
      const near = clusters.find((c) => haversine([c.stop.lon, c.stop.lat], here) < 180 && ![...st.logos].every((l) => c.logos.has(l)));
      if (near) {
        st.logos.forEach((l) => near.logos.add(l));
        st.colors.forEach((c) => near.colors.add(c));
        near.members.push(st.stop.id);
        // Prefer the metro stop as the cluster's tap target and label.
        if (st.logos.has("metro") && !byStop.get(near.stop.id)?.logos.has("metro")) near.stop = st.stop;
      } else {
        clusters.push({ ...st, logos: new Set(st.logos), colors: new Set(st.colors), members: [...st.members] });
      }
    }

    const stations = clusters.map((c) => {
      const logos = ORDER.filter((l) => c.logos.has(l));
      return {
        type: "Feature" as const,
        geometry: { type: "Point" as const, coordinates: [c.stop.lon, c.stop.lat] },
        properties: {
          id: c.stop.id,
          name: c.stop.name,
          nameEn: c.stop.nameEn,
          members: c.members,
          logos,
          icon: logos.join("+"),
          colors: [...c.colors],
          interchange: c.colors.size > 1,
        },
      };
    });
    return {
      lines: { type: "FeatureCollection", features: lines },
      stations: { type: "FeatureCollection", features: stations },
    };
  });
  return json(data, { maxAge: 6 * 3600 });
});
