import { getConfig } from './config.js';

export interface StateStore {
  get<T>(key: string): Promise<T | null>;
  mget<T>(keys: string[]): Promise<(T | null)[]>;
  set<T>(key: string, value: T, ttlSeconds?: number): Promise<void>;
  delete(key: string): Promise<void>;
  setIfAbsent<T>(key: string, value: T, ttlSeconds?: number): Promise<boolean>;
  increment(key: string, ttlSeconds: number): Promise<number>;
  pushToList<T>(key: string, item: T, maxLength?: number, ttlSeconds?: number): Promise<void>;
  getList<T>(key: string): Promise<T[]>;
  appendToQueue<T>(key: string, item: T, ttlSeconds?: number): Promise<void>;
  drainQueue<T>(key: string): Promise<T[]>;
}

export interface PersistenceDiagnostics {
  mode: 'upstash-redis' | 'upstash-redis-degraded' | 'in-memory-ephemeral';
  lastError?: string;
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
  private readonly queues = new Map<string, { items: string[]; expiresAtMs: number | null }>();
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

  async mget<T>(keys: string[]): Promise<(T | null)[]> {
    return Promise.all(keys.map((k) => this.get<T>(k)));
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
    this.queues.delete(key);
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

  async appendToQueue<T>(key: string, item: T, ttlSeconds = 120): Promise<void> {
    const now = Date.now();
    const existing = this.queues.get(key);
    const items =
      existing && (existing.expiresAtMs === null || now < existing.expiresAtMs)
        ? [...existing.items]
        : [];
    items.push(JSON.stringify(item));
    this.queues.set(key, {
      items,
      expiresAtMs: ttlSeconds > 0 ? now + ttlSeconds * 1000 : null,
    });
  }

  async drainQueue<T>(key: string): Promise<T[]> {
    const existing = this.queues.get(key);
    if (!existing) return [];
    this.queues.delete(key);
    if (existing.expiresAtMs !== null && Date.now() >= existing.expiresAtMs) {
      return [];
    }
    return existing.items.map((item) => JSON.parse(item) as T);
  }

  clearAll(): void {
    this.data.clear();
    this.lists.clear();
    this.queues.clear();
    this.counters.clear();
  }
}

/**
 * Optional Upstash Redis REST adapter requiring zero extra runtime dependencies.
 * Uses Upstash HTTP pipelining to keep queue enqueue/drain atomic and low-latency.
 */
export class UpstashRedisStateStore implements StateStore {
  private readonly normalizedBaseUrl: string;

  constructor(
    baseUrl: string,
    private readonly token: string,
  ) {
    this.normalizedBaseUrl = baseUrl.replace(/\/+$/, '');
  }

  private async exec<R = unknown>(command: (string | number)[]): Promise<R> {
    const res = await fetch(this.normalizedBaseUrl, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${this.token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(command),
      signal: AbortSignal.timeout(4_000),
    });

    if (!res.ok) {
      const bodyPreview = await res.text().catch(() => '');
      throw new Error(
        `Upstash Redis HTTP ${res.status}${bodyPreview ? `: ${bodyPreview.slice(0, 120)}` : ''}`,
      );
    }

    const payload = (await res.json()) as { result?: R; error?: string };
    if (payload.error) {
      throw new Error(`Upstash Redis command error: ${payload.error}`);
    }
    return payload.result as R;
  }

  private async pipeline(commands: (string | number)[][]): Promise<unknown[]> {
    const res = await fetch(`${this.normalizedBaseUrl}/pipeline`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${this.token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(commands),
      signal: AbortSignal.timeout(4_000),
    });

    if (!res.ok) {
      const bodyPreview = await res.text().catch(() => '');
      throw new Error(
        `Upstash Redis HTTP ${res.status}${bodyPreview ? `: ${bodyPreview.slice(0, 120)}` : ''}`,
      );
    }

    const payloads = (await res.json()) as Array<{ result?: unknown; error?: string }>;
    for (const p of payloads) {
      if (p.error) {
        throw new Error(`Upstash Redis pipeline error: ${p.error}`);
      }
    }
    return payloads.map((p) => p.result);
  }

  async get<T>(key: string): Promise<T | null> {
    const raw = await this.exec<string | null>(['GET', key]);
    if (!raw) return null;
    return JSON.parse(raw) as T;
  }

  async mget<T>(keys: string[]): Promise<(T | null)[]> {
    if (keys.length === 0) return [];
    const raws = await this.exec<(string | null)[]>(['MGET', ...keys]);
    return (raws ?? []).map((raw) => (raw ? (JSON.parse(raw) as T) : null));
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
    const cmds: (string | number)[][] = [
      ['LPUSH', key, JSON.stringify(item)],
      ['LTRIM', key, 0, Math.max(0, maxLength - 1)],
    ];
    if (ttlSeconds > 0) {
      cmds.push(['EXPIRE', key, Math.ceil(ttlSeconds)]);
    }
    await this.pipeline(cmds);
  }

  async getList<T>(key: string): Promise<T[]> {
    const rawItems = await this.exec<string[]>(['LRANGE', key, 0, -1]);
    return (rawItems ?? []).map((item) => JSON.parse(item) as T);
  }

  async appendToQueue<T>(key: string, item: T, ttlSeconds = 120): Promise<void> {
    const cmds: (string | number)[][] = [['RPUSH', key, JSON.stringify(item)]];
    if (ttlSeconds > 0) {
      cmds.push(['EXPIRE', key, Math.ceil(ttlSeconds)]);
    }
    await this.pipeline(cmds);
  }

  async drainQueue<T>(key: string): Promise<T[]> {
    const [rawItems] = await this.pipeline([
      ['LRANGE', key, 0, -1],
      ['DEL', key],
    ]);
    const list = (rawItems as string[] | null | undefined) ?? [];
    return list.map((item) => JSON.parse(item) as T);
  }
}

/**
 * Wraps Upstash Redis with an automatic in-memory fallback so transient Redis errors
 * or misconfigured Redis credentials degrade gracefully instead of crashing with HTTP 500.
 */
export class ResilientStateStore implements StateStore {
  private lastErrorMessage: string | undefined;
  private lastLoggedAt = 0;

  constructor(
    private readonly primary: StateStore,
    private readonly fallback: StateStore = new MemoryStateStore(),
  ) {}

  getDiagnostics(): PersistenceDiagnostics {
    if (this.lastErrorMessage) {
      return {
        mode: 'upstash-redis-degraded',
        lastError: this.lastErrorMessage,
      };
    }
    return { mode: 'upstash-redis' };
  }

  private async withFallback<T>(
    primaryOp: () => Promise<T>,
    fallbackOp: () => Promise<T>,
  ): Promise<T> {
    try {
      const value = await primaryOp();
      this.lastErrorMessage = undefined;
      return value;
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Unknown Redis backend error';
      this.lastErrorMessage = message;
      const now = Date.now();
      if (now - this.lastLoggedAt > 30_000) {
        this.lastLoggedAt = now;
        console.error('[txtpad-store] Primary store failed, falling back to memory:', message);
      }
      return fallbackOp();
    }
  }

  get<T>(key: string): Promise<T | null> {
    return this.withFallback(
      () => this.primary.get<T>(key),
      () => this.fallback.get<T>(key),
    );
  }

  mget<T>(keys: string[]): Promise<(T | null)[]> {
    return this.withFallback(
      () => this.primary.mget<T>(keys),
      () => this.fallback.mget<T>(keys),
    );
  }

  set<T>(key: string, value: T, ttlSeconds?: number): Promise<void> {
    return this.withFallback(
      () => this.primary.set(key, value, ttlSeconds),
      () => this.fallback.set(key, value, ttlSeconds),
    );
  }

  delete(key: string): Promise<void> {
    return this.withFallback(
      () => this.primary.delete(key),
      () => this.fallback.delete(key),
    );
  }

  setIfAbsent<T>(key: string, value: T, ttlSeconds?: number): Promise<boolean> {
    return this.withFallback(
      () => this.primary.setIfAbsent(key, value, ttlSeconds),
      () => this.fallback.setIfAbsent(key, value, ttlSeconds),
    );
  }

  increment(key: string, ttlSeconds: number): Promise<number> {
    return this.withFallback(
      () => this.primary.increment(key, ttlSeconds),
      () => this.fallback.increment(key, ttlSeconds),
    );
  }

  pushToList<T>(
    key: string,
    item: T,
    maxLength?: number,
    ttlSeconds?: number,
  ): Promise<void> {
    return this.withFallback(
      () => this.primary.pushToList(key, item, maxLength, ttlSeconds),
      () => this.fallback.pushToList(key, item, maxLength, ttlSeconds),
    );
  }

  getList<T>(key: string): Promise<T[]> {
    return this.withFallback(
      () => this.primary.getList<T>(key),
      () => this.fallback.getList<T>(key),
    );
  }

  appendToQueue<T>(key: string, item: T, ttlSeconds?: number): Promise<void> {
    return this.withFallback(
      () => this.primary.appendToQueue(key, item, ttlSeconds),
      () => this.fallback.appendToQueue(key, item, ttlSeconds),
    );
  }

  drainQueue<T>(key: string): Promise<T[]> {
    return this.withFallback(
      () => this.primary.drainQueue<T>(key),
      () => this.fallback.drainQueue<T>(key),
    );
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
      ? new ResilientStateStore(
          new UpstashRedisStateStore(
            config.upstashRedisRestUrl,
            config.upstashRedisRestToken,
          ),
        )
      : new MemoryStateStore();

  globalObj[GLOBAL_STORE_KEY] = store;
  return store;
}

export function getPersistenceDiagnostics(): PersistenceDiagnostics {
  const config = getConfig();
  const store = getStateStore();
  if (store instanceof ResilientStateStore) {
    return store.getDiagnostics();
  }
  if (config.upstashConfigWarning) {
    return {
      mode: 'upstash-redis-degraded',
      lastError: config.upstashConfigWarning,
    };
  }
  return { mode: 'in-memory-ephemeral' };
}

export function setStateStoreForTests(store: StateStore): void {
  const globalObj = globalThis as Record<string, unknown>;
  globalObj[GLOBAL_STORE_KEY] = store;
}
