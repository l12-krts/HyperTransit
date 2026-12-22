// Packs the streets of greater Athens into data/streets.bin.gz for the walking map in Live Activities.
// Input: `osmium export -f geojsonseq` of the highway ways. Run by .github/workflows/streets.yml.
// Usage: node scripts/build-streets.mjs <streets.geojsonseq> <out.bin.gz>
import { createReadStream, writeFileSync } from "node:fs";
import { createInterface } from "node:readline";
import { gzipSync } from "node:zlib";
import { packStreets, simplify, streetWidth } from "../src/lib/streets.ts";

const [input, output] = process.argv.slice(2);
const streets = [];
for await (const raw of createInterface({ input: createReadStream(input) })) {
  const line = raw.replace(/^\x1e/, "").trim();
  if (!line) continue;
  const { geometry, properties } = JSON.parse(line);
  if (geometry.type !== "LineString" || properties.area === "yes") continue;
  streets.push({ w: streetWidth(properties.highway ?? ""), p: simplify(geometry.coordinates) });
}
const bytes = gzipSync(packStreets(streets), { level: 9 });
writeFileSync(output, bytes);
console.log(`${streets.length} streets, ${(bytes.length / 1e6).toFixed(2)} MB`);
if (streets.length < 30_000) throw new Error("Too few streets: the extract looks incomplete");
