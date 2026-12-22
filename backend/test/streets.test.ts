import assert from "node:assert/strict";
import { test } from "node:test";
import { parseBox, simplify, streetWidth } from "../src/lib/streets.ts";

test("a box grows to the grid, and bad or huge ones are refused", () => {
  assert.deepEqual(parseBox("23.72345,37.96411,23.7291,37.9699"), [23.723, 37.964, 23.73, 37.97]);
  for (const bad of [null, "", "1,2,3", "a,b,c,d", "23.8,37.9,23.7,38", "23.7,37.9,23.9,38", ",,,"]) assert.equal(parseBox(bad), null);
});

test("simplify keeps corners and both ends, drops points on a straight", () => {
  const line: [number, number][] = [[23.72, 37.96], [23.721, 37.96], [23.722, 37.96], [23.722, 37.961]];
  assert.deepEqual(simplify(line), [line[0], line[2], line[3]]);
});

test("main roads are drawn wider", () => {
  assert.deepEqual(["primary_link", "tertiary", "residential"].map(streetWidth), [3, 2, 1]);
});
