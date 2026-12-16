import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  parseMcpResponseBody,
  performOAuthFlow,
  SimulatedAndroidClient,
  startTestServer,
  type TestHarness,
} from './helpers.js';

describe('Remote Bridge Security, Isolation, Reliability, and Locked Doc Protection', () => {
  let harness: TestHarness;

  beforeEach(async () => {
    harness = await startTestServer();
  });

  afterEach(async () => {
    await harness.close();
  });

  async function callTool(
    baseUrl: string,
    accessToken: string,
    name: string,
    args: Record<string, unknown>,
  ) {
    const res = await fetch(`${baseUrl}/mcp`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'Content-Type': 'application/json',
        Accept: 'application/json, text/event-stream',
      },
      body: JSON.stringify({
        jsonrpc: '2.0',
        id: 1,
        method: 'tools/call',
        params: { name, arguments: args },
      }),
    });
    const json = await parseMcpResponseBody(res);
    return json.result as {
      isError?: boolean;
      content: Array<{ type: string; text: string }>;
    };
  }

  it('refuses remote access to locked/encrypted TxtPad documents', async () => {
    const oauth = await performOAuthFlow({
      baseUrl: harness.baseUrl,
      userId: 'user-locked',
    });
    const android = new SimulatedAndroidClient(harness.baseUrl, 'user-locked', 'dev-lock', [
      {
        id: 'locked_note',
        name: 'pin_protected.txt',
        extension: 'txt',
        folder: 'Private',
        tags: [],
        content: 'SECRET_PIN_CONTENT',
        updatedAt: new Date().toISOString(),
        sizeBytes: 18,
        isFavorite: false,
        isLocked: true,
      },
    ]);
    await android.pair();
    android.startPolling();

    try {
      const readRes = await callTool(harness.baseUrl, oauth.accessToken, 'read_document', {
        documentId: 'locked_note',
      });
      expect(readRes.isError).toBe(true);
      expect(readRes.content[0]?.text).toContain('DOCUMENT_LOCKED');

      const updateRes = await callTool(harness.baseUrl, oauth.accessToken, 'update_document', {
        documentId: 'locked_note',
        content: 'tamper attempt',
      });
      expect(updateRes.isError).toBe(true);
      expect(updateRes.content[0]?.text).toContain('DOCUMENT_LOCKED');

      // Ensure local locked content remained untouched
      expect(android.docs.get('locked_note')?.content).toBe('SECRET_PIN_CONTENT');
    } finally {
      await android.stopPolling();
    }
  });

  it('fails immediately with DEVICE_OFFLINE instead of hanging when Android is offline', async () => {
    const oauth = await performOAuthFlow({
      baseUrl: harness.baseUrl,
      userId: 'user-offline',
    });
    const android = new SimulatedAndroidClient(harness.baseUrl, 'user-offline', 'dev-off');
    await android.pair();

    // Mark device offline right away (simulates stale heartbeat / dead connection)
    await harness.bridge.markDeviceOffline('user-offline', 'dev-off');

    const start = Date.now();
    const res = await callTool(harness.baseUrl, oauth.accessToken, 'list_documents', {});
    const elapsed = Date.now() - start;

    expect(res.isError).toBe(true);
    expect(res.content[0]?.text).toContain('DEVICE_OFFLINE');
    expect(elapsed).toBeLessThan(1000);
  });

  it('enforces cross-user isolation between User A and User B devices and commands', async () => {
    const oauthA = await performOAuthFlow({
      baseUrl: harness.baseUrl,
      userId: 'user-alpha',
    });

    const androidA = new SimulatedAndroidClient(harness.baseUrl, 'user-alpha', 'dev-a', [
      {
        id: 'alpha_doc',
        name: 'alpha.txt',
        extension: 'txt',
        folder: null,
        tags: [],
        content: 'Alpha secret',
        updatedAt: new Date().toISOString(),
        sizeBytes: 12,
        isFavorite: false,
        isLocked: false,
      },
    ]);
    const androidB = new SimulatedAndroidClient(harness.baseUrl, 'user-beta', 'dev-b', []);
    await androidA.pair();
    await androidB.pair();

    // User B does NOT start polling; dispatch for User A queues a command for dev-a.
    // Verify User B cannot poll User A's command nor submit a spoofed response for it.
    const cmdPromise = harness.bridge.dispatchCommand({
      userId: 'user-alpha',
      action: 'list_documents',
      payload: {},
      timeoutMs: 800,
    });

    const pollB = await fetch(`${harness.baseUrl}/api/bridge/commands?waitMs=0`, {
      headers: { 'X-TxtPad-Device-Token': androidB.deviceToken },
    });
    const pollBJson = (await pollB.json()) as { commands: unknown[] };
    expect(pollBJson.commands).toHaveLength(0);

    // Peek User A's queued requestId
    const pollA = await fetch(`${harness.baseUrl}/api/bridge/commands?waitMs=0`, {
      headers: { 'X-TxtPad-Device-Token': androidA.deviceToken },
    });
    const pollAJson = (await pollA.json()) as {
      commands: Array<{ requestId: string }>;
    };
    expect(pollAJson.commands).toHaveLength(1);
    const reqId = pollAJson.commands[0]!.requestId;

    // User B attempts to hijack User A's requestId
    const spoofRes = await fetch(`${harness.baseUrl}/api/bridge/responses`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-TxtPad-Device-Token': androidB.deviceToken,
      },
      body: JSON.stringify({
        requestId: reqId,
        ok: true,
        data: { documents: [] },
      }),
    });
    expect(spoofRes.status).toBe(403);

    // User A submits legitimate response
    const realRes = await fetch(`${harness.baseUrl}/api/bridge/responses`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-TxtPad-Device-Token': androidA.deviceToken,
      },
      body: JSON.stringify({
        requestId: reqId,
        ok: true,
        data: { documents: [{ id: 'alpha_doc', name: 'alpha.txt', updatedAt: '2026-12-10T00:00:00Z', sizeBytes: 12 }] },
      }),
    });
    expect(realRes.status).toBe(200);

    // Duplicate response for same requestId is rejected (replay protection)
    const dupRes = await fetch(`${harness.baseUrl}/api/bridge/responses`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-TxtPad-Device-Token': androidA.deviceToken,
      },
      body: JSON.stringify({
        requestId: reqId,
        ok: true,
        data: { documents: [] },
      }),
    });
    expect(dupRes.status).toBe(409);

    const dispatched = await cmdPromise;
    expect(dispatched.requestId).toBe(reqId);
    expect(oauthA.accessToken).toBeTruthy();
  });

  it('handles request timeouts cleanly and performs bounded retry on transient error', async () => {
    const android = new SimulatedAndroidClient(harness.baseUrl, 'user-retry', 'dev-retry');
    await android.pair();

    // 1. Timeout test when device never answers
    await expect(
      harness.bridge.dispatchCommand({
        userId: 'user-retry',
        action: 'list_documents',
        payload: {},
        timeoutMs: 120,
      }),
    ).rejects.toMatchObject({ code: 'BRIDGE_TIMEOUT' });

    // 2. Bounded retry test: fail 1st attempt with retryable error, succeed on 2nd attempt
    let attemptCount = 0;
    const poller = (async () => {
      for (let i = 0; i < 10; i++) {
        const res = await fetch(`${harness.baseUrl}/api/bridge/commands?waitMs=200`, {
          headers: { 'X-TxtPad-Device-Token': android.deviceToken },
        });
        const json = (await res.json()) as {
          commands: Array<{ requestId: string }>;
        };
        for (const cmd of json.commands) {
          attemptCount += 1;
          await fetch(`${harness.baseUrl}/api/bridge/responses`, {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'X-TxtPad-Device-Token': android.deviceToken,
            },
            body: JSON.stringify(
              attemptCount === 1
                ? {
                    requestId: cmd.requestId,
                    ok: false,
                    error: {
                      code: 'BRIDGE_DISCONNECTED',
                      message: 'Transient socket drop',
                      retryable: true,
                    },
                  }
                : {
                    requestId: cmd.requestId,
                    ok: true,
                    data: { documents: [], totalCount: 0 },
                  },
            ),
          });
          if (attemptCount >= 2) return;
        }
      }
    })();

    const result = await harness.bridge.dispatchCommand<{ totalCount: number }>({
      userId: 'user-retry',
      action: 'list_documents',
      payload: {},
      timeoutMs: 1500,
    });
    await poller;

    expect(attemptCount).toBe(2);
    expect(result.data.totalCount).toBe(0);
  });

  it('rejects replayed X-Request-Nonce headers on response submission', async () => {
    const android = new SimulatedAndroidClient(harness.baseUrl, 'user-nonce', 'dev-nonce');
    await android.pair();

    const dispatchPromise = harness.bridge.dispatchCommand({
      userId: 'user-nonce',
      action: 'list_documents',
      payload: {},
      timeoutMs: 1000,
    });

    const poll = await fetch(`${harness.baseUrl}/api/bridge/commands?waitMs=100`, {
      headers: { 'X-TxtPad-Device-Token': android.deviceToken },
    });
    const { commands } = (await poll.json()) as { commands: Array<{ requestId: string }> };
    const reqId = commands[0]!.requestId;

    const first = await fetch(`${harness.baseUrl}/api/bridge/responses`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-TxtPad-Device-Token': android.deviceToken,
        'X-Request-Nonce': 'nonce_unique_value_12345',
      },
      body: JSON.stringify({ requestId: reqId, ok: true, data: { documents: [] } }),
    });
    expect(first.status).toBe(200);

    const replayNonce = await fetch(`${harness.baseUrl}/api/bridge/responses`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-TxtPad-Device-Token': android.deviceToken,
        'X-Request-Nonce': 'nonce_unique_value_12345',
      },
      body: JSON.stringify({ requestId: reqId, ok: true, data: { documents: [] } }),
    });
    expect(replayNonce.status).toBe(409);

    await dispatchPromise;
  });
});
