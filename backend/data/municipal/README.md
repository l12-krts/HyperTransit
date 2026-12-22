# Municipal lines and KTEL Attikis

One JSON file per operator, read by `src/lib/sources/municipal.ts` and turned into GTFS for
directions by `scripts/build-local-gtfs.mjs`. The format is typed in `src/lib/timetable.ts`; the tests
in `test/timetable.test.ts` check every file. All collected by hand on 2026-12-22 (`checked` in each file).

## Where it comes from

- **Routes and stops**: OpenStreetMap route relations (ODbL), or the municipality's own live system for
  Glyfada, Metamorfosi and Nea Ionia. Stops without a name in OSM take the official list's name where the
  two match one to one, else the nearest OASA stop's (40 m) or street's.
- **Departures**: the operator's own page or PDF. Never estimated.
- **Times between**: `"timed": "official"` = published per stop (Marousi, Lykovrysi - Pefki);
  `"estimate"` = worked out from distance at 15 km/h, and shown as an estimate in the apps.
- **KTEL**: it publishes stops by name only and no route. Stops are the ones whose position is certain
  (same name on the same road in OASA's list or OSM). The path is the quickest road way between them, and
  the times between are driving times, fitted to its published Marathonas - Nea Makri - Rafina times. One
  bus that appears in several tables (Rafina 07:10, Marathonas 07:10, Grammatiko 07:10) is one trip.
- **Holidays**: municipal lines don't run. KTEL doesn't run on 25/12 and 1/1; on other holidays it is
  assumed to follow Sundays.

## Covered

| Area | Lines | Times | Live |
|---|---|---|---|
| Agios Dimitrios | Α, Β | none available | no |
| Chalandri | Β, Γ | departures; days not stated, shown Mon-Fri | no |
| Elliniko - Argyroupoli | 1, 2 | departures | no |
| Glyfada | 1, 2 | hours only (06:00-18:00) | topvision |
| Heraklio | 1 | departures | no |
| Lykovrysi - Pefki | 1 | per stop | no |
| Marousi | 10, 20, 30, 40, 80, Neratziotissa | per stop | no |
| Metamorfosi | 01 | none published | 3pi |
| Nea Ionia | 01, 01Α, 01Β, 02, 02Α, 02Β | departures | 3pi |
| Nea Smyrni | Κάτω, Άνω | departures | no |
| Papagou - Cholargos | 1, 2 | departures; line 1's days not stated, shown Mon-Fri | no |
| Vyronas | 10 | departures | no |
| KTEL Attikis | Marathonas (Rafina, Nea Makri), Grammatiko, Agia Marina, Airport - Rafina, Oropos, Megara | departures | no |

## Not covered, and why

- **Timetable or line list, but no stop positions**: Alimos 10 and 20 (its live system also needs a key),
  Ilioupoli, Dionysos, Aigaleo, Moschato - Tavros, Keratsini - Drapetsona, Megara (town), Vrilissia,
  Piraeus, Chaidari, Rafina - Pikermi, Lavreotiki, Kropia, Pallini, Vari - Voula - Vouliagmeni;
  Elliniko - Argyroupoli 1΄ and 4; Chalandri Ο; Galatsi.
- **No municipal line found**: Athens, Dafni - Ymittos, Agia Paraskevi, Kifisia, Filothei - Psychiko,
  Agia Varvara, Agioi Anargyroi - Kamatero, Ilion, Peristeri, Kallithea, Palaio Faliro, Marathon,
  Markopoulo, Paiania, Saronikos, Spata - Artemida, Oropos, Elefsina, Mandra, Fyli, Perama.
- **Site didn't answer or had nothing**: Petroupoli, Penteli, Korydallos, Zografou.
- **KTEL**: Lavrio, Sounio by the coast and Vilia - Erythres are suspended; Markopoulo - Porto Rafti has no
  published times; Chalkoutsi, Dilesi, Kalamos and Agioi Apostoloi stops have no published position.

# Shared bikes

`../bike-stations.json` holds the stations of schemes with no public live feed, one entry per municipality with
the page its list came from. Positions are those of the named square, building or crossing in OpenStreetMap;
a station whose position isn't certain is under `unplaced` and isn't shown. Checked on 2026-12-22.

- **Live, from nextbike**: Glyfada, Alimos, Elliniko - Argyroupoli, Palaio Faliro.
- **Athens**: about 50 docks are installed but there are no bikes. The tender for running it was awarded in
  October 2026, and its document has the places only as a map image.
- **Marousi**: only the 2013 scheme, which no longer runs. It joined the new programme; no stations published.
- **Metamorfosi**: six stations installed, start not confirmed. **Fyli**: places published, start not confirmed.
- **Withdrawn, suspended or never started**: Nea Smyrni, Ilioupoli, Aigaleo, Peristeri.
- **No station list found**: Perama, Chaidari, Agia Paraskevi, Galatsi, Heraklio, Kifisia, Moschato - Tavros,
  Nea Filadelfeia - Chalkidona, Filothei - Psychiko, Pallini, Piraeus, Mandra, Aspropyrgos and the rest of
  East Attica.
