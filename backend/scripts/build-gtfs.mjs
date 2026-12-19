#!/usr/bin/env node
// Assembles the STASY (metro + tram) GTFS published as loose .txt files on
// catalog.growthfund.gr (CC BY 4.0) into a zip MOTIS can import.
import { writeFile } from "node:fs/promises";
import { zipSync } from "fflate";

const out = process.argv[2] ?? "stasy.zip";
const pkg = await (await fetch("https://catalog.growthfund.gr/api/3/action/package_show?id=dromologia-statheron-sygkinonion")).json();
const files = {};
for (const r of pkg.result.resources) {
  const name = decodeURIComponent(r.url.split("/").pop());
  if (!name.endsWith(".txt")) continue;
  const res = await fetch(r.url);
  if (!res.ok) throw new Error(`${name}: ${res.status}`);
  files[name] = new Uint8Array(await res.arrayBuffer());
  console.log(`  ${name} ${files[name].length} B`);
}
for (const required of ["agency.txt", "stops.txt", "routes.txt", "trips.txt", "stop_times.txt"]) {
  if (!files[required]) throw new Error(`missing ${required}`);
}
await writeFile(out, zipSync(files));
console.log(`✓ ${out}`);
