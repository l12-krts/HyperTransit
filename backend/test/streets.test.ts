import assert from "node:assert/strict";
import { test } from "node:test";
import { packStreets, parseBox, simplify, streetsInside, streetWidth, type Street } from "../src/lib/streets.ts";

test("a box grows to the grid, and bad or huge ones are refused", () => {
  assert.deepEqual(parseBox("23.72345,37.96411,23.7291,37.9699"), [23.723, 37.964, 23.73, 37.97]);
  for (const bad of [null, "", "1,2,3", "a,b,c,d", "23.8,37.9,23.7,38", "23.7,37.9,23.9,38", ",,,"]) assert.equal(parseBox(bad), null);
});

test("simplify keeps corners and both ends, drops points on a straight", () => {
  const line: [number, number][] = [[23.72, 37.96], [23.721, 37.96], [23.722, 37.96], [23.722, 37.961]];
  assert.deepEqual(simplify(line), [line[0], line[2], line[3]]);
});

test("packed streets come back, cut by the box", () => {
  const long: Street = { w: 1, p: Array.from({ length: 600 }, (_, i) => [23.7 + i / 1e5, 37.9] as [number, number]) };
  const jump: Street = { w: 3, p: [[23.6, 37.9], [24.0, 37.9], [24.0, 37.901]] };
  const b = packStreets([{ w: 2, p: [[23.72345, 37.96411], [23.7291, 37.9699]] }, long, jump]);
  assert.deepEqual(streetsInside(b, [23.72, 37.96, 23.73, 37.97]), [{ w: 2, p: [[23.72345, 37.96411], [23.7291, 37.9699]] }]);
  const parts = streetsInside(b, [23.69, 37.89, 23.71, 37.9]);
  assert.equal(parts.length, 3);
  assert.deepEqual(parts[1].p[0], parts[0].p.at(-1), "a long street stays joined");
  assert.deepEqual(parts.at(-1)!.p.at(-1), long.p.at(-1));
  assert.deepEqual(streetsInside(b, [23.99, 37.89, 24.01, 37.91]), [{ w: 3, p: [[24.0, 37.9], [24.0, 37.901]] }]);
});

test("main roads are drawn wider", () => {
  assert.deepEqual(["primary_link", "tertiary", "residential"].map(streetWidth), [3, 2, 1]);
});
