import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { test } from "node:test";
import {
  athensTime,
  departures,
  isHoliday,
  markerBuses,
  offShape,
  timetableArrivals,
  timetableVehicles,
  type LocalFile,
} from "../src/lib/timetable.ts";

const file: LocalFile = {
  area: "Δοκιμή",
  operator: "Δήμος",
  mode: "municipal",
  sources: [],
  stops: {
    "muni:x:a": { name: "Α", lat: 38, lon: 23.7 },
    "muni:x:b": { name: "Β", lat: 38.01, lon: 23.7 },
    "muni:x:c": { name: "Γ", lat: 38.02, lon: 23.7 },
  },
  lines: [
    {
      id: "muni:x:1",
      label: "1",
      name: "Α - Γ",
      color: "#D96B1A",
      patterns: [
        {
          id: "muni:x:1:0",
          headsign: "Γ",
          direction: 0,
          stops: ["muni:x:a", "muni:x:b", "muni:x:c"],
          along: [0, 1112, 2224],
          minutes: [0, 5, 10],
          timed: "estimate",
          trips: [
            { days: "12345", at: ["08:00", "23:55"] },
            { days: "6", at: ["09:00"] },
          ],
          shape: [
            [23.7, 38],
            [23.7, 38.02],
          ],
        },
      ],
    },
  ],
};
const [line] = file.lines;
const [pattern] = line.patterns;
const ktel: LocalFile = {
  ...file,
  mode: "bus",
  noService: ["12-25", "01-01"],
  lastTrip: { "12-24": "20:15" },
  lines: [{ ...line, patterns: [{ ...pattern, trips: [{ days: "1234567", at: ["08:00", "20:15", "22:00"] }, { days: "7", at: ["10:00"] }] }] }],
};

test("Athens clock, winter and summer", () => {
  assert.equal(athensTime("2026-12-22", 8 * 60), Date.parse("2026-12-22T06:00:00Z") / 1000);
  assert.equal(athensTime("2026-07-22", 8 * 60), Date.parse("2026-07-22T05:00:00Z") / 1000);
  assert.equal(athensTime("2026-12-22", 24 * 60 + 5), Date.parse("2026-12-22T22:05:00Z") / 1000);
});

test("public holidays, fixed and around Easter", () => {
  for (const d of ["2026-12-25", "2026-02-23", "2026-04-10", "2026-04-13", "2026-06-01", "2027-03-15"]) assert.ok(isHoliday(d), d);
  for (const d of ["2026-12-24", "2026-04-14"]) assert.ok(!isHoliday(d), d);
});

test("trips run on their own days only", () => {
  assert.deepEqual(departures(file, pattern, "2026-12-22"), ["08:00", "23:55"]); // Tuesday
  assert.deepEqual(departures(file, pattern, "2026-12-19"), ["09:00"]);
  assert.deepEqual(departures(file, pattern, "2026-12-20"), []);
  assert.deepEqual(departures(file, pattern, "2026-12-25"), []); // municipal buses rest on holidays
  const [p] = ktel.lines[0].patterns;
  assert.deepEqual(departures(ktel, p, "2026-12-24"), ["08:00", "20:15"]); // Christmas Eve ends early
  assert.deepEqual(departures(ktel, p, "2026-12-25"), []);
  assert.deepEqual(departures(ktel, p, "2027-01-06"), ["08:00", "10:00", "20:15", "22:00"]); // Epiphany: as on Sundays
});

test("arrivals: published times and worked-out ones are told apart", () => {
  const now = athensTime("2026-12-22", 7 * 60 + 58);
  const [a] = timetableArrivals(file, "muni:x:a", now);
  assert.equal(a.at, athensTime("2026-12-22", 8 * 60));
  assert.equal(a.kind, "timetable");
  assert.equal(a.vehicle, null);
  const [b] = timetableArrivals(file, "muni:x:b", now + 4 * 60);
  assert.equal(b.at, athensTime("2026-12-22", 8 * 60 + 5));
  assert.equal(b.kind, "estimate");
  assert.equal(b.vehicle, timetableVehicles(file, "muni:x:1", now + 4 * 60)[0].id);
  assert.deepEqual(timetableArrivals(file, "muni:x:c", now), []); // nobody boards at the end
  assert.deepEqual(timetableArrivals(file, "muni:x:nowhere", now), []);
});

test("the next bus shows even when it is hours away, but not days", () => {
  const at = (d: string, m: number) => timetableArrivals(file, "muni:x:a", athensTime(d, m)).map((a) => a.at);
  assert.deepEqual(at("2026-12-22", 8 * 60 + 1), [athensTime("2026-12-22", 23 * 60 + 55)]);
  assert.deepEqual(at("2026-12-19", 9 * 60 + 1), []); // Saturday → Monday
});

test("a bus that left before midnight is still on the road after it", () => {
  const now = athensTime("2026-12-23", 0) + 150; // 00:02:30, 7.5 min after 23:55
  const [v] = timetableVehicles(file, "muni:x:1", now);
  assert.equal(v.kind, "estimate");
  assert.equal(v.nextStop, "muni:x:c");
  assert.ok(Math.abs(v.lat - 38.015) < 0.0002, String(v.lat));
  assert.ok(v.path!.length > 1);
  assert.deepEqual(timetableVehicles(file, "muni:x:1", now + 600), []);
});

test("Glyfada's map: stops are not buses", () => {
  const stop = { icon_url: "https://x/images/station/image-bus-stop.png?id=1", lat: "38.001", lon: "23.7", description: "<b>Α</b>" };
  const bus = { icon_url: "https://x/images/bus.png", lat: "38.0101", lon: "23.7001", description: "<b>ΒΑΝ 3</b>" };
  const far = { ...bus, lat: "38.2" };
  const found = markerBuses([stop, bus, far], line, 1000);
  assert.equal(found.length, 1);
  assert.equal(found[0].id, "muni:x:1:bus:ΒΑΝ 3");
  assert.equal(found[0].kind, "gps");
});

// ---------- the data itself ----------

const dir = new URL("../data/municipal/", import.meta.url);
for (const name of readdirSync(dir).filter((n) => n.endsWith(".json"))) {
  test(`data/municipal/${name} holds together`, () => {
    const f = JSON.parse(readFileSync(new URL(name, dir), "utf8")) as LocalFile;
    assert.ok(f.sources.length > 0 && f.sources.every((s) => s.name && s.url && s.checked), "sources");
    assert.ok(f.operator && f.lines.length > 0);
    const seen = new Set<string>();
    const unique = (id: string) => assert.ok(!seen.has(id) && seen.add(id), `${id} twice`);
    for (const [id, s] of Object.entries(f.stops)) {
      assert.ok(s.name.trim() && s.lat > 37.6 && s.lat < 38.4 && s.lon > 23.2 && s.lon < 24.2, `${id} ${s.name}`);
    }
    for (const l of f.lines) {
      unique(l.id);
      assert.match(l.id, f.mode === "municipal" ? /^muni:/ : /^ktel:/);
      assert.match(l.color, /^#[0-9A-F]{6}$/i);
      for (const p of l.patterns) {
        unique(p.id);
        assert.ok(p.stops.length > 1 && p.shape.length > 1, p.id);
        assert.equal(p.along.length, p.stops.length);
        assert.ok(p.along.every((m, i) => i === 0 || m >= p.along[i - 1]), `${p.id} goes backwards`);
        for (const s of p.stops) {
          assert.ok(f.stops[s], `${p.id}: ${s} unknown`);
          const off = offShape([f.stops[s].lon, f.stops[s].lat], p.shape);
          assert.ok(off < 130, `${p.id}: ${f.stops[s].name} is ${Math.round(off)} m from the route`);
        }
        assert.equal(!!p.minutes, !!p.trips, p.id);
        if (!p.minutes) continue;
        assert.equal(p.minutes.length, p.stops.length);
        assert.ok(p.minutes[0] === 0 && p.minutes.every((m, i) => i === 0 || m >= p.minutes![i - 1]), `${p.id} minutes`);
        assert.ok(p.timed === "official" || p.timed === "estimate");
        for (const t of p.trips!) {
          assert.match(t.days, /^[1-7]+$/);
          assert.ok(t.at.length > 0 && t.at.every((x) => /^([01]\d|2[0-3]):[0-5]\d$/.test(x)), `${p.id} ${t.at}`);
          assert.deepEqual(t.at, [...new Set(t.at)].sort(), p.id);
        }
      }
    }
  });
}
