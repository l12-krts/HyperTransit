// In-memory TTL cache with request coalescing: concurrent callers for the same key
// share one upstream request, which keeps us inside upstream rate budgets.

interface Entry<T> {
  value?: T;
  expires: number;
  pending?: Promise<T>;
}

const store = new Map<string, Entry<unknown>>();

export async function cached<T>(key: string, ttlMs: number, load: () => Promise<T>): Promise<T> {
  const now = Date.now();
  const hit = store.get(key) as Entry<T> | undefined;
  if (hit?.value !== undefined && hit.expires > now) return hit.value;
  if (hit?.pending) return hit.pending;

  const pending = load()
    .then((value) => {
      store.set(key, { value, expires: Date.now() + ttlMs });
      return value;
    })
    .catch((err) => {
      // Serve stale data rather than failing when an upstream blips.
      if (hit?.value !== undefined) {
        store.set(key, { value: hit.value, expires: Date.now() + Math.min(ttlMs, 10_000) });
        return hit.value;
      }
      store.delete(key);
      throw err;
    });
  store.set(key, { ...hit, expires: hit?.expires ?? 0, pending });
  return pending;
}
