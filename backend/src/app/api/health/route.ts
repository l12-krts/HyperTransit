import { json } from "@/lib/http";
export const dynamic = "force-dynamic";
export function GET() {
  return json({ ok: true, at: Math.floor(Date.now() / 1000) });
}
