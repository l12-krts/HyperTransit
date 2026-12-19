// Athens open data from catalog.growthfund.gr (CC BY 4.0):
// ticket sales network, personalized card issuance points, Line 1 lift locations.

import { unzipSync, strFromU8 } from "fflate";
import { XMLParser } from "fast-xml-parser";
import { cached } from "../cache";
import { fetchBytes } from "../http";
import type { PointOfService } from "../types";

const URLS = {
  ticket:
    "https://catalog.growthfund.gr/dataset/62e94e1e-80c4-4db7-94ed-ee2b17405f72/resource/0da8a673-a6e2-4de2-b831-b9db347707a3/download/diktyo_poliseon_01112026.kmz",
  card: "https://catalog.growthfund.gr/dataset/90c0631f-a3aa-4291-979c-c3d7ecd50609/resource/fc50d328-df6d-464f-af66-ef8d90b5cd44/download/prosopopoiimenes_kartes_01112026.kmz",
  elevator:
    "https://catalog.growthfund.gr/dataset/6d3230bd-5fc6-4b28-aebe-75e9990bb2e6/resource/cedb8cb6-f206-43fd-b0bd-482e26f1b4eb/download/dieythinseis_anelkistires.csv",
};

const asArray = <T>(v: T | T[] | undefined): T[] => (v == null ? [] : Array.isArray(v) ? v : [v]);

function parseKmz(bytes: Uint8Array, kind: "ticket" | "card"): PointOfService[] {
  const files = unzipSync(bytes);
  const kmlName = Object.keys(files).find((n) => n.endsWith(".kml"));
  if (!kmlName) return [];
  const doc = new XMLParser({ ignoreAttributes: false }).parse(strFromU8(files[kmlName]));
  const out: PointOfService[] = [];
  const walk = (node: Record<string, unknown>) => {
    for (const pm of asArray(node.Placemark as Record<string, unknown>[])) {
      const coords = String((pm.Point as { coordinates?: string })?.coordinates ?? "").split(",");
      const data = asArray((pm.ExtendedData as { Data?: { "@_name": string; value: unknown }[] })?.Data);
      const field = (n: string) => data.find((d) => d["@_name"] === n)?.value;
      if (coords.length < 2) continue;
      out.push({
        id: `${kind}:${field("id") ?? out.length}`,
        kind,
        name: String(field("shmeio") ?? pm.name ?? ""),
        lat: Number(coords[1]),
        lon: Number(coords[0]),
        note: String(field("address") ?? pm.name ?? "") || null,
      });
    }
    for (const f of asArray(node.Folder as Record<string, unknown>[])) walk(f);
    for (const d of asArray(node.Document as Record<string, unknown>[])) walk(d);
  };
  walk(doc.kml);
  return out;
}

/** The lifts CSV writes coordinates as "37.947.840"; keep the integer part as degrees. */
function fixCoord(s: string): number {
  const digits = s.replace(/[^\d]/g, "");
  return Number(`${digits.slice(0, 2)}.${digits.slice(2)}`);
}

function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = "";
  let quoted = false;
  for (let i = 0; i < text.length; i++) {
    const c = text[i];
    if (quoted) {
      if (c === '"' && text[i + 1] === '"') (cell += '"'), i++;
      else if (c === '"') quoted = false;
      else cell += c;
    } else if (c === '"') quoted = true;
    else if (c === ",") row.push(cell), (cell = "");
    else if (c === "\n" || c === "\r") {
      if (c === "\r" && text[i + 1] === "\n") i++;
      row.push(cell), rows.push(row), (row = []), (cell = "");
    } else cell += c;
  }
  if (cell || row.length) row.push(cell), rows.push(row);
  return rows.filter((r) => r.some((x) => x.trim()));
}

function parseLifts(text: string): PointOfService[] {
  const [, ...rows] = parseCsv(text.replace(/^﻿/, ""));
  return rows.map(([station, spot, lat, lon, towards, info], i) => ({
    id: `elevator:${i}`,
    kind: "elevator" as const,
    name: `${station.trim()} · ${spot.trim()}`,
    lat: fixCoord(lat),
    lon: fixCoord(lon),
    note: [towards?.trim() && `→ ${towards.trim()}`, info?.trim()].filter(Boolean).join(" — ") || null,
  }));
}

export function pointsOfService(): Promise<PointOfService[]> {
  return cached("opendata:pos", 24 * 3600_000, async () => {
    const [t, c, e] = await Promise.allSettled([
      fetchBytes(URLS.ticket).then((b) => parseKmz(b, "ticket")),
      fetchBytes(URLS.card).then((b) => parseKmz(b, "card")),
      fetchBytes(URLS.elevator).then((b) => parseLifts(new TextDecoder().decode(b))),
    ]);
    return [t, c, e].flatMap((r) => (r.status === "fulfilled" ? r.value : []));
  });
}
