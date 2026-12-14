import { getOfflineCache, setOfflineCache } from './offlineStore';

interface CacheEntry<T> {
  data: T;
  updatedAt: number;
}

const cache = new Map<string, CacheEntry<unknown>>();

export function getCachedQuery<T>(key: string, staleTimeMs = 30_000): { data: T; isStale: boolean } | null {
  const entry = cache.get(key) as CacheEntry<T> | undefined;
  if (!entry) return null;
  return {
    data: entry.data,
    isStale: Date.now() - entry.updatedAt > staleTimeMs,
  };
}

export async function getPersistentCachedQuery<T>(key: string): Promise<T | null> {
  const mem = cache.get(key) as CacheEntry<T> | undefined;
  if (mem) return mem.data;
  const persisted = await getOfflineCache<T>(key);
  if (persisted) {
    cache.set(key, persisted);
    return persisted.data;
  }
  return null;
}

export function setCachedQuery<T>(key: string, data: T): void {
  cache.set(key, { data, updatedAt: Date.now() });
  void setOfflineCache(key, data);
}

export function invalidateQueryPrefix(prefix: string): void {
  for (const key of cache.keys()) {
    if (key.startsWith(prefix)) {
      cache.delete(key);
    }
  }
}
