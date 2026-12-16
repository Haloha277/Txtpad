import { getConfig } from './config.js';

export interface StateStore {
  get<T>(key: string): Promise<T | null>;
  set<T>(key: string, value: T, ttlSeconds?: number): Promise<void>;
  delete(key: string): Promise<void>;
  setIfAbsent<T>(key: string, value: T, ttlSeconds?: number): Promise<boolean>;
  increment(key: string, ttlSeconds: number): Promise<number>;
  pushToList<T>(key: string, item: T, maxLength?: number, ttlSeconds?: number): Promise<void>;
  getList<T>(key: string): Promise<T[]>;
}

interface MemoryEntry {
  serialized: string;
  expiresAtMs: number | null;
}

/**
 * In-memory TTL store used by default for zero-config deployments, local dev, and tests.
 * Persists in a process-level global singleton so warm Vercel lambda invocations share state.
 */
export class MemoryStateStore implements StateStore {
  private readonly data = new Map<string, MemoryEntry>();
  private readonly lists = new Map<string, { items: string[]; expiresAtMs: number | null }>();
  private readonly counters = new Map<string, { count: number; expiresAtMs: number }>();

  private purgeIfExpired(key: string): void {
    const entry = this.data.get(key);
    if (entry && entry.expiresAtMs !== null && Date.now() >= entry.expiresAtMs) {
      this.data.delete(key);
    }
  }

  async get<T>(key: string): Promise<T | null> {
    this.purgeIfExpired(key);
    const entry = this.data.get(key);
    if (!entry) return null;
    return JSON.parse(entry.serialized) as T;
  }

  async set<T>(key: string, value: T, ttlSeconds?: number): Promise<void> {
    const expiresAtMs =
      ttlSeconds && ttlSeconds > 0 ? Date.now() + ttlSeconds * 1000 : null;
    this.data.set(key, {
      serialized: JSON.stringify(value),
      expiresAtMs,
    });
  }

  async delete(key: string): Promise<void> {
    this.data.delete(key);
    this.lists.delete(key);
    this.counters.delete(key);
  }

  async setIfAbsent<T>(key: string, value: T, ttlSeconds?: number): Promise<boolean> {
    this.purgeIfExpired(key);
    if (this.data.has(key)) {
      return false;
    }
    await this.set(key, value, ttlSeconds);
    return true;
  }

  async increment(key: string, ttlSeconds: number): Promise<number> {
    const now = Date.now();
    const current = this.counters.get(key);
    if (!current || now >= current.expiresAtMs) {
      const expiresAtMs = now + Math.max(1, ttlSeconds) * 1000;
      this.counters.set(key, { count: 1, expiresAtMs });
      return 1;
    }
    current.count += 1;
    return current.count;
  }

  async pushToList<T>(
    key: string,
    item: T,
    maxLength = 100,
    ttlSeconds = 86_400,
  ): Promise<void> {
    const now = Date.now();
    const existing = this.lists.get(key);
    const items =
      existing && (existing.expiresAtMs === null || now < existing.expiresAtMs)
        ? [...existing.items]
        : [];
    items.unshift(JSON.stringify(item));
    if (items.length > maxLength) {
      items.length = maxLength;
    }
    this.lists.set(key, {
      items,
      expiresAtMs: ttlSeconds > 0 ? now + ttlSeconds * 1000 : null,
    });
  }

  async getList<T>(key: string): Promise<T[]> {
    const existing = this.lists.get(key);
    if (!existing) return [];
    if (existing.expiresAtMs !== null && Date.now() >= existing.expiresAtMs) {
      this.lists.delete(key);
      return [];
    }
    return existing.items.map((item) => JSON.parse(item) as T);
  }

  clearAll(): void {
    this.data.clear();
    this.lists.clear();
    this.counters.clear();
  }
}

/**
 * Optional Upstash Redis REST adapter requiring zero extra runtime dependencies.
 * Activated automatically when UPSTASH_REDIS_REST_URL and UPSTASH_REDIS_REST_TOKEN are set.
 */
export class UpstashRedisStateStore implements StateStore {
  constructor(
    private readonly baseUrl: string,
    private readonly token: string,
  ) {}

  private async exec<R = unknown>(command: (string | number)[]): Promise<R> {
    const res = await fetch(this.baseUrl, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${this.token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(command),
    });

    if (!res.ok) {
      throw new Error(`Upstash Redis error: HTTP ${res.status}`);
    }

    const payload = (await res.json()) as { result?: R; error?: string };
    if (payload.error) {
      throw new Error(`Upstash Redis command error: ${payload.error}`);
    }
    return payload.result as R;
  }

  async get<T>(key: string): Promise<T | null> {
    const raw = await this.exec<string | null>(['GET', key]);
    if (!raw) return null;
    return JSON.parse(raw) as T;
  }

  async set<T>(key: string, value: T, ttlSeconds?: number): Promise<void> {
    const serialized = JSON.stringify(value);
    if (ttlSeconds && ttlSeconds > 0) {
      await this.exec(['SET', key, serialized, 'EX', Math.ceil(ttlSeconds)]);
    } else {
      await this.exec(['SET', key, serialized]);
    }
  }

  async delete(key: string): Promise<void> {
    await this.exec(['DEL', key]);
  }

  async setIfAbsent<T>(key: string, value: T, ttlSeconds?: number): Promise<boolean> {
    const serialized = JSON.stringify(value);
    const cmd: (string | number)[] = ['SET', key, serialized, 'NX'];
    if (ttlSeconds && ttlSeconds > 0) {
      cmd.push('EX', Math.ceil(ttlSeconds));
    }
    const result = await this.exec<string | null>(cmd);
    return result === 'OK';
  }

  async increment(key: string, ttlSeconds: number): Promise<number> {
    const count = await this.exec<number>(['INCR', key]);
    if (count === 1 && ttlSeconds > 0) {
      await this.exec(['EXPIRE', key, Math.ceil(ttlSeconds)]);
    }
    return count;
  }

  async pushToList<T>(
    key: string,
    item: T,
    maxLength = 100,
    ttlSeconds = 86_400,
  ): Promise<void> {
    await this.exec(['LPUSH', key, JSON.stringify(item)]);
    await this.exec(['LTRIM', key, 0, Math.max(0, maxLength - 1)]);
    if (ttlSeconds > 0) {
      await this.exec(['EXPIRE', key, Math.ceil(ttlSeconds)]);
    }
  }

  async getList<T>(key: string): Promise<T[]> {
    const rawItems = await this.exec<string[]>(['LRANGE', key, 0, -1]);
    return (rawItems ?? []).map((item) => JSON.parse(item) as T);
  }
}

const GLOBAL_STORE_KEY = '__txtpad_mcp_state_store__';

export function getStateStore(): StateStore {
  const globalObj = globalThis as Record<string, unknown>;
  const existing = globalObj[GLOBAL_STORE_KEY] as StateStore | undefined;
  if (existing) {
    return existing;
  }

  const config = getConfig();
  const store: StateStore =
    config.upstashRedisRestUrl && config.upstashRedisRestToken
      ? new UpstashRedisStateStore(
          config.upstashRedisRestUrl,
          config.upstashRedisRestToken,
        )
      : new MemoryStateStore();

  globalObj[GLOBAL_STORE_KEY] = store;
  return store;
}

export function setStateStoreForTests(store: StateStore): void {
  const globalObj = globalThis as Record<string, unknown>;
  globalObj[GLOBAL_STORE_KEY] = store;
}
