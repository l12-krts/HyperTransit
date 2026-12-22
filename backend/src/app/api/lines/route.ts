import { authed } from "@/lib/auth";
import { json } from "@/lib/http";
import { localLines } from "@/lib/sources/municipal";
import * as staseis from "@/lib/sources/staseis";

export const dynamic = "force-dynamic";

/** Every line, all modes. The app caches this for local search and the Lines page. */
export const GET = authed(async () => {
  const [core, local] = await Promise.all([staseis.lines(), localLines()]);
  return json({ lines: [...core, ...local] }, { maxAge: 3600 });
});
