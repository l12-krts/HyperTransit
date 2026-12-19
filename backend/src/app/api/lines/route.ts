import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { municipalLines } from "@/lib/sources/municipal";
import * as staseis from "@/lib/sources/staseis";

export const dynamic = "force-dynamic";

/** Every line, all modes. The app caches this for local search and the Lines page. */
export const GET = authed(async () => {
  const [core, muni] = await Promise.all([staseis.lines(), municipalLines()]);
  return json({ lines: [...core, ...muni] }, { maxAge: 3600 });
});
