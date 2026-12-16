import { afterEach, describe, expect, it } from 'vitest';
import { GET, POST } from '../api/index.js';
import {
  MemoryStateStore,
  ResilientStateStore,
  type StateStore,
  setStateStoreForTests,
} from '../src/utils/store.js';

describe('Vercel Single-Function Entrypoint (api/index.ts)', () => {
  afterEach(() => {
    setStateStoreForTests(new MemoryStateStore());
  });

  it('routes rewritten multi-segment bridge, oauth, well-known, and mcp paths correctly', async () => {
    const healthRes = await GET(
      new Request('https://txtpad-rose.vercel.app/api/index?__txtpad_path=/health'),
    );
    expect(healthRes.status).toBe(200);
    const healthJson = (await healthRes.json()) as { status: string };
    expect(healthJson.status).toBe('ok');

    const wellKnownRes = await GET(
      new Request(
        'https://txtpad-rose.vercel.app/api/index?__txtpad_path=/.well-known/oauth-authorization-server',
      ),
    );
    expect(wellKnownRes.status).toBe(200);
    const wellKnownJson = (await wellKnownRes.json()) as { authorization_endpoint: string };
    expect(wellKnownJson.authorization_endpoint).toBe(
      'https://txtpad-rose.vercel.app/oauth/authorize',
    );

    const pairRes = await POST(
      new Request('https://txtpad-rose.vercel.app/api/index?__txtpad_path=/api/bridge/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          userId: 'txtpad-Tuan',
          deviceId: 'txtpad-i2405-4e8dab55',
          deviceName: 'Vivo i2405',
          appVersion: '1.0.0',
        }),
      }),
    );
    expect(pairRes.status).toBe(201);
    const pairJson = (await pairRes.json()) as { deviceToken: string; device: { userId: string } };
    expect(pairJson.deviceToken).toMatch(/^tp_dev_/);
    expect(pairJson.device.userId).toBe('txtpad-Tuan');

    const commandsRes = await GET(
      new Request(
        'https://txtpad-rose.vercel.app/api/index?waitMs=0&appVersion=1.0.0&__txtpad_path=/api/bridge/commands',
        {
          headers: { 'X-TxtPad-Device-Token': pairJson.deviceToken },
        },
      ),
    );
    expect(commandsRes.status).toBe(200);
    const commandsJson = (await commandsRes.json()) as { commands: unknown[] };
    expect(commandsJson.commands).toEqual([]);

    const mcpRes = await POST(
      new Request('https://txtpad-rose.vercel.app/api/index?__txtpad_path=/mcp', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'initialize' }),
      }),
    );
    expect(mcpRes.status).toBe(401);
  });

  it('degrades gracefully without HTTP 500 if primary Redis backend throws errors', async () => {
    const brokenRedisStore: StateStore = {
      async get() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async mget() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async set() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async delete() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async setIfAbsent() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async increment() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async pushToList() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async getList() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async appendToQueue() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
      async drainQueue() {
        throw new Error('Upstash Redis HTTP 401: Unauthorized');
      },
    };
    setStateStoreForTests(new ResilientStateStore(brokenRedisStore, new MemoryStateStore()));

    const pairRes = await POST(
      new Request('https://txtpad-rose.vercel.app/api/index?__txtpad_path=/api/bridge/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          userId: 'txtpad-default-user',
          deviceId: 'txtpad-i2405-4e8dab55',
          deviceName: 'Vivo i2405',
          appVersion: '1.0.0',
        }),
      }),
    );
    expect(pairRes.status).toBe(201);

    const authRes = await GET(
      new Request(
        'https://txtpad-rose.vercel.app/api/index?client_id=bad&__txtpad_path=/oauth/authorize',
      ),
    );
    expect(authRes.status).toBe(400);

    const healthRes = await GET(
      new Request(
        'https://txtpad-rose.vercel.app/api/index?checkRedis=1&__txtpad_path=/health',
      ),
    );
    expect(healthRes.status).toBe(200);
    const healthJson = (await healthRes.json()) as {
      persistence: string;
      redisWarning?: string;
    };
    expect(healthJson.persistence).toBe('upstash-redis-degraded');
    expect(healthJson.redisWarning).toContain('401');
  });

  it('handles rediss:// or malformed UPSTASH_REDIS_REST_URL without crashing with 500', async () => {
    const prevUrl = process.env.UPSTASH_REDIS_REST_URL;
    const prevToken = process.env.UPSTASH_REDIS_REST_TOKEN;
    const globalObj = globalThis as Record<string, unknown>;
    const prevGlobal = globalObj['__txtpad_mcp_state_store__'];

    try {
      delete globalObj['__txtpad_mcp_state_store__'];
      process.env.UPSTASH_REDIS_REST_URL = '"rediss://bad-redis.upstash.io:6379"';
      process.env.UPSTASH_REDIS_REST_TOKEN = '"some-token"';

      const pairRes = await POST(
        new Request('https://txtpad-rose.vercel.app/api/index?__txtpad_path=/api/bridge/pair', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            userId: 'txtpad-default-user',
            deviceId: 'txtpad-i2405-4e8dab55',
            deviceName: 'Vivo i2405',
          }),
        }),
      );
      expect(pairRes.status).toBe(201);

      const healthRes = await GET(
        new Request(
          'https://txtpad-rose.vercel.app/api/index?checkRedis=1&__txtpad_path=/health',
        ),
      );
      expect(healthRes.status).toBe(200);
      const healthJson = (await healthRes.json()) as {
        persistence: string;
        redisWarning?: string;
      };
      expect(healthJson.persistence).toBe('upstash-redis-degraded');
      expect(healthJson.redisWarning).toContain('rediss:');
    } finally {
      if (prevUrl === undefined) delete process.env.UPSTASH_REDIS_REST_URL;
      else process.env.UPSTASH_REDIS_REST_URL = prevUrl;
      if (prevToken === undefined) delete process.env.UPSTASH_REDIS_REST_TOKEN;
      else process.env.UPSTASH_REDIS_REST_TOKEN = prevToken;
      globalObj['__txtpad_mcp_state_store__'] = prevGlobal;
    }
  });
});
