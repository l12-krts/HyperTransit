import assert from "node:assert/strict";
import { test } from "node:test";
import type { Pattern } from "../src/lib/types.ts";
import { parseHeadsign, variantsOf } from "../src/lib/variants.ts";

const p = (id: string, direction: number, headsign: string, stops = 10): Pattern => ({
  id,
  direction,
  headsign,
  stops: Array.from({ length: stops }, (_, i) => `${id}-${i}`),
  shape: [],
});

test("letters are variants, abbreviations are not", () => {
  assert.equal(parseHeadsign("Β ΣΤ. ΔΟΥΚ. ΠΛΑΚΕΝΤΙΑΣ - Ν. ΒΟΥΤΖΑΣ").letter, "Β");
  assert.equal(parseHeadsign("Γ* ΝΕΑ ΜΑΚΡΗ - ΠΑΛΛΗΝΗ").letter, "Γ");
  assert.equal(parseHeadsign("Ν. ΙΩΝΙΑ - ΚΑΛΟΓΡΕΖΑ").letter, null);
  assert.equal(parseHeadsign("Α. ΠΑΤΗΣΙΑ - Ν. ΠΑΓΚΡΑΤΙ").letter, null);
});

test("bracketed place names stay in the title, run notes don't", () => {
  const h = parseHeadsign("Β ΣΤ. ΔΟΥΚ. ΠΛΑΚΕΝΤΙΑΣ - Ν. ΒΟΥΤΖΑΣ (2ο Γυμνάσιο) (ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ)");
  assert.equal(h.title, "ΣΤ. ΔΟΥΚ. ΠΛΑΚΕΝΤΙΑΣ - Ν. ΒΟΥΤΖΑΣ (2ο Γυμνάσιο)");
  assert.equal(h.note, "ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ");
});

test("314 splits into 314, 314Β and 314Γ, the everyday route first", () => {
  const v = variantsOf("314", [
    p("b0", 0, "Β ΣΤ. ΠΛΑΚΕΝΤΙΑΣ - Ν. ΒΟΥΤΖΑΣ", 53),
    p("b1", 1, "Β Ν. ΒΟΥΤΖΑΣ - ΣΤ. ΠΛΑΚΕΝΤΙΑΣ", 53),
    p("c1", 1, "Γ ΝΕΑ ΜΑΚΡΗ - ΣΤ. ΠΛΑΚΕΝΤΙΑΣ", 65),
    p("c0", 0, "Γ ΣΤ. ΠΛΑΚΕΝΤΙΑΣ - ΝΕΑ ΜΑΚΡΗ", 66),
    p("a0", 0, "ΣΤ. ΠΛΑΚΕΝΤΙΑΣ - ΡΑΦΗΝΑ", 51),
    p("a1", 1, "ΡΑΦΗΝΑ - ΣΤ. ΠΛΑΚΕΝΤΙΑΣ", 52),
    p("p0", 0, "ΣΤ. ΠΛΑΚΕΝΤΙΑΣ - ΡΑΦΗΝΑ (ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ)", 66),
  ]);
  assert.deepEqual(v.map((x) => [x.label, x.note, x.patterns]), [
    ["314", null, ["a0", "a1"]],
    ["314Β", null, ["b0", "b1"]],
    ["314Γ", null, ["c0", "c1"]],
    ["314", "ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ", ["p0"]],
  ]);
});

test("a direction that only has a roadworks route borrows it", () => {
  const v = variantsOf("11", [p("x", 0, "Α. ΠΑΤΗΣΙΑ - Ν. ΕΛΒΕΤΙΑ"), p("y", 1, "Ν. ΕΛΒΕΤΙΑ - Α. ΠΑΤΗΣΙΑ (Προσωρινή λόγω έργων)")]);
  assert.deepEqual(v.map((x) => x.patterns), [["x", "y"]]);
});

// About 111 m per 0.001 of latitude: the ends of these routes are kilometers apart.
const at = (lat: number) => ({ lat, lon: 23.7 });
const via = (id: string, direction: number, headsign: string, stops: string[]): Pattern => ({ id, direction, headsign, stops, shape: [] });

test("740: a route hidden under the same name and direction stands on its own, with its return", () => {
  const stops = { a: at(38), b: at(38.01), c: at(38.02), d: at(38.03), x: at(38.1), x2: at(38.1005), a2: at(38.0005) };
  const v = variantsOf(
    "740",
    [
      via("to", 0, "ΧΩΡΙΟ - ΟΑΚΑ", ["a", "b", "x"]),
      via("back", 0, "ΟΑΚΑ - ΧΩΡΙΟ", ["x2", "c", "a2"]),
      via("loop", 0, "ΧΩΡΙΟ - ΑΓ. ΑΝΝΑ", ["a", "b", "c", "d", "a"]),
      via("short", 0, "ΧΩΡΙΟ - ΑΓ. ΑΝΝΑ", ["a", "b", "c"]),
    ],
    stops,
  );
  assert.deepEqual(v.map((x) => x.patterns), [["loop"], ["to", "back"]]);
  assert.equal(new Set(v.map((x) => x.id)).size, 2);
});

test("'X ΕΩΣ Y' runs don't stand in for the everyday route, and pair up both ways", () => {
  const stops = { p: at(38), o: at(38.05), n: at(38.1), q: at(38.2) };
  const v = variantsOf(
    "115",
    [
      via("out", 0, "ΓΛΥΦΑΔΑ - ΚΙΤΣΙ", ["p", "o"]),
      via("in", 1, "ΚΙΤΣΙ - ΓΛΥΦΑΔΑ", ["o", "p"]),
      via("far", 1, "ΚΙΤΣΙ - ΑΚΑΔΗΜΙΑ (ΚΙΤΣΙ - ΑΚΑΔΗΜΙΑ)", ["o", "p", "n"]),
      via("e", 0, "ΓΛΥΦΑΔΑ - ΚΙΤΣΙ (ΕΩΣ ΟΜΟΝΟΙΑ)", ["p", "q"]),
      via("f", 1, "ΚΙΤΣΙ - ΓΛΥΦΑΔΑ (ΑΠΟ ΟΜΟΝΟΙΑ)", ["q", "p"]),
    ],
    stops,
  );
  assert.deepEqual(v.map((x) => [x.note, x.patterns]), [
    [null, ["out", "in"]],
    ["ΕΩΣ ΟΜΟΝΟΙΑ", ["e", "f"]],
    ["ΚΙΤΣΙ - ΑΚΑΔΗΜΙΑ", ["far"]],
  ]);
});
