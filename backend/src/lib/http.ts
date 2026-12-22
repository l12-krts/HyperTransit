export class UpstreamError extends Error {
  constructor(
    public url: string,
    public status: number,
  ) {
    super(`Upstream ${status} for ${new URL(url).host}`);
  }
}

/** For small public servers: a plain client name is all they need. */
export const PLAIN_AGENT = { "user-agent": "transit-client/1.0" };

export async function fetchJson<T>(url: string, init: RequestInit & { timeoutMs?: number } = {}): Promise<T> {
  const { timeoutMs = 12_000, ...rest } = init;
  const res = await fetch(url, {
    ...rest,
    headers: { "user-agent": "HyperTransit/0.1", accept: "application/json", ...rest.headers },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) throw new UpstreamError(url, res.status);
  const text = await res.text();
  // OASA returns an empty body or "null" when a stop has no arrivals.
  if (!text || text === "null") return null as T;
  return JSON.parse(text) as T;
}

export async function fetchBytes(url: string, timeoutMs = 60_000): Promise<Uint8Array> {
  const res = await fetch(url, {
    headers: { "user-agent": "HyperTransit/0.1" },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) throw new UpstreamError(url, res.status);
  return new Uint8Array(await res.arrayBuffer());
}

export function json(data: unknown, init: ResponseInit & { maxAge?: number } = {}): Response {
  const { maxAge = 0, ...rest } = init;
  return Response.json(data, {
    ...rest,
    headers: {
      "cache-control": maxAge > 0 ? `private, max-age=${maxAge}` : "no-store",
      ...rest.headers,
    },
  });
}

export function errorResponse(err: unknown): Response {
  if (err instanceof HttpError) return json({ error: err.message }, { status: err.status });
  if (err instanceof UpstreamError) return json({ error: err.message }, { status: 502 });
  console.error(err);
  return json({ error: "Internal error" }, { status: 500 });
}

export class HttpError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}

export const nowSec = () => Math.floor(Date.now() / 1000);
