# HyperTransit

Athens transit, live: a native SwiftUI iOS app (Liquid Glass, Mapbox) with a self-hosted
Next.js backend and MOTIS router on a Raspberry Pi 5.

```
ios/        SwiftUI app + Live Activity widget (XcodeGen: ios/project.yml)
android/    Jetpack Compose app, same screens and features (Gradle)
backend/    Next.js API: auth + whitelist, live vehicles, arrivals, search, indoor, planning
motis/      MOTIS routing config + data prep (OSY, STASY, OSE GTFS + Attica OSM)
scripts/    secrets.sh (hidden-input .env writer), push-ci-secrets.sh, fetch-logos.sh
docs/       DECISIONS.md — everything we agreed on
```

## 1. Secrets (never committed)

```bash
./scripts/secrets.sh          # Mapbox pk token, Google iOS OAuth client ID, admin email, backend URL
./scripts/push-ci-secrets.sh  # copies the iOS build values into GitHub Actions secrets
```

`.env` and `ios/Config/Secrets.xcconfig` are gitignored. Values are read with echo off and never printed.

**Google OAuth:** create an *iOS* OAuth client in Google Cloud Console (bundle ID `gr.hypertransit.app`).
The app uses the authorization-code + PKCE flow with the reversed client ID as redirect scheme; the
backend verifies the ID token and checks the email whitelist. An API key is not needed for sign-in.

## 2. Backend on the Pi (Portainer)

```bash
docker compose up -d          # backend on :3480, MOTIS internal
docker compose --profile tunnel up -d   # + Cloudflare Tunnel (CLOUDFLARE_TUNNEL_TOKEN in .env)
```

Or in Portainer: *Stacks → Add stack → Repository*, point at this repo, and load `.env`.
CI also publishes `ghcr.io/l12-krts/hypertransit-backend:latest` (arm64 + amd64).

**Directions:** `ghcr.io/l12-krts/hypertransit-motis:latest` (arm64) is MOTIS with Attica's streets and
timetables already imported. The *Directions (MOTIS)* workflow rebuilds it on the 1st and 15th, checks
real trips through the backend, then publishes; re-pull it about once a month. OSY and STASY often let
their timetables run out, so `motis/extend.mjs` repeats the last known weeks (Sunday service on holidays).

| Source | Used for |
|---|---|
| OASA Telematics (HTTPS) | live bus/trolley GPS, stop predictions |
| staseis-rt | line catalog + colors, shapes, metro/tram schedule estimates, alerts, fallback planner |
| railway.gov.gr stream | live Hellenic Train / Proastiakos GPS |
| MOTIS (self-hosted) | trip planning with live delays, municipal and KTEL buses, shared bikes |
| AMCO's schemes on nextbike (GBFS) | bikes and docks in Glyfada, Alimos, Elliniko - Argyroupoli and Palaio Faliro |
| Municipalities, OpenStreetMap | e-bike stations of 25 more municipalities, without live counts, kept in `backend/data/bike-stations.json` with source and date |
| Municipalities, KTEL Attikis, OpenStreetMap | municipal and regional bus lines, kept in `backend/data/municipal/` with source and date |
| 3pi (Metamorfosi, Nea Ionia), topvision (Glyfada) | live municipal buses |
| Nominatim (Athens-bounded) | place search — keeps Mapbox to map loads only |
| Overpass / OSM | place details, photos, station indoor data |
| growthfund open data | ticket points, card points, Line 1 lifts, STASY GTFS |

## 3. iOS builds (no Mac)

Every push to `main` builds on GitHub's macOS runners:

- **HyperTransit-unsigned-ipa**: sideload with your Apple ID (AltStore / Sideloadly re-sign it).
- **HyperTransit-simulator-app**: an `.app` for x86sim (`x86sim` → install the .app).

Tag `v0.1.0` to attach the IPA to a GitHub release.

Free Apple ID limits: 7-day signing, no push notifications. Live Activities update locally
(background location while a trip or pinned vehicle is active; timeline mode in Low Power).

## 4. Android

`android/` is a native Kotlin app with the same screens. Every push that touches it builds a debug APK
(artifact **HyperTransit-android-debug**), runs lint and unit tests, and takes screenshots of the main
screens in an emulator (**android-screenshots**). It uses the same GitHub secrets as iOS, plus three
that Google sign-in needs. One-time setup:

1. `./scripts/android-signing.sh` makes the signing key (gitignored, back it up), copies it to the
   GitHub secrets and prints its SHA-1.
2. In Google Cloud Console, in the project of the iOS client, create two OAuth clients:
   an *Android* one (package `gr.hypertransit.app` and that SHA-1; its ID is not used anywhere) and a
   *Web application* one (no URLs needed).
3. Put the web client's ID in `GOOGLE_WEB_CLIENT_ID`: `./scripts/secrets.sh`, then
   `./scripts/push-ci-secrets.sh`, and in the backend's environment (Portainer), which then accepts
   both apps. Without it the backend works as before, for iOS only.

To build on a PC: JDK 21 and the Android SDK, then `cd android && ./gradlew assembleDebug`. Build values
come from the environment, `android/local.properties` or `.env`.

## 5. Logos

`./scripts/fetch-logos.sh` pulls public-domain Metro, Tram, Proastiakos and Hellenic Train SVGs
from Wikimedia Commons into `Assets.xcassets` as `logo-<mode>`. Until then (and for bus/trolley),
the map draws placeholders. KTEL and municipal icons are original SVGs.

## Status

- Backend: built and tested against live upstreams.
- iOS: written against Mapbox Maps 11.37 / iOS 26 APIs but **not yet compiled** (no Mac here) —
  the first CI run is the compile check.
- Municipal buses and KTEL: what is covered, what isn't and why is in `backend/data/municipal/README.md`.
- OSE timetable routing needs a Transitland API key (`TRANSITLAND_API_KEY`).
