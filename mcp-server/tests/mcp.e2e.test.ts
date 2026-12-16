import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  parseMcpResponseBody,
  performOAuthFlow,
  SimulatedAndroidClient,
  startTestServer,
  type TestHarness,
} from './helpers.js';

describe('MCP Streamable HTTP Endpoint & All 7 TxtPad Tools E2E', () => {
  let harness: TestHarness;
  let androidClient: SimulatedAndroidClient;
  let accessToken: string;

  beforeEach(async () => {
    harness = await startTestServer();
    const oauth = await performOAuthFlow({
      baseUrl: harness.baseUrl,
      userId: 'user-e2e',
    });
    accessToken = oauth.accessToken;

    androidClient = new SimulatedAndroidClient(harness.baseUrl, 'user-e2e', 'pixel-9-main', [
      {
        id: 'doc_1',
        name: 'meeting_notes.txt',
        extension: 'txt',
        folder: 'Work',
        tags: ['work', 'sprint'],
        content: 'Quarterly planning kickoff on Monday.',
        updatedAt: '2026-12-10T10:00:00.000Z',
        sizeBytes: 39,
        isFavorite: true,
        isLocked: false,
      },
      {
        id: 'doc_secret',
        name: 'private_keys.txt',
        extension: 'txt',
        folder: 'Vault',
        tags: ['private'],
        content: 'TOP_SECRET_LOCAL_ONLY_CONTENT',
        updatedAt: '2026-12-10T11:00:00.000Z',
        sizeBytes: 29,
        isFavorite: false,
        isLocked: true,
      },
    ]);
    await androidClient.pair();
    androidClient.startPolling();
  });

  afterEach(async () => {
    await androidClient.stopPolling();
    await harness.close();
  });

  async function callMcp(
    body: Record<string, unknown>,
    sessionId?: string,
  ): Promise<{ res: Response; json: Record<string, unknown> }> {
    const headers: Record<string, string> = {
      Authorization: `Bearer ${accessToken}`,
      'Content-Type': 'application/json',
      Accept: 'application/json, text/event-stream',
    };
    if (sessionId) {
      headers['Mcp-Session-Id'] = sessionId;
    }

    const res = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'POST',
      headers,
      body: JSON.stringify(body),
    });
    const json = await parseMcpResponseBody(res);
    return { res, json };
  }

  it('completes initialize -> tools/list -> all 7 tools -> DELETE session termination', async () => {
    // 1. Initialize
    const init = await callMcp({
      jsonrpc: '2.0',
      id: 1,
      method: 'initialize',
      params: {
        protocolVersion: '2025-03-26',
        capabilities: {},
        clientInfo: { name: 'vitest-mcp-client', version: '1.0.0' },
      },
    });
    expect(init.res.status).toBe(200);
    const sessionId = init.res.headers.get('mcp-session-id');
    expect(sessionId).toBeTruthy();
    expect((init.json.result as { serverInfo: { name: string } }).serverInfo.name).toBe(
      'txtpad-mcp-server',
    );

    // 2. tools/list
    const listTools = await callMcp(
      {
        jsonrpc: '2.0',
        id: 2,
        method: 'tools/list',
        params: {},
      },
      sessionId ?? undefined,
    );
    expect(listTools.res.status).toBe(200);
    const toolNames = (
      (listTools.json.result as { tools: Array<{ name: string }> }).tools ?? []
    ).map((t) => t.name);
    expect(toolNames).toEqual(
      expect.arrayContaining([
        'list_documents',
        'search_documents',
        'read_document',
        'create_document',
        'update_document',
        'append_document',
        'rename_document',
      ]),
    );
    expect(toolNames).toHaveLength(7);

    // 3. list_documents (never exposes document body content)
    const listDocs = await callMcp(
      {
        jsonrpc: '2.0',
        id: 3,
        method: 'tools/call',
        params: { name: 'list_documents', arguments: {} },
      },
      sessionId ?? undefined,
    );
    const listResult = listDocs.json.result as {
      isError?: boolean;
      structuredContent: { documents: Array<Record<string, unknown>> };
    };
    expect(listResult.isError).not.toBe(true);
    expect(listResult.structuredContent.documents).toHaveLength(2);
    expect(listResult.structuredContent.documents[0]).not.toHaveProperty('content');

    // 4. search_documents
    const searchDocs = await callMcp(
      {
        jsonrpc: '2.0',
        id: 4,
        method: 'tools/call',
        params: {
          name: 'search_documents',
          arguments: { query: 'planning', searchContent: true },
        },
      },
      sessionId ?? undefined,
    );
    const searchResult = searchDocs.json.result as {
      structuredContent: { matches: Array<{ id: string; snippet: string }> };
    };
    expect(searchResult.structuredContent.matches).toHaveLength(1);
    expect(searchResult.structuredContent.matches[0]?.id).toBe('doc_1');

    // 5. read_document
    const readDoc = await callMcp(
      {
        jsonrpc: '2.0',
        id: 5,
        method: 'tools/call',
        params: { name: 'read_document', arguments: { documentId: 'doc_1' } },
      },
      sessionId ?? undefined,
    );
    const readResult = readDoc.json.result as {
      structuredContent: { document: { content: string } };
    };
    expect(readResult.structuredContent.document.content).toBe(
      'Quarterly planning kickoff on Monday.',
    );

    // 6. create_document
    const createDoc = await callMcp(
      {
        jsonrpc: '2.0',
        id: 6,
        method: 'tools/call',
        params: {
          name: 'create_document',
          arguments: {
            name: 'grocery_list',
            content: 'Apples\nBread',
            folder: 'Personal',
            tags: ['home'],
          },
        },
      },
      sessionId ?? undefined,
    );
    const createdId = (
      createDoc.json.result as { structuredContent: { document: { id: string; name: string } } }
    ).structuredContent.document.id;
    expect(androidClient.docs.get(createdId)?.name).toBe('grocery_list.txt');

    // 7. append_document
    await callMcp(
      {
        jsonrpc: '2.0',
        id: 7,
        method: 'tools/call',
        params: {
          name: 'append_document',
          arguments: { documentId: createdId, content: 'Coffee', separator: '\n' },
        },
      },
      sessionId ?? undefined,
    );
    expect(androidClient.docs.get(createdId)?.content).toBe('Apples\nBread\nCoffee');

    // 8. update_document
    await callMcp(
      {
        jsonrpc: '2.0',
        id: 8,
        method: 'tools/call',
        params: {
          name: 'update_document',
          arguments: { documentId: createdId, content: 'Updated list only' },
        },
      },
      sessionId ?? undefined,
    );
    expect(androidClient.docs.get(createdId)?.content).toBe('Updated list only');

    // 9. rename_document
    await callMcp(
      {
        jsonrpc: '2.0',
        id: 9,
        method: 'tools/call',
        params: {
          name: 'rename_document',
          arguments: { documentId: createdId, newName: 'weekend_errands.txt' },
        },
      },
      sessionId ?? undefined,
    );
    expect(androidClient.docs.get(createdId)?.name).toBe('weekend_errands.txt');

    // 10. DELETE session & confirm terminated session returns 404
    const delRes = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'DELETE',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'Mcp-Session-Id': sessionId!,
      },
    });
    expect(delRes.status).toBe(200);

    const afterDelete = await callMcp(
      { jsonrpc: '2.0', id: 10, method: 'tools/list', params: {} },
      sessionId!,
    );
    expect(afterDelete.res.status).toBe(404);
  });

  it('returns JSON-RPC parse error for malformed JSON and validation errors for invalid tool params', async () => {
    const badJsonRes = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'Content-Type': 'application/json',
      },
      body: '{invalid-json',
    });
    expect(badJsonRes.status).toBe(400);
    const badJson = (await badJsonRes.json()) as { error: { code: number } };
    expect(badJson.error.code).toBe(-32700);

    const invalidArgs = await callMcp({
      jsonrpc: '2.0',
      id: 11,
      method: 'tools/call',
      params: {
        name: 'rename_document',
        arguments: { documentId: 'doc_1', newName: '../evil.txt' },
      },
    });
    expect(
      (invalidArgs.json.error ?? (invalidArgs.json.result as { isError?: boolean })) !==
        undefined,
    ).toBe(true);
    if (invalidArgs.json.result) {
      expect((invalidArgs.json.result as { isError?: boolean }).isError).toBe(true);
    }
  });
});
