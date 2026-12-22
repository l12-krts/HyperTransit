// OASA files several real-world routes under one line number. 314 holds the 314 to Rafina, the
// 314Β to Neos Voutzas and the 314Γ to Nea Makri, each with a "via Panorama" version; most other
// lines add short turns, night runs or market-day detours. Its route names say which is which:
//   "Β ΣΤ. ΔΟΥΚ. ΠΛΑΚΕΝΤΙΑΣ - ΠΑΛΛΗΝΗ - Ν. ΒΟΥΤΖΑΣ (2ο Γυμνάσιο) (ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ)"
//   └ letter                                                    └ note
// This groups a line's patterns into those variants so the app can show one at a time.

import type { Pattern, Variant } from "./types";

/** A lone letter before the name. "Ν. ΙΩΝΙΑ" and "Α. ΠΑΤΗΣΙΑ" are abbreviations, not variants. */
const LETTER = /^\s*([ΒΓΔΕΖBC])\s*\*?\s+(?=\S)/;
const LATIN: Record<string, string> = { B: "Β", C: "Γ" };

/** Bracketed text that describes the run ("ΜΕΣΩ …", "ΟΜΟΝΟΙΑ ΕΩΣ ΠΕΡΑΜΑ"), not a place name such as "(2ο Γυμνάσιο)". */
const NOTE =
  /^(ΑΠΟ|ΕΩΣ|ΜΕΧΡΙ|ΜΕΣΩ|ΕΝΑΛΛΑΚΤΙΚ|ΠΡΟΣΩΡΙΝ|ΝΥΧΤΕΡΙΝ|ΣΧΟΛΙΚ|ΚΥΚΛΙΚ|ΕΠΙΣΤΡΟΦ|ΚΑΘΕ|ΔΙΕΛΕΥΣ|ΔΡΟΜΟΛΟΓΙ|ΣΑΒΒΑΤ|ΚΥΡΙΑΚ|ΤΕΤΑΡΤ|ΔΕ-ΠΕ|ΛΑΪΚ|ΛΑΙΚ|\d{1,2}[:.]\d{2})|\s(ΕΩΣ|ΠΡΟΣ|-)\s/;
/** Notes for runs that only exist now and then; never the default choice. */
const OCCASIONAL = /ΕΝΑΛΛΑΚΤΙΚ|ΠΡΟΣΩΡΙΝ|ΣΧΟΛΙΚ|ΚΑΘΕ|ΛΑΪΚ|ΛΑΙΚ/;
/** The same route led around roadworks or a street market. */
const DETOUR = /ΕΝΑΛΛΑΚΤΙΚ|ΠΡΟΣΩΡΙΝ|ΛΑΪΚ|ΛΑΙΚ/;
/** Runs that cover only part of the route: "ΕΩΣ ΟΜΟΝΟΙΑ", "ΟΜΟΝΟΙΑ ΕΩΣ ΠΕΡΑΜΑ". */
const PARTIAL = /^(ΑΠΟ|ΕΩΣ|ΜΕΧΡΙ)\s|\s(ΑΠΟ|ΕΩΣ|-)\s/;

const upper = (s: string) =>
  s
    .normalize("NFD")
    .replace(/[\u0300\u0301]/g, "") // tonos only; dialytika stay
    .normalize("NFC")
    .toUpperCase()
    .replace(/^K/, "Κ") // Latin K typed for the Greek one
    .trim();

export function parseHeadsign(headsign: string): { letter: string | null; title: string; note: string | null } {
  const m = headsign.match(LETTER);
  const letter = m ? (LATIN[m[1]] ?? m[1]) : null;
  const rest = m ? headsign.slice(m[0].length) : headsign;
  const notes: string[] = [];
  const title = rest
    .replace(/-?\s*\(([^()]*)\)/g, (all, inner: string) => {
      if (!NOTE.test(upper(inner))) return all;
      notes.push(inner.trim());
      return "";
    })
    .replace(/\s+/g, " ")
    .replace(/\s*-\s*$/, "")
    .trim();
  return { letter, title, note: notes.join(" · ") || null };
}

const byLength = (a: Pattern, b: Pattern) => b.stops.length - a.stops.length || b.shape.length - a.shape.length;

type Spot = { lat: number; lon: number };
type Draft = { id: string; letter: string | null; note: string | null; patterns: Pattern[]; extra?: boolean };

const isDetour = (v: Draft) => DETOUR.test(upper(v.note ?? ""));
const isOccasional = (v: Draft) => OCCASIONAL.test(upper(v.note ?? ""));

/** `stops` (positions by id) tells whether two routes end at the same place, whichever side of the street. */
export function variantsOf(label: string, patterns: Pattern[], stops: Record<string, Spot> = {}): Variant[] {
  const near = (a: string, b: string, meters: number) => {
    if (a === b) return true;
    const p = stops[a];
    const q = stops[b];
    return !!p && !!q && Math.hypot((p.lat - q.lat) * 111_000, (p.lon - q.lon) * 88_000) < meters;
  };
  const start = (p: Pattern) => p.stops[0];
  const end = (p: Pattern) => p.stops[p.stops.length - 1];

  const groups = new Map<string, Draft>();
  for (const p of patterns) {
    const { letter, note } = parseHeadsign(p.headsign);
    const key = `${letter ?? ""}|${note ? upper(note) : ""}`;
    const g = groups.get(key) ?? { id: key, letter, note, patterns: [] };
    g.patterns.push(p);
    groups.set(key, g);
  }

  // Roadworks can leave one direction of the everyday route with only a "temporary" pattern.
  // That pattern is the everyday route for now, so it joins the main variant.
  for (const g of groups.values()) {
    if (g.note) continue;
    const have = new Set(g.patterns.map((p) => p.direction));
    for (const d of new Set(patterns.map((p) => p.direction))) {
      if (have.has(d)) continue;
      const donor = [...groups.values()]
        .filter((o) => o !== g && o.letter === g.letter && isOccasional(o))
        .flatMap((o) => o.patterns.filter((p) => p.direction === d).map((p) => ({ o, p })))
        .sort((a, b) => byLength(a.p, b.p))[0];
      if (!donor) continue;
      g.patterns.push(donor.p);
      donor.o.patterns = donor.o.patterns.filter((p) => p !== donor.p);
      if (donor.o.patterns.length === 0) groups.delete(donor.o.id);
    }
  }

  let drafts: Draft[] = [];
  for (const g of groups.values()) {
    // One pattern per direction: the fullest one.
    const dirs = [...new Set(g.patterns.map((p) => p.direction))].sort((a, b) => a - b);
    const picks = dirs.map((d) => g.patterns.filter((p) => p.direction === d).sort(byLength)[0]);
    drafts.push({ ...g, patterns: picks });

    // The rest are short turns along it, except those that go somewhere it doesn't (740 to ΟΑΚΑ,
    // filed under the same name and direction as the longer loop). Those stand on their own.
    const served = picks.flatMap((p) => p.stops);
    const servedIds = new Set(served);
    const extras: Pattern[] = [];
    for (const p of g.patterns.filter((p) => !picks.includes(p)).sort(byLength)) {
      const covered =
        [start(p), end(p)].every((s) => served.some((o) => near(s, o, 300))) &&
        p.stops.filter((s) => servedIds.has(s)).length >= 0.9 * p.stops.length;
      if (covered || extras.some((e) => near(start(e), start(p), 300) && near(end(e), end(p), 300))) continue;
      extras.push(p);
      drafts.push({ ...g, id: `${g.id}|${p.id}`, patterns: [p], extra: true });
    }
  }

  const size = (v: Draft) => Math.max(...v.patterns.map((p) => p.stops.length));
  const name = (v: Draft) => `${label}${v.letter ?? ""}`;
  // The everyday, un-lettered route first, then 314Β, 314Γ; short turns and one-off runs after.
  const rank = (v: Draft) => (isOccasional(v) ? 3 : v.extra || PARTIAL.test(upper(v.note ?? "")) ? 2 : v.note ? 1 : 0);
  const order = (a: Draft, b: Draft) =>
    rank(a) - rank(b) || name(a).localeCompare(name(b), "el") || b.patterns.length - a.patterns.length || size(b) - size(a);
  drafts.sort(order);

  // The way there and the way back can be filed apart: "ΕΩΣ ΟΜΟΝΟΙΑ" and "ΑΠΟ ΟΜΟΝΟΙΑ", or both
  // as the same direction. Put them together when each ends where the other starts.
  const origin = drafts[0]?.patterns[0]?.stops[0] ?? "";
  const oneWay = (v: Draft) => v.patterns.length === 1 && !near(start(v.patterns[0]), end(v.patterns[0]), 400);
  for (const v of drafts) {
    if (!oneWay(v) || isDetour(v)) continue;
    const [there] = v.patterns;
    const back = drafts
      .filter((o) => {
        if (o === v || !oneWay(o) || (o.letter !== v.letter && !o.extra && !v.extra)) return false;
        return near(end(there), start(o.patterns[0]), 600) && near(end(o.patterns[0]), start(there), 600);
      })
      .sort((a, b) => Number(isDetour(a)) - Number(isDetour(b)) || order(a, b))[0];
    if (!back) continue;
    // Outbound first: as filed, else the one leaving from where the everyday route does.
    const inbound = (p: Pattern) => (near(start(p), origin, 600) ? 0 : 1);
    const pair = [there, back.patterns[0]].sort((a, b) => a.direction - b.direction || inbound(a) - inbound(b));
    if (pair[0] !== there && !isDetour(back)) v.note = back.note;
    v.letter ??= back.letter;
    v.patterns = pair;
    back.patterns = [];
  }
  drafts = drafts.filter((v) => v.patterns.length > 0);

  // Two notes for one and the same route: keep the first.
  const route = (p: Pattern) => `${p.direction}:${p.stops.join()}`;
  drafts = drafts.filter((v, i) => {
    const earlier = new Set(drafts.slice(0, i).flatMap((o) => o.patterns.map(route)));
    return !v.patterns.every((p) => earlier.has(route(p)));
  });

  return drafts.sort(order).map((v) => ({
    id: v.id,
    label: name(v),
    title: parseHeadsign(v.patterns[0].headsign).title,
    note: v.note,
    occasional: isOccasional(v),
    patterns: v.patterns.map((p) => p.id),
  }));
}
