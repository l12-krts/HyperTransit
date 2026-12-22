import assert from "node:assert/strict";
import { test } from "node:test";
import { mergeArrivals, oasaRoutes, parsePredictions, resolveArrivals, timetableRoutes } from "../src/lib/arrivals.ts";
import type { Arrival, LineDetail } from "../src/lib/types.ts";

const STOP = "oasa:480107";
const X95 = "oasa:Χ95";

const detail = (id: string, patterns: [string, string][]): LineDetail => ({
  line: { id, mode: "bus", label: id.slice(5), name: "", nameEn: null, color: "", textColor: "", source: "oasa" },
  patterns: patterns.map(([p, headsign]) => ({ id: p, headsign, direction: 0, stops: [], shape: [] })),
  stops: {},
});

// The shapes OASA really answers with: numbers here, not strings.
const predict = (...routes: number[]) =>
  parsePredictions(routes.map((route_code, i) => ({ route_code, veh_code: 61224 + i, btime2: 8 })), 1000);
const timetable = timetableRoutes([null, detail(X95, [["oasa:2052", "ΑΕΡ/ΝΑΣ ΑΘΗΝΩΝ - ΣΥΝΤΑΓΜΑ (EXPRESS)"]])]);
const listed = oasaRoutes([
  { RouteCode: 6131, LineID: "060", RouteDescr: "ΑΚΑΔΗΜΙΑ - ΛΥΚΑΒΗΤΤΟΣ" },
  { RouteCode: 9001, LineID: "999", RouteDescr: "ΑΓΝΩΣΤΗ" },
]);
const isLine = async (id: string) => [X95, "oasa:060"].includes(id);
const never = async () => assert.fail("OASA's routes were not needed");

const row = (line: string, at: number, more: Partial<Arrival> = {}): Arrival => ({
  line, stop: STOP, headsign: null, at, scheduledAt: null, delaySec: null, kind: "timetable", vehicle: null, platform: null, ...more,
});

test("a route the timetable has gets its line and headsign, without asking OASA", async () => {
  const { arrivals, unresolved } = await resolveArrivals(STOP, predict(2052), timetable, never, isLine);
  assert.deepEqual(arrivals, [
    row(X95, 1480, { headsign: "ΑΕΡ/ΝΑΣ ΑΘΗΝΩΝ - ΣΥΝΤΑΓΜΑ (EXPRESS)", kind: "gps", vehicle: "oasa:61224" }),
  ]);
  assert.deepEqual(unresolved, []);
});

test("a route the timetable lacks is found in OASA's routes for the stop", async () => {
  const { arrivals } = await resolveArrivals(STOP, predict(6131, 2052), timetable, async () => listed, isLine);
  assert.deepEqual(arrivals.map((a) => [a.line, a.headsign]), [
    ["oasa:060", "ΑΚΑΔΗΜΙΑ - ΛΥΚΑΒΗΤΤΟΣ"],
    [X95, "ΑΕΡ/ΝΑΣ ΑΘΗΝΩΝ - ΣΥΝΤΑΓΜΑ (EXPRESS)"],
  ]);
});

test("a route with no known line is left out and reported once; the others stay", async () => {
  // 7777 is listed nowhere; 9001 belongs to a line that is not in the catalog.
  const r = await resolveArrivals(STOP, predict(7777, 2052, 9001, 7777), timetable, async () => listed, isLine);
  assert.deepEqual(r.arrivals.map((a) => a.line), [X95]);
  assert.deepEqual(r.unresolved, ["7777", "9001"]);
});

test("OASA's route list being down only costs the routes that needed it", async () => {
  const down = () => Promise.reject(new Error("down"));
  const r = await resolveArrivals(STOP, predict(6131, 2052), timetable, down, isLine);
  assert.deepEqual(r.arrivals.map((a) => a.line), [X95]);
  assert.deepEqual(r.unresolved, ["6131"]);
});

test("OASA's names are written the way the timetable writes them", () => {
  const routes = oasaRoutes([
    { RouteCode: "5134", LineID: "790 ", RouteDescr: "*** ΓΛΥΦΑΔΑ -  ΠΕΡΙΣΤΕΡΙ [ΑΝΘΟΥΠΟΛΗ] [ΝΥΧΤΕΡΙΝΗ] " },
    { RouteCode: 1, LineID: "1", RouteDescr: null },
  ]);
  assert.deepEqual(routes.get("5134"), { line: "oasa:790", headsign: "ΓΛΥΦΑΔΑ - ΠΕΡΙΣΤΕΡΙ (ΑΝΘΟΥΠΟΛΗ) (ΝΥΧΤΕΡΙΝΗ)" });
  assert.deepEqual(routes.get("1"), { line: "oasa:1", headsign: null });
});

test("a live bus replaces its timetable row and keeps the delay", () => {
  const live = [row(X95, 1480, { kind: "gps", vehicle: "oasa:61224" })];
  const base = [row(X95, 1700, { kind: "gps", vehicle: "oasa:61224", scheduledAt: 1400, delaySec: 120 })];
  assert.deepEqual(mergeArrivals(live, base), [{ ...live[0], scheduledAt: 1400, delaySec: 120 }]);
});

test("bus numbers get their leading zero back, and repeated rows count once", () => {
  const twice = { route_code: 4915, veh_code: 7075, btime2: 1 };
  assert.deepEqual(parsePredictions([twice, twice, { ...twice, btime2: 40 }], 1000), [
    { route: "4915", vehicle: "oasa:07075", at: 1060 },
    { route: "4915", vehicle: "oasa:07075", at: 3400 },
  ]);
  const live = [row("oasa:4", 1060, { kind: "gps", vehicle: "oasa:07075" })];
  const base = ["oasa:7075", "oasa:07075"].map((vehicle) => row("oasa:4", 1300, { kind: "gps", vehicle }));
  assert.deepEqual(mergeArrivals(live, base), live);
});

test("buses coming in don't hide the departures the other way", () => {
  const live = [row(X95, 3000, { kind: "gps", vehicle: "oasa:61226", headsign: "ΑΕΡ/ΝΑΣ ΑΘΗΝΩΝ - ΣΥΝΤΑΓΜΑ (EXPRESS)" })];
  const out = row(X95, 1500, { headsign: "ΣΥΝΤΑΓΜΑ - ΑΕΡΟΛ. ΑΘΗΝΩΝ (EXPRESS)" });
  assert.deepEqual(mergeArrivals(live, [out]), [out, live[0]]);
});

test("the same way written differently is still replaced", () => {
  const live = [row("oasa:830", 3000, { kind: "gps", vehicle: "oasa:30853", headsign: "ΑΓ. ΒΑΡΒΑΡΑ - ΣΤ. ΚΟΡΥΔΑΛΛΟΣ" })];
  const base = [row("oasa:830", 2800, { headsign: "ΑΓ.ΒΑΡΒΑΡΑ - ΣΤ.ΚΟΡΥΔΑΛΛΟΣ (ΠΡΟΣΩΡΙΝΗ ΛΟΓΩ ΕΡΓΩΝ)" })];
  assert.deepEqual(mergeArrivals(live, base), live);
});

test("a line's later departures stay, even when another line is live further ahead", () => {
  const live = [row(X95, 1480, { kind: "gps", vehicle: "oasa:61224" }), row("oasa:060", 9000, { kind: "gps", vehicle: "oasa:61225" })];
  const base = [row(X95, 1300), row(X95, 5000), row("oasa:400", 1200)];
  assert.deepEqual(mergeArrivals(live, base).map((a) => [a.line, a.at]), [
    ["oasa:400", 1200],
    [X95, 1480],
    [X95, 5000],
    ["oasa:060", 9000],
  ]);
});
