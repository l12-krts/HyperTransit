import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { gbfsStations } from "../src/lib/gbfs.ts";

test("stations carry their scheme's real name and live counts", () => {
  const [a, b] = gbfsStations(
    { name: "Bike Sharing Alimos", operator: "AMCO S.A." },
    [
      { station_id: "1", name: " Δωδεκανήσου και Κύπρου", lat: 37.924417, lon: 23.739521, capacity: 10 },
      { station_id: "2", name: "ΛΟΥΤΡΑ", lat: 37.91, lon: 23.72 },
    ],
    [{ station_id: "1", num_bikes_available: 3, num_docks_available: 7 }],
  );
  assert.deepEqual(a, {
    id: "nextbike:1",
    name: "Δωδεκανήσου και Κύπρου",
    lat: 37.924417,
    lon: 23.739521,
    bikes: 3,
    docks: 7,
    capacity: 10,
    scheme: "Bike Sharing Alimos",
    operator: "AMCO S.A.",
    live: true,
  });
  assert.deepEqual([b.bikes, b.docks, b.capacity], [0, 0, null]);
});

test("stations without live counts are each in one place in Attica, with a source", () => {
  const { schemes } = JSON.parse(readFileSync(new URL("../data/bike-stations.json", import.meta.url), "utf8")) as {
    schemes: { id: string; municipality: string; name: string; source: string; stations: { id: string; name: string; lat: number; lon: number }[] }[];
  };
  const metres = (a: { lat: number; lon: number }, b: { lat: number; lon: number }) =>
    Math.hypot((a.lat - b.lat) * 111_200, (a.lon - b.lon) * 87_700);
  const all = schemes.flatMap((s) => s.stations);
  assert.equal(new Set(all.map((s) => s.id)).size, all.length);
  for (const s of schemes) {
    assert.match(s.source, /^https?:\/\//, s.id);
    assert.ok(s.municipality && s.name && s.stations.length, s.id);
    // A slip in a coordinate puts a station in another town.
    for (const a of s.stations) for (const b of s.stations) assert.ok(metres(a, b) < 9_000, `${a.name} - ${b.name}`);
  }
  all.forEach((a, i) => {
    assert.ok(a.name.trim() && a.lat > 37.6 && a.lat < 38.35 && a.lon > 23.1 && a.lon < 24.1, a.id);
    for (const b of all.slice(i + 1)) assert.ok(metres(a, b) > 15, `${a.id} and ${b.id} are at the same spot`);
  });
});
