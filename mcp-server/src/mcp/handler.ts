import { createMcpHandler, withMcpAuth } from 'mcp-handler';
import { verifyMcpBearerToken } from '../auth/oauth.js';
import { generateId, signPayload, verifySignedPayload } from '../security/crypto.js';
import {
  corsPreflightResponse,
  getPublicOriginFromRequest,
  jsonResponse,
  withSecurityHeaders,
} from '../security/httpGuard.js';
import { checkRateLimit, extractClientIp } from '../security/rateLimit.js';
import { registerTxtPadTools } from '../tools/registerTools.js';
import { getConfig } from '../utils/config.js';
import { getStateStore } from '../utils/store.js';

interface McpSessionPayload {
  typ: 'mcp_session';
  jti: string;
  sub: string;
  clientId: string;
  iat: number;
  exp: number;
}

function jsonRpcError(
  status: number,
  code: number,
  message: string,
  id: string | number | null = null,
): Response {
  return jsonResponse(
    {
      jsonrpc: '2.0',
      error: {
        code,
        message,
      },
      id,
    },
    status,
  );
}

const rawMcpHandler = createMcpHandler(
  (server) => {
    registerTxtPadTools(server);
  },
  {
    serverInfo: {
      name: 'txtpad-mcp-server',
      version: '1.0.0',
    },
  },
  {
    streamableHttpEndpoint: '/mcp',
    disableSse: true,
    sessionIdGenerator: undefined,
    verboseLogs: false,
  },
);

async function validateExistingSession(
  sessionId: string,
  userId: string,
): Promise<{ valid: boolean; jti?: string; reason?: string }> {
  if (!sessionId.startsWith('tp_sess_')) {
    return { valid: false, reason: 'Invalid Mcp-Session-Id format.' };
  }
  const config = getConfig();
  const payload = verifySignedPayload<McpSessionPayload>(
    sessionId.slice('tp_sess_'.length),
    config.authSecret,
  );
  if (!payload || payload.typ !== 'mcp_session') {
    return { valid: false, reason: 'Invalid Mcp-Session-Id signature.' };
  }
  if (payload.exp <= Math.floor(Date.now() / 1000)) {
    return { valid: false, reason: 'MCP session expired.' };
  }
  if (payload.sub !== userId) {
    return { valid: false, reason: 'Session belongs to a different user.' };
  }
  const store = getStateStore();
  const isClosed = await store.get<boolean>(`mcp:session_closed:${payload.jti}`);
  if (isClosed) {
    return { valid: false, reason: 'MCP session has been terminated.' };
  }
  return { valid: true, jti: payload.jti };
}

function createSignedSessionId(userId: string, clientId: string): string {
  const config = getConfig();
  const nowSec = Math.floor(Date.now() / 1000);
  const payload: McpSessionPayload = {
    typ: 'mcp_session',
    jti: generateId('sess'),
    sub: userId,
    clientId,
    iat: nowSec,
    exp: nowSec + config.sessionTtlSeconds,
  };
  return `tp_sess_${signPayload(payload, config.authSecret)}`;
}

const authenticatedMcpCore = withMcpAuth(
  async (req: Request): Promise<Response> => {
    const authUserId =
      typeof req.auth?.extra?.userId === 'string' ? req.auth.extra.userId : '';
    const clientId = req.auth?.clientId ?? 'unknown-client';

    const rl = await checkRateLimit(`mcp_user:${authUserId || extractClientIp(req)}`, 180);
    if (!rl.allowed) {
      return jsonRpcError(429, -32029, 'Rate limit exceeded for MCP requests.');
    }

    const sessionIdHeader = req.headers.get('mcp-session-id');

    if (req.method === 'DELETE') {
      if (!sessionIdHeader) {
        return jsonRpcError(400, -32600, 'Mcp-Session-Id header is required to close session.');
      }
      const sessionCheck = await validateExistingSession(sessionIdHeader, authUserId);
      if (!sessionCheck.valid || !sessionCheck.jti) {
        return jsonRpcError(404, -32001, sessionCheck.reason ?? 'Session not found.');
      }
      const config = getConfig();
      const store = getStateStore();
      await store.set(`mcp:session_closed:${sessionCheck.jti}`, true, config.sessionTtlSeconds);
      return jsonResponse({ terminated: true, sessionId: sessionIdHeader }, 200);
    }

    if (req.method === 'GET') {
      if (sessionIdHeader) {
        const sessionCheck = await validateExistingSession(sessionIdHeader, authUserId);
        if (!sessionCheck.valid) {
          return jsonRpcError(404, -32001, sessionCheck.reason ?? 'Session not found.');
        }
      }
      // MCP Streamable HTTP 2025-03-26: return 405 if server does not push unsolicited GET SSE streams.
      return withSecurityHeaders(
        new Response(
          JSON.stringify({
            jsonrpc: '2.0',
            error: {
              code: -32000,
              message: 'Method not allowed. Use POST /mcp for Streamable HTTP requests.',
            },
            id: null,
          }),
          {
            status: 405,
            headers: {
              'Content-Type': 'application/json; charset=utf-8',
              Allow: 'POST, DELETE, OPTIONS',
            },
          },
        ),
      );
    }

    if (req.method !== 'POST') {
      return jsonRpcError(405, -32600, `Unsupported HTTP method: ${req.method}`);
    }

    let rawText = '';
    try {
      rawText = await req.text();
    } catch {
      return jsonRpcError(400, -32700, 'Failed to read request body.');
    }

    let parsedBody: unknown;
    try {
      parsedBody = JSON.parse(rawText);
    } catch {
      return jsonRpcError(400, -32700, 'Parse error: Invalid JSON.');
    }

    const messages = Array.isArray(parsedBody) ? parsedBody : [parsedBody];
    const hasInitialize = messages.some(
      (m) =>
        typeof m === 'object' &&
        m !== null &&
        (m as { method?: unknown }).method === 'initialize',
    );

    if (!hasInitialize && sessionIdHeader) {
      const sessionCheck = await validateExistingSession(sessionIdHeader, authUserId);
      if (!sessionCheck.valid) {
        return jsonRpcError(404, -32001, sessionCheck.reason ?? 'Session not found.');
      }
    }

    // Normalize internal path to /mcp so mcp-handler matches regardless of Vercel rewrite path.
    const normalizedUrl = new URL(req.url);
    normalizedUrl.pathname = '/mcp';

    const headers = new Headers(req.headers);
    if (!headers.has('accept')) {
      headers.set('accept', 'application/json, text/event-stream');
    } else {
      const accept = headers.get('accept') ?? '';
      if (!accept.includes('application/json') && !accept.includes('*/*')) {
        headers.set('accept', `${accept}, application/json`);
      }
      if (!accept.includes('text/event-stream') && !accept.includes('*/*')) {
        headers.set('accept', `${headers.get('accept')}, text/event-stream`);
      }
    }

    const forwardReq = new Request(normalizedUrl.toString(), {
      method: 'POST',
      headers,
      body: rawText,
      signal: req.signal,
    });
    forwardReq.auth = req.auth;

    const mcpResponse = await rawMcpHandler(forwardReq);

    const extraHeaders: Record<string, string> = {};
    if (hasInitialize && mcpResponse.status >= 200 && mcpResponse.status < 300) {
      extraHeaders['Mcp-Session-Id'] = createSignedSessionId(authUserId, clientId);
    } else if (sessionIdHeader) {
      extraHeaders['Mcp-Session-Id'] = sessionIdHeader;
    }

    return withSecurityHeaders(mcpResponse, extraHeaders);
  },
  verifyMcpBearerToken,
  {
    required: true,
    resourceMetadataPath: '/.well-known/oauth-protected-resource',
    requiredScopes: ['txtpad:read'],
  },
);

export async function handleMcpRequest(req: Request): Promise<Response> {
  if (req.method === 'OPTIONS') {
    return corsPreflightResponse();
  }

  // Pass dynamic public origin to withMcpAuth via X-Forwarded headers if PUBLIC_BASE_URL is set.
  const origin = getPublicOriginFromRequest(req);
  const originUrl = new URL(origin);
  const headers = new Headers(req.headers);
  if (!headers.has('x-forwarded-host')) {
    headers.set('x-forwarded-host', originUrl.host);
  }
  if (!headers.has('x-forwarded-proto')) {
    headers.set('x-forwarded-proto', originUrl.protocol.replace(':', ''));
  }

  const normalizedReq = new Request(req.url, {
    method: req.method,
    headers,
    body: req.method === 'GET' || req.method === 'HEAD' ? undefined : req.body,
    // @ts-expect-error duplex is supported in Node 20+ Fetch when forwarding ReadableStream
    duplex: req.body ? 'half' : undefined,
    signal: req.signal,
  });

  const res = await authenticatedMcpCore(normalizedReq);
  return withSecurityHeaders(res);
}
