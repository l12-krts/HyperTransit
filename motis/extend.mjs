#!/usr/bin/env node
// Athens' published timetables often end weeks before the next one appears. This repeats each
// weekday's last known service (Sunday's, or the last holiday's, on public holidays) so planning
// keeps working until then. Prints the new calendar_dates.txt; nothing if the feed still runs.
//   node extend.mjs feed.zip [days] > calendar_dates.txt
import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
const { strFromU8, unzipSync } = createRequire(new URL("../backend/package.json", import.meta.url))("fflate");

const DAY = 86400e3;
const key = (t) => new Date(t).toISOString().slice(0, 10).replaceAll("-", "");
const time = (k) => Date.UTC(+k.slice(0, 4), +k.slice(4, 6) - 1, +k.slice(6, 8));

/** Orthodox Easter Sunday (Meeus, Julian calendar + 13 days). */
function easter(y) {
  const d = (19 * (y % 19) + 15) % 30;
  const e = (2 * (y % 4) + 4 * (y % 7) - d + 34) % 7;
  const n = d + e + 114;
  return Date.UTC(y, Math.floor(n / 31) - 1, (n % 31) + 1) + 13 * DAY;
}
function isHoliday(t) {
  const k = key(t);
  if (["0101", "0106", "0325", "0501", "0815", "1028", "1225", "1226"].includes(k.slice(4))) return true;
  // Clean Monday, Good Friday, Easter Monday, Whit Monday.
  return [-48, -2, 1, 50].includes(Math.round((t - easter(+k.slice(0, 4))) / DAY));
}

function csv(bytes) {
  const [head, ...rows] = strFromU8(bytes).replace(/^\uFEFF/, "").split(/\r?\n/).filter((l) => l.trim())
    .map((l) => l.split(",").map((c) => c.trim().replace(/^"|"$/g, "")));
  return rows.map((r) => Object.fromEntries(head.map((h, i) => [h, r[i] ?? ""])));
}

const [file, days = "100"] = process.argv.slice(2);
const files = unzipSync(await readFile(file), { filter: (f) => /^calendar(_dates)?\.txt$/.test(f.name) });
const dates = files["calendar_dates.txt"] ? csv(files["calendar_dates.txt"]) : [];
const WEEK = ["sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday"];
const active = new Map(); // yyyymmdd → services
for (const c of files["calendar.txt"] ? csv(files["calendar.txt"]) : [])
  for (let t = time(c.start_date); t <= time(c.end_date); t += DAY)
    if (c[WEEK[new Date(t).getUTCDay()]] === "1") active.set(key(t), (active.get(key(t)) ?? new Set()).add(c.service_id));
for (const d of dates) {
  const s = active.get(d.date) ?? new Set();
  d.exception_type === "2" ? s.delete(d.service_id) : s.add(d.service_id);
  active.set(d.date, s);
}
const known = [...active.keys()].filter((k) => active.get(k).size).sort();
if (!known.length) throw new Error(`${file}: no service dates`);
const last = time(known.at(-1));
const until = Date.parse(new Date().toISOString().slice(0, 10)) + Number(days) * DAY;
if (last < until) {
  const byDay = new Map();
  let holiday = null;
  for (const k of known) {
    const t = time(k);
    if (isHoliday(t)) holiday = active.get(k);
    else byDay.set(new Date(t).getUTCDay(), active.get(k));
  }
  holiday ??= byDay.get(0);
  const out = ["service_id,date,exception_type", ...dates.map((d) => `${d.service_id},${d.date},${d.exception_type}`)];
  for (let t = last + DAY; t <= until; t += DAY)
    for (const s of (isHoliday(t) ? holiday : byDay.get(new Date(t).getUTCDay())) ?? []) out.push(`${s},${key(t)},1`);
  console.error(`  ${file}: ended ${key(last)}, repeated until ${key(until)}`);
  console.log(out.join("\n"));
} else console.error(`  ${file}: runs until ${key(last)}`);
