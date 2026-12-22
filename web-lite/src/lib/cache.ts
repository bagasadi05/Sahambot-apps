import { get, set, del } from 'idb-keyval';

interface CacheEnvelope<T> {
  ts: number;
  data: T;
}

const memoryFallback = new Map<string, unknown>();

async function safeGet<T>(key: string): Promise<T | undefined> {
  try {
    return await get<T>(key);
  } catch {
    return memoryFallback.get(key) as T | undefined;
  }
}

async function safeSet(key: string, val: unknown): Promise<void> {
  memoryFallback.set(key, val);
  try {
    await set(key, val);
  } catch {
    // Fallback to memory in private mode / unit tests without IndexedDB
  }
}

export async function readCached<T>(key: string, maxAgeMs?: number): Promise<{ data: T; fresh: boolean } | null> {
  const env = await safeGet<CacheEnvelope<T>>(`sb_cache:${key}`);
  if (!env || env.data === undefined) return null;
  const fresh = maxAgeMs == null ? true : Date.now() - env.ts < maxAgeMs;
  return { data: env.data, fresh };
}

export async function writeCached<T>(key: string, data: T): Promise<void> {
  await safeSet(`sb_cache:${key}`, { ts: Date.now(), data } satisfies CacheEnvelope<T>);
}

export async function readState<T>(key: string, fallback: T): Promise<T> {
  const val = await safeGet<T>(`sb_state:${key}`);
  return val !== undefined ? val : fallback;
}

export async function writeState<T>(key: string, data: T): Promise<void> {
  await safeSet(`sb_state:${key}`, data);
}

export async function clearCacheKey(key: string): Promise<void> {
  memoryFallback.delete(`sb_cache:${key}`);
  try {
    await del(`sb_cache:${key}`);
  } catch {
    // ignore
  }
}
