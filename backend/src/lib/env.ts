function req(name: string): string {
  const v = process.env[name];
  if (!v) throw new Error(`Missing env ${name} (run scripts/secrets.sh)`);
  return v;
}

export const env = {
  get googleClientIds(): string[] {
    return [process.env.GOOGLE_IOS_CLIENT_ID, process.env.GOOGLE_WEB_CLIENT_ID].filter(
      (v): v is string => !!v,
    );
  },
  get adminEmail(): string {
    return req("ADMIN_EMAIL").trim().toLowerCase();
  },
  get sessionSecret(): Uint8Array {
    return new TextEncoder().encode(req("SESSION_SECRET"));
  },
  get motisUrl(): string {
    return process.env.MOTIS_URL ?? "http://motis:8080";
  },
  get dataDir(): string {
    return process.env.DATA_DIR ?? "./data/runtime";
  },
  staseisUrl: process.env.STASEIS_URL ?? "https://transit.haroldpoi.dev",
  oasaUrl: process.env.OASA_URL ?? "https://telematics.oasa.gr/api/",
  railwayStreamUrl: process.env.RAILWAY_STREAM_URL ?? "https://railway.gov.gr/api/train-stream",
  /** GBFS v2 systems, space-separated. Glyfada, Alimos, Elliniko - Argyroupoli and Palaio Faliro. */
  bikeFeeds: (
    process.env.BIKE_FEEDS ?? ["gx", "gv", "gu", "gy"].map((s) => `https://gbfs.nextbike.net/maps/gbfs/v2/nextbike_${s}/gbfs.json`).join(" ")
  )
    .split(/\s+/)
    .filter(Boolean),
  overpassUrl: process.env.OVERPASS_URL ?? "https://overpass-api.de/api/interpreter",
};
