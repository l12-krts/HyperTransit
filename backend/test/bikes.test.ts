import assert from "node:assert/strict";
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
