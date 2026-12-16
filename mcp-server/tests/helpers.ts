import { createHash, randomBytes } from 'node:crypto';
import type { Server } from 'node:http';
import { createNodeHttpServer } from '../src/server/nodeAdapter.js';
import { RemoteBridgeService, setRemoteBridgeForTests } from '../src/bridge/commandBus.js';
import { MemoryStateStore, setStateStoreForTests } from '../src/utils/store.js';

export interface LocalDoc {
  id: string;
  name: string;
  extension: string;
  folder: string | null;
  tags: string[];
  content: string;
  updatedAt: string;
  sizeBytes: number;
  isFavorite: boolean;
  isLocked: boolean;
}

export interface TestHarness {
  baseUrl: string;
  server: Server;
  store: MemoryStateStore;
  bridge: RemoteBridgeService;
  close: () => Promise<void>;
}

export async function startTestServer(): Promise<TestHarness> {
  const store = new MemoryStateStore();
  setStateStoreForTests(store);
  const bridge = new RemoteBridgeService();
  setRemoteBridgeForTests(bridge);

  const server = createNodeHttpServer();
  await new Promise<void>((resolve) => {
    server.listen(0, '127.0.0.1', () => resolve());
  });

  const addr = server.address();
  if (!addr || typeof addr === 'string') {
    throw new Error('Failed to bind ephemeral port');
  }
  const baseUrl = `http://127.0.0.1:${addr.port}`;

  return {
    baseUrl,
    server,
    store,
    bridge,
    close: async () => {
      await new Promise<void>((resolve, reject) => {
        server.close((err) => (err ? reject(err) : resolve()));
      });
    },
  };
}

export function generatePkcePair(): { verifier: string; challenge: string } {
  const verifier = randomBytes(48).toString('base64url');
  const challenge = createHash('sha256').update(verifier, 'utf8').digest('base64url');
  return { verifier, challenge };
}

export async function performOAuthFlow(params: {
  baseUrl: string;
  userId: string;
  scope?: string;
  redirectUri?: string;
}): Promise<{
  clientId: string;
  accessToken: string;
  refreshToken: string;
}> {
  const redirectUri = params.redirectUri ?? 'https://chatgpt.com/connector_platform_oauth_redirect';
  const scope = params.scope ?? 'txtpad:read txtpad:write';

  const regRes = await fetch(`${params.baseUrl}/oauth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      client_name: 'ChatGPT Test Client',
      redirect_uris: [redirectUri],
      token_endpoint_auth_method: 'none',
      scope,
    }),
  });
  if (regRes.status !== 201) {
    throw new Error(`DCR failed: ${regRes.status} ${await regRes.text()}`);
  }
  const regJson = (await regRes.json()) as { client_id: string };
  const clientId = regJson.client_id;

  const { verifier, challenge } = generatePkcePair();
  const authRes = await fetch(`${params.baseUrl}/oauth/authorize`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'application/json',
    },
    body: JSON.stringify({
      client_id: clientId,
      redirect_uri: redirectUri,
      state: 'test_state_123',
      scope,
      code_challenge: challenge,
      code_challenge_method: 'S256',
      user_id: params.userId,
      decision: 'approve',
    }),
  });
  if (!authRes.ok) {
    throw new Error(`Authorize failed: ${authRes.status} ${await authRes.text()}`);
  }
  const authJson = (await authRes.json()) as { code: string };

  const tokenRes = await fetch(`${params.baseUrl}/oauth/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code',
      code: authJson.code,
      redirect_uri: redirectUri,
      client_id: clientId,
      code_verifier: verifier,
    }).toString(),
  });
  if (!tokenRes.ok) {
    throw new Error(`Token exchange failed: ${tokenRes.status} ${await tokenRes.text()}`);
  }
  const tokenJson = (await tokenRes.json()) as {
    access_token: string;
    refresh_token: string;
  };

  return {
    clientId,
    accessToken: tokenJson.access_token,
    refreshToken: tokenJson.refresh_token,
  };
}

/**
 * Simulates an Android TxtPad device communicating exclusively via outbound HTTPS polling.
 */
export class SimulatedAndroidClient {
  public deviceToken = '';
  public docs = new Map<string, LocalDoc>();
  private running = false;
  private loopPromise: Promise<void> | null = null;

  constructor(
    private readonly baseUrl: string,
    public readonly userId: string,
    public readonly deviceId: string,
    initialDocs: LocalDoc[] = [],
  ) {
    for (const d of initialDocs) {
      this.docs.set(d.id, { ...d });
    }
  }

  async pair(): Promise<void> {
    const res = await fetch(`${this.baseUrl}/api/bridge/pair`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        userId: this.userId,
        deviceId: this.deviceId,
        deviceName: 'Pixel 9 TxtPad',
        appVersion: '1.0.0',
      }),
    });
    if (!res.ok) {
      throw new Error(`Pair failed: ${res.status}`);
    }
    const json = (await res.json()) as { deviceToken: string };
    this.deviceToken = json.deviceToken;
  }

  startPolling(): void {
    if (this.running) return;
    this.running = true;
    this.loopPromise = this.pollLoop();
  }

  async stopPolling(): Promise<void> {
    this.running = false;
    if (this.loopPromise) {
      await this.loopPromise;
      this.loopPromise = null;
    }
  }

  private async pollLoop(): Promise<void> {
    while (this.running) {
      try {
        const res = await fetch(
          `${this.baseUrl}/api/bridge/commands?waitMs=250&appVersion=1.0.0`,
          {
            headers: {
              'X-TxtPad-Device-Token': this.deviceToken,
            },
          },
        );
        if (!res.ok) {
          await new Promise((r) => setTimeout(r, 30));
          continue;
        }
        const json = (await res.json()) as {
          commands: Array<{
            requestId: string;
            action: string;
            payload: Record<string, unknown>;
          }>;
        };

        for (const cmd of json.commands) {
          const reply = this.executeLocalCommand(cmd.requestId, cmd.action, cmd.payload);
          await fetch(`${this.baseUrl}/api/bridge/responses`, {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'X-TxtPad-Device-Token': this.deviceToken,
            },
            body: JSON.stringify(reply),
          });
        }
      } catch {
        await new Promise((r) => setTimeout(r, 30));
      }
    }
  }

  private toSummary(doc: LocalDoc) {
    return {
      id: doc.id,
      name: doc.name,
      extension: doc.extension,
      folder: doc.folder,
      tags: doc.tags,
      updatedAt: doc.updatedAt,
      sizeBytes: doc.sizeBytes,
      isFavorite: doc.isFavorite,
      isLocked: doc.isLocked,
    };
  }

  private executeLocalCommand(
    requestId: string,
    action: string,
    payload: Record<string, unknown>,
  ) {
    const all = Array.from(this.docs.values());

    switch (action) {
      case 'list_documents': {
        const folder = typeof payload.folder === 'string' ? payload.folder : undefined;
        const tag = typeof payload.tag === 'string' ? payload.tag : undefined;
        const favoritesOnly = payload.favoritesOnly === true;
        const includeLocked = payload.includeLocked !== false;
        const limit = typeof payload.limit === 'number' ? payload.limit : 50;

        const filtered = all
          .filter((d) => (!folder || d.folder === folder))
          .filter((d) => (!tag || d.tags.includes(tag)))
          .filter((d) => (!favoritesOnly || d.isFavorite))
          .filter((d) => (includeLocked || !d.isLocked))
          .slice(0, limit)
          .map((d) => this.toSummary(d));

        return {
          requestId,
          ok: true,
          data: {
            documents: filtered,
            nextCursor: null,
            totalCount: filtered.length,
          },
        };
      }

      case 'search_documents': {
        const query = String(payload.query ?? '').toLowerCase();
        const searchContent = payload.searchContent !== false;
        const includeSnippet = payload.includeSnippet !== false;
        const matches = all
          .map((d) => {
            const nameMatch = d.name.toLowerCase().includes(query);
            const contentMatch =
              searchContent && !d.isLocked && d.content.toLowerCase().includes(query);
            if (!nameMatch && !contentMatch) return null;
            return {
              ...this.toSummary(d),
              matchedIn:
                nameMatch && contentMatch ? 'both' : nameMatch ? 'name' : 'content',
              snippet:
                includeSnippet && contentMatch && !d.isLocked
                  ? d.content.slice(0, 120)
                  : null,
            };
          })
          .filter((item): item is NonNullable<typeof item> => item !== null);

        return {
          requestId,
          ok: true,
          data: { matches },
        };
      }

      case 'read_document': {
        const doc = this.docs.get(String(payload.documentId ?? ''));
        if (!doc) {
          return {
            requestId,
            ok: false,
            error: { code: 'NOT_FOUND', message: 'Document not found.' },
          };
        }
        if (doc.isLocked) {
          return {
            requestId,
            ok: false,
            error: {
              code: 'DOCUMENT_LOCKED',
              message: 'Document is protected by TxtPad lock and cannot be read remotely.',
            },
          };
        }
        return {
          requestId,
          ok: true,
          data: {
            document: {
              ...this.toSummary(doc),
              content: doc.content,
            },
          },
        };
      }

      case 'create_document': {
        const name = String(payload.name);
        const content = String(payload.content ?? '');
        const id = `doc_${this.docs.size + 1}`;
        const created: LocalDoc = {
          id,
          name: name.endsWith('.txt') ? name : `${name}.txt`,
          extension: 'txt',
          folder: typeof payload.folder === 'string' ? payload.folder : null,
          tags: Array.isArray(payload.tags) ? (payload.tags as string[]) : [],
          content,
          updatedAt: new Date().toISOString(),
          sizeBytes: Buffer.byteLength(content, 'utf8'),
          isFavorite: false,
          isLocked: false,
        };
        this.docs.set(id, created);
        return {
          requestId,
          ok: true,
          data: { document: this.toSummary(created) },
        };
      }

      case 'update_document': {
        const doc = this.docs.get(String(payload.documentId ?? ''));
        if (!doc) {
          return {
            requestId,
            ok: false,
            error: { code: 'NOT_FOUND', message: 'Document not found.' },
          };
        }
        if (doc.isLocked) {
          return {
            requestId,
            ok: false,
            error: { code: 'DOCUMENT_LOCKED', message: 'Document is locked.' },
          };
        }
        doc.content = String(payload.content ?? '');
        doc.sizeBytes = Buffer.byteLength(doc.content, 'utf8');
        doc.updatedAt = new Date().toISOString();
        return {
          requestId,
          ok: true,
          data: { document: this.toSummary(doc) },
        };
      }

      case 'append_document': {
        const doc = this.docs.get(String(payload.documentId ?? ''));
        if (!doc) {
          return {
            requestId,
            ok: false,
            error: { code: 'NOT_FOUND', message: 'Document not found.' },
          };
        }
        if (doc.isLocked) {
          return {
            requestId,
            ok: false,
            error: { code: 'DOCUMENT_LOCKED', message: 'Document is locked.' },
          };
        }
        const separator = typeof payload.separator === 'string' ? payload.separator : '\n';
        const addition = String(payload.content ?? '');
        doc.content = doc.content ? `${doc.content}${separator}${addition}` : addition;
        doc.sizeBytes = Buffer.byteLength(doc.content, 'utf8');
        doc.updatedAt = new Date().toISOString();
        return {
          requestId,
          ok: true,
          data: { document: this.toSummary(doc) },
        };
      }

      case 'rename_document': {
        const doc = this.docs.get(String(payload.documentId ?? ''));
        if (!doc) {
          return {
            requestId,
            ok: false,
            error: { code: 'NOT_FOUND', message: 'Document not found.' },
          };
        }
        if (doc.isLocked) {
          return {
            requestId,
            ok: false,
            error: { code: 'DOCUMENT_LOCKED', message: 'Document is locked.' },
          };
        }
        const next = String(payload.newName);
        doc.name = next.endsWith('.txt') ? next : `${next}.txt`;
        doc.updatedAt = new Date().toISOString();
        return {
          requestId,
          ok: true,
          data: { document: this.toSummary(doc) },
        };
      }

      default:
        return {
          requestId,
          ok: false,
          error: { code: 'VALIDATION_ERROR', message: `Unsupported action: ${action}` },
        };
    }
  }
}

export async function parseMcpResponseBody(res: Response): Promise<Record<string, unknown>> {
  const contentType = res.headers.get('content-type') ?? '';
  const text = await res.text();
  if (contentType.includes('text/event-stream')) {
    const dataLines = text
      .split(/\r?\n/)
      .filter((line) => line.startsWith('data:'))
      .map((line) => line.slice(5).trim())
      .filter(Boolean);
    const last = dataLines[dataLines.length - 1];
    if (!last) throw new Error(`Empty SSE payload: ${text}`);
    return JSON.parse(last) as Record<string, unknown>;
  }
  return JSON.parse(text) as Record<string, unknown>;
}
