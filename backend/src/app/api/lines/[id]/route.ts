import { authed } from "@/lib/auth";
import { HttpError, json } from "@/lib/http";
import { municipalDetail } from "@/lib/sources/municipal";
import * as staseis from "@/lib/sources/staseis";
import { variantsOf } from "@/lib/variants";

export const dynamic = "force-dynamic";
type Ctx = { params: Promise<{ id: string }> };

export const GET = authed<Ctx>(async (_req, _user, { params }) => {
  const id = decodeURIComponent((await params).id);
  const detail = id.startsWith("muni:") ? await municipalDetail(id) : await staseis.lineDetail(id);
  if (!detail) throw new HttpError(404, "Unknown line");
  return json({ ...detail, variants: variantsOf(detail.line.label, detail.patterns, detail.stops) }, { maxAge: 3600 });
});
