import { describe, expect, it } from 'vitest';
import { GET, POST } from '../api/index.js';

describe('Vercel Single-Function Entrypoint (api/index.ts)', () => {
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
});
