import type { AuthInfo } from '@modelcontextprotocol/sdk/server/auth/types.js';
import { protectedResourceHandler } from 'mcp-handler';
import { z } from 'zod';
import { getConfig } from '../utils/config.js';
import { getStateStore } from '../utils/store.js';
import {
  generateId,
  safeEqual,
  sha256Hex,
  signPayload,
  verifyPkceS256,
  verifySignedPayload,
} from '../security/crypto.js';
import {
  checkReplayNonce,
  getPublicOriginFromRequest,
  jsonResponse,
  withSecurityHeaders,
} from '../security/httpGuard.js';
import { checkRateLimit, extractClientIp } from '../security/rateLimit.js';
import { recordAuditEvent } from '../security/audit.js';

export const ALLOWED_SCOPES = ['txtpad:read', 'txtpad:write'] as const;
export type TxtPadScope = (typeof ALLOWED_SCOPES)[number];

interface RegisteredClientRecord {
  clientId: string;
  clientName: string;
  redirectUris: string[];
  tokenEndpointAuthMethod: 'none' | 'client_secret_post' | 'client_secret_basic';
  scope: string;
  createdAt: number;
}

interface SignedClientPayload {
  typ: 'client';
  cid: string;
  name: string;
  uris: string[];
  auth: 'none' | 'client_secret_post' | 'client_secret_basic';
  scope: string;
  iat: number;
}

interface AuthorizationCodePayload {
  typ: 'code';
  jti: string;
  clientId: string;
  userId: string;
  redirectUri: string;
  codeChallenge: string;
  codeChallengeMethod: 'S256';
  scope: string;
  resource?: string;
  exp: number;
}

export interface AccessTokenPayload {
  typ: 'access';
  jti: string;
  sub: string;
  clientId: string;
  scope: string;
  aud?: string;
  iat: number;
  exp: number;
}

interface RefreshTokenPayload {
  typ: 'refresh';
  jti: string;
  familyId: string;
  sub: string;
  clientId: string;
  scope: string;
  aud?: string;
  iat: number;
  exp: number;
}

const registerClientSchema = z.object({
  client_name: z.string().trim().min(1).max(120).optional().default('MCP Client'),
  redirect_uris: z.array(z.string().url()).min(1).max(10),
  grant_types: z
    .array(z.enum(['authorization_code', 'refresh_token']))
    .optional()
    .default(['authorization_code', 'refresh_token']),
  response_types: z.array(z.literal('code')).optional().default(['code']),
  token_endpoint_auth_method: z
    .enum(['none', 'client_secret_post', 'client_secret_basic'])
    .optional()
    .default('none'),
  scope: z.string().optional(),
});

function isValidRedirectUri(rawUri: string): boolean {
  try {
    const parsed = new URL(rawUri);
    if (parsed.hash) return false;
    if (parsed.protocol === 'https:') return true;
    if (
      parsed.protocol === 'http:' &&
      (parsed.hostname === 'localhost' ||
        parsed.hostname === '127.0.0.1' ||
        parsed.hostname === '[::1]')
    ) {
      return true;
    }
    return false;
  } catch {
    return false;
  }
}

function normalizeScopes(requestedScope?: string): string[] {
  if (!requestedScope || !requestedScope.trim()) {
    return [...ALLOWED_SCOPES];
  }
  const requested = requestedScope
    .trim()
    .split(/\s+/)
    .filter((s) => s.length > 0);
  const valid = requested.filter((s): s is TxtPadScope =>
    (ALLOWED_SCOPES as readonly string[]).includes(s),
  );
  return valid;
}

function deriveClientSecret(clientId: string, secret: string): string {
  return `tps_${sha256Hex(`client_secret:${secret}:${clientId}`).slice(0, 48)}`;
}

async function resolveRegisteredClient(clientId: string): Promise<RegisteredClientRecord | null> {
  const store = getStateStore();
  const stored = await store.get<RegisteredClientRecord>(`oauth:client:${clientId}`);
  if (stored) {
    return stored;
  }

  if (clientId.startsWith('tp_')) {
    const config = getConfig();
    const signed = verifySignedPayload<SignedClientPayload>(
      clientId.slice(3),
      config.authSecret,
    );
    if (signed && signed.typ === 'client') {
      return {
        clientId,
        clientName: signed.name,
        redirectUris: signed.uris,
        tokenEndpointAuthMethod: signed.auth,
        scope: signed.scope,
        createdAt: signed.iat,
      };
    }
  }

  return null;
}

function oauthErrorJson(
  error: string,
  description: string,
  status = 400,
): Response {
  return jsonResponse(
    {
      error,
      error_description: description,
    },
    status,
  );
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/**
 * RFC 8414 Authorization Server Metadata
 */
export function handleAuthorizationServerMetadata(req: Request): Response {
  const origin = getPublicOriginFromRequest(req);
  return jsonResponse(
    {
      issuer: origin,
      authorization_endpoint: `${origin}/oauth/authorize`,
      token_endpoint: `${origin}/oauth/token`,
      registration_endpoint: `${origin}/oauth/register`,
      revocation_endpoint: `${origin}/oauth/revoke`,
      scopes_supported: [...ALLOWED_SCOPES],
      response_types_supported: ['code'],
      response_modes_supported: ['query'],
      grant_types_supported: ['authorization_code', 'refresh_token'],
      token_endpoint_auth_methods_supported: [
        'none',
        'client_secret_post',
        'client_secret_basic',
      ],
      code_challenge_methods_supported: ['S256'],
      service_documentation: `${origin}/health`,
    },
    200,
    { 'Cache-Control': 'public, max-age=300' },
  );
}

/**
 * RFC 9728 Protected Resource Metadata via Vercel's mcp-handler
 */
export function handleProtectedResourceMetadata(req: Request): Response {
  const origin = getPublicOriginFromRequest(req);
  const handler = protectedResourceHandler({
    authServerUrls: [origin],
    resourceUrl: `${origin}/mcp`,
  });
  return withSecurityHeaders(handler(req));
}

/**
 * RFC 7591 Dynamic Client Registration
 */
export async function handleClientRegistration(req: Request): Promise<Response> {
  const ip = extractClientIp(req);
  const rl = await checkRateLimit(`oauth_register:${ip}`, 30);
  if (!rl.allowed) {
    return oauthErrorJson('too_many_requests', 'Rate limit exceeded for client registration.', 429);
  }

  let rawBody: unknown;
  try {
    rawBody = await req.json();
  } catch {
    return oauthErrorJson('invalid_client_metadata', 'Request body must be valid JSON.', 400);
  }

  const parsed = registerClientSchema.safeParse(rawBody);
  if (!parsed.success) {
    return oauthErrorJson(
      'invalid_client_metadata',
      parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; '),
      400,
    );
  }

  const invalidRedirect = parsed.data.redirect_uris.find((u) => !isValidRedirectUri(u));
  if (invalidRedirect) {
    return oauthErrorJson(
      'invalid_redirect_uri',
      `Redirect URI must use https or localhost http: ${invalidRedirect}`,
      400,
    );
  }

  const scopes = normalizeScopes(parsed.data.scope);
  if (scopes.length === 0) {
    return oauthErrorJson('invalid_client_metadata', 'No valid scopes requested.', 400);
  }

  const config = getConfig();
  const nowSec = Math.floor(Date.now() / 1000);
  const signedPayload: SignedClientPayload = {
    typ: 'client',
    cid: generateId('c'),
    name: parsed.data.client_name,
    uris: parsed.data.redirect_uris,
    auth: parsed.data.token_endpoint_auth_method,
    scope: scopes.join(' '),
    iat: nowSec,
  };

  // Self-verifiable client_id works even across cold starts without external Redis.
  const clientId = `tp_${signPayload(signedPayload, config.authSecret)}`;
  const record: RegisteredClientRecord = {
    clientId,
    clientName: parsed.data.client_name,
    redirectUris: parsed.data.redirect_uris,
    tokenEndpointAuthMethod: parsed.data.token_endpoint_auth_method,
    scope: scopes.join(' '),
    createdAt: nowSec,
  };

  const store = getStateStore();
  await store.set(`oauth:client:${clientId}`, record, 30 * 24 * 3600);

  const responseBody: Record<string, unknown> = {
    client_id: clientId,
    client_id_issued_at: nowSec,
    client_name: record.clientName,
    redirect_uris: record.redirectUris,
    grant_types: parsed.data.grant_types,
    response_types: parsed.data.response_types,
    token_endpoint_auth_method: record.tokenEndpointAuthMethod,
    scope: record.scope,
  };

  if (record.tokenEndpointAuthMethod !== 'none') {
    responseBody.client_secret = deriveClientSecret(clientId, config.authSecret);
    responseBody.client_secret_expires_at = 0;
  }

  await recordAuditEvent({
    event: 'oauth.client_registered',
    clientId: sha256Hex(clientId).slice(0, 16),
    outcome: 'success',
  });

  return jsonResponse(responseBody, 201);
}

/**
 * OAuth 2.1 Authorization Endpoint (GET renders consent screen, POST issues authorization code)
 */
export async function handleAuthorize(req: Request): Promise<Response> {
  const ip = extractClientIp(req);
  const rl = await checkRateLimit(`oauth_authorize:${ip}`, 60);
  if (!rl.allowed) {
    return oauthErrorJson('too_many_requests', 'Rate limit exceeded.', 429);
  }

  if (req.method === 'GET') {
    const url = new URL(req.url);
    const responseType = url.searchParams.get('response_type');
    const clientId = url.searchParams.get('client_id') ?? '';
    const redirectUri = url.searchParams.get('redirect_uri') ?? '';
    const state = url.searchParams.get('state') ?? '';
    const scope = url.searchParams.get('scope') ?? ALLOWED_SCOPES.join(' ');
    const codeChallenge = url.searchParams.get('code_challenge') ?? '';
    const codeChallengeMethod = url.searchParams.get('code_challenge_method') ?? '';
    const resource = url.searchParams.get('resource') ?? '';

    const client = clientId ? await resolveRegisteredClient(clientId) : null;
    if (!client) {
      return oauthErrorJson('invalid_client', 'Unknown or invalid client_id.', 400);
    }
    if (!redirectUri || !client.redirectUris.includes(redirectUri)) {
      return oauthErrorJson('invalid_redirect_uri', 'redirect_uri does not match registered client.', 400);
    }
    if (responseType !== 'code') {
      const errUrl = new URL(redirectUri);
      errUrl.searchParams.set('error', 'unsupported_response_type');
      if (state) errUrl.searchParams.set('state', state);
      return Response.redirect(errUrl.toString(), 302);
    }
    if (!codeChallenge || codeChallengeMethod !== 'S256') {
      const errUrl = new URL(redirectUri);
      errUrl.searchParams.set('error', 'invalid_request');
      errUrl.searchParams.set('error_description', 'PKCE S256 code_challenge is required.');
      if (state) errUrl.searchParams.set('state', state);
      return Response.redirect(errUrl.toString(), 302);
    }

    const scopes = normalizeScopes(scope);
    if (scopes.length === 0) {
      const errUrl = new URL(redirectUri);
      errUrl.searchParams.set('error', 'invalid_scope');
      if (state) errUrl.searchParams.set('state', state);
      return Response.redirect(errUrl.toString(), 302);
    }

    const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Authorize TxtPad MCP</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; background: #DDF1FF; color: #1B243B; margin: 0; padding: 24px; display: flex; justify-content: center; align-items: center; min-height: 100vh; }
    .card { background: #FFFFFF; border: 1px solid #DCE4F0; border-radius: 24px; padding: 28px; max-width: 440px; width: 100%; box-shadow: 0 12px 32px rgba(27, 36, 59, 0.08); }
    h1 { font-size: 20px; margin: 0 0 8px; }
    p { color: #5D6B82; font-size: 14px; line-height: 1.5; margin: 0 0 16px; }
    label { display: block; font-size: 13px; font-weight: 600; margin-bottom: 6px; }
    input[type="text"] { width: 100%; box-sizing: border-box; padding: 12px 14px; border-radius: 14px; border: 1px solid #DCE4F0; font-size: 14px; margin-bottom: 16px; }
    .scopes { background: #F6F8FB; border-radius: 14px; padding: 12px 14px; margin-bottom: 18px; font-size: 13px; }
    .actions { display: flex; gap: 10px; }
    button { flex: 1; padding: 12px 16px; border-radius: 14px; border: none; font-weight: 600; font-size: 14px; cursor: pointer; }
    .approve { background: #1D8CF8; color: #FFFFFF; }
    .deny { background: #F6F8FB; color: #1B243B; border: 1px solid #DCE4F0; }
  </style>
</head>
<body>
  <div class="card">
    <h1>Connect ${escapeHtml(client.clientName)} to TxtPad</h1>
    <p>Documents stay stored locally on your Android device. Authorize remote tool commands for your TxtPad workspace.</p>
    <form method="POST" action="/oauth/authorize">
      <input type="hidden" name="client_id" value="${escapeHtml(clientId)}" />
      <input type="hidden" name="redirect_uri" value="${escapeHtml(redirectUri)}" />
      <input type="hidden" name="state" value="${escapeHtml(state)}" />
      <input type="hidden" name="scope" value="${escapeHtml(scopes.join(' '))}" />
      <input type="hidden" name="code_challenge" value="${escapeHtml(codeChallenge)}" />
      <input type="hidden" name="code_challenge_method" value="S256" />
      <input type="hidden" name="resource" value="${escapeHtml(resource)}" />
      <label for="user_id">TxtPad Workspace / User ID</label>
      <input id="user_id" name="user_id" type="text" required value="txtpad-default-user" pattern="[A-Za-z0-9._:-]{3,64}" />
      <div class="scopes">
        <strong>Permissions requested:</strong><br/>
        ${scopes.map((s) => `• ${escapeHtml(s)}`).join('<br/>')}
      </div>
      <div class="actions">
        <button class="deny" type="submit" name="decision" value="deny">Deny</button>
        <button class="approve" type="submit" name="decision" value="approve">Authorize</button>
      </div>
    </form>
  </div>
  <script>
    (function () {
      try {
        var input = document.getElementById('user_id');
        if (!input) return;
        var saved = window.localStorage.getItem('txtpad_mcp_user_id');
        if (saved && /^[A-Za-z0-9._:-]{3,64}$/.test(saved)) {
          input.value = saved;
        }
        input.form && input.form.addEventListener('submit', function () {
          if (/^[A-Za-z0-9._:-]{3,64}$/.test(input.value.trim())) {
            window.localStorage.setItem('txtpad_mcp_user_id', input.value.trim());
          }
        });
      } catch (_) {}
    })();
  </script>
</body>
</html>`;

    return withSecurityHeaders(
      new Response(html, {
        status: 200,
        headers: {
          'Content-Type': 'text/html; charset=utf-8',
          'Cache-Control': 'no-store',
        },
      }),
    );
  }

  if (req.method === 'POST') {
    let params: URLSearchParams;
    const contentType = req.headers.get('content-type') ?? '';
    if (contentType.includes('application/json')) {
      let jsonBody: Record<string, unknown>;
      try {
        jsonBody = (await req.json()) as Record<string, unknown>;
      } catch {
        return oauthErrorJson('invalid_request', 'Invalid JSON body.', 400);
      }
      params = new URLSearchParams();
      for (const [k, v] of Object.entries(jsonBody)) {
        if (typeof v === 'string') params.set(k, v);
      }
    } else {
      const text = await req.text();
      params = new URLSearchParams(text);
    }

    const clientId = params.get('client_id') ?? '';
    const redirectUri = params.get('redirect_uri') ?? '';
    const state = params.get('state') ?? '';
    const scope = params.get('scope') ?? ALLOWED_SCOPES.join(' ');
    const codeChallenge = params.get('code_challenge') ?? '';
    const codeChallengeMethod = params.get('code_challenge_method') ?? 'S256';
    const resource = params.get('resource') || undefined;
    const decision = params.get('decision') ?? 'approve';
    const userId = (params.get('user_id') ?? '').trim();

    const client = clientId ? await resolveRegisteredClient(clientId) : null;
    if (!client) {
      return oauthErrorJson('invalid_client', 'Unknown or invalid client_id.', 400);
    }
    if (!redirectUri || !client.redirectUris.includes(redirectUri)) {
      return oauthErrorJson('invalid_redirect_uri', 'redirect_uri mismatch.', 400);
    }

    const targetUrl = new URL(redirectUri);

    if (decision !== 'approve') {
      targetUrl.searchParams.set('error', 'access_denied');
      targetUrl.searchParams.set('error_description', 'User denied authorization.');
      if (state) targetUrl.searchParams.set('state', state);
      await recordAuditEvent({
        event: 'oauth.authorize_denied',
        userId,
        clientId: sha256Hex(clientId).slice(0, 16),
        outcome: 'denied',
      });
      return Response.redirect(targetUrl.toString(), 302);
    }

    if (!/^[A-Za-z0-9._:-]{3,64}$/.test(userId)) {
      return oauthErrorJson('invalid_request', 'Valid user_id (3-64 safe chars) is required.', 400);
    }

    if (!codeChallenge || codeChallengeMethod !== 'S256' || codeChallenge.length < 43) {
      targetUrl.searchParams.set('error', 'invalid_request');
      targetUrl.searchParams.set('error_description', 'PKCE S256 code_challenge is required.');
      if (state) targetUrl.searchParams.set('state', state);
      return Response.redirect(targetUrl.toString(), 302);
    }

    const scopes = normalizeScopes(scope);
    if (scopes.length === 0) {
      targetUrl.searchParams.set('error', 'invalid_scope');
      if (state) targetUrl.searchParams.set('state', state);
      return Response.redirect(targetUrl.toString(), 302);
    }

    const config = getConfig();
    const nowSec = Math.floor(Date.now() / 1000);
    const codePayload: AuthorizationCodePayload = {
      typ: 'code',
      jti: generateId('code'),
      clientId,
      userId,
      redirectUri,
      codeChallenge,
      codeChallengeMethod: 'S256',
      scope: scopes.join(' '),
      resource,
      exp: nowSec + config.authCodeTtlSeconds,
    };

    const code = signPayload(codePayload, config.authSecret);
    targetUrl.searchParams.set('code', code);
    if (state) targetUrl.searchParams.set('state', state);

    await recordAuditEvent({
      event: 'oauth.authorize_granted',
      userId,
      clientId: sha256Hex(clientId).slice(0, 16),
      outcome: 'success',
    });

    if (req.headers.get('accept')?.includes('application/json')) {
      return jsonResponse({
        code,
        state: state || undefined,
        redirect_to: targetUrl.toString(),
      });
    }

    return Response.redirect(targetUrl.toString(), 302);
  }

  return oauthErrorJson('invalid_request', 'Method not allowed.', 405);
}

function extractClientCredentials(
  req: Request,
  params: URLSearchParams,
): { clientId?: string; clientSecret?: string } {
  const authHeader = req.headers.get('authorization');
  if (authHeader && authHeader.toLowerCase().startsWith('basic ')) {
    const encoded = authHeader.slice(6).trim();
    try {
      const decoded = Buffer.from(encoded, 'base64').toString('utf8');
      const idx = decoded.indexOf(':');
      if (idx > 0) {
        return {
          clientId: decodeURIComponent(decoded.slice(0, idx)),
          clientSecret: decodeURIComponent(decoded.slice(idx + 1)),
        };
      }
    } catch {
      // Ignore malformed Basic header
    }
  }

  return {
    clientId: params.get('client_id') ?? undefined,
    clientSecret: params.get('client_secret') ?? undefined,
  };
}

function issueTokenPair(params: {
  userId: string;
  clientId: string;
  scope: string;
  resource?: string;
  familyId?: string;
}) {
  const config = getConfig();
  const nowSec = Math.floor(Date.now() / 1000);
  const accessPayload: AccessTokenPayload = {
    typ: 'access',
    jti: generateId('at'),
    sub: params.userId,
    clientId: params.clientId,
    scope: params.scope,
    aud: params.resource,
    iat: nowSec,
    exp: nowSec + config.accessTokenTtlSeconds,
  };

  const refreshPayload: RefreshTokenPayload = {
    typ: 'refresh',
    jti: generateId('rt'),
    familyId: params.familyId ?? generateId('fam'),
    sub: params.userId,
    clientId: params.clientId,
    scope: params.scope,
    aud: params.resource,
    iat: nowSec,
    exp: nowSec + config.refreshTokenTtlSeconds,
  };

  return {
    access_token: signPayload(accessPayload, config.authSecret),
    token_type: 'Bearer',
    expires_in: config.accessTokenTtlSeconds,
    refresh_token: signPayload(refreshPayload, config.authSecret),
    scope: params.scope,
  };
}

/**
 * OAuth 2.1 Token Endpoint (authorization_code with PKCE S256 & refresh_token rotation)
 */
export async function handleToken(req: Request): Promise<Response> {
  if (req.method !== 'POST') {
    return oauthErrorJson('invalid_request', 'POST is required.', 405);
  }

  const ip = extractClientIp(req);
  const rl = await checkRateLimit(`oauth_token:${ip}`, 60);
  if (!rl.allowed) {
    return oauthErrorJson('too_many_requests', 'Rate limit exceeded.', 429);
  }

  const nonceAllowed = await checkReplayNonce(
    'oauth_token',
    req.headers.get('x-request-nonce'),
  );
  if (!nonceAllowed) {
    return oauthErrorJson('invalid_request', 'Replayed or invalid X-Request-Nonce.', 400);
  }

  const contentType = req.headers.get('content-type') ?? '';
  let params: URLSearchParams;
  if (contentType.includes('application/json')) {
    try {
      const body = (await req.json()) as Record<string, unknown>;
      params = new URLSearchParams();
      for (const [k, v] of Object.entries(body)) {
        if (typeof v === 'string') params.set(k, v);
      }
    } catch {
      return oauthErrorJson('invalid_request', 'Invalid JSON body.', 400);
    }
  } else {
    params = new URLSearchParams(await req.text());
  }

  const grantType = params.get('grant_type');
  const { clientId: headerOrBodyClientId, clientSecret } = extractClientCredentials(req, params);
  const config = getConfig();
  const store = getStateStore();
  const nowSec = Math.floor(Date.now() / 1000);

  if (grantType === 'authorization_code') {
    const code = params.get('code') ?? '';
    const redirectUri = params.get('redirect_uri') ?? '';
    const codeVerifier = params.get('code_verifier') ?? '';

    const payload = verifySignedPayload<AuthorizationCodePayload>(code, config.authSecret);
    if (!payload || payload.typ !== 'code') {
      return oauthErrorJson('invalid_grant', 'Invalid authorization code.', 400);
    }
    if (payload.exp <= nowSec) {
      return oauthErrorJson('invalid_grant', 'Authorization code expired.', 400);
    }

    const effectiveClientId = headerOrBodyClientId || payload.clientId;
    if (effectiveClientId !== payload.clientId) {
      return oauthErrorJson('invalid_grant', 'client_id mismatch.', 400);
    }

    const client = await resolveRegisteredClient(effectiveClientId);
    if (!client) {
      return oauthErrorJson('invalid_client', 'Client not found.', 401);
    }
    if (client.tokenEndpointAuthMethod !== 'none') {
      const expectedSecret = deriveClientSecret(effectiveClientId, config.authSecret);
      if (!clientSecret || !safeEqual(clientSecret, expectedSecret)) {
        return oauthErrorJson('invalid_client', 'Invalid client_secret.', 401);
      }
    }

    if (redirectUri !== payload.redirectUri) {
      return oauthErrorJson('invalid_grant', 'redirect_uri mismatch.', 400);
    }

    if (!verifyPkceS256(codeVerifier, payload.codeChallenge)) {
      await recordAuditEvent({
        event: 'oauth.token_pkce_failed',
        userId: payload.userId,
        clientId: sha256Hex(effectiveClientId).slice(0, 16),
        outcome: 'denied',
      });
      return oauthErrorJson('invalid_grant', 'PKCE code_verifier validation failed.', 400);
    }

    // Single-use authorization code enforcement
    const notUsedBefore = await store.setIfAbsent(
      `oauth:code_used:${payload.jti}`,
      true,
      config.authCodeTtlSeconds + 60,
    );
    if (!notUsedBefore) {
      return oauthErrorJson('invalid_grant', 'Authorization code already used.', 400);
    }

    const tokens = issueTokenPair({
      userId: payload.userId,
      clientId: payload.clientId,
      scope: payload.scope,
      resource: payload.resource,
    });

    await recordAuditEvent({
      event: 'oauth.token_issued',
      userId: payload.userId,
      clientId: sha256Hex(payload.clientId).slice(0, 16),
      outcome: 'success',
    });

    return jsonResponse(tokens, 200);
  }

  if (grantType === 'refresh_token') {
    const refreshToken = params.get('refresh_token') ?? '';
    const payload = verifySignedPayload<RefreshTokenPayload>(
      refreshToken,
      config.authSecret,
    );

    if (!payload || payload.typ !== 'refresh') {
      return oauthErrorJson('invalid_grant', 'Invalid refresh_token.', 400);
    }
    if (payload.exp <= nowSec) {
      return oauthErrorJson('invalid_grant', 'Refresh token expired.', 400);
    }

    if (headerOrBodyClientId && headerOrBodyClientId !== payload.clientId) {
      return oauthErrorJson('invalid_grant', 'client_id mismatch.', 400);
    }

    const client = await resolveRegisteredClient(payload.clientId);
    if (client && client.tokenEndpointAuthMethod !== 'none') {
      const expectedSecret = deriveClientSecret(payload.clientId, config.authSecret);
      if (!clientSecret || !safeEqual(clientSecret, expectedSecret)) {
        return oauthErrorJson('invalid_client', 'Invalid client_secret.', 401);
      }
    }

    const familyRevoked = await store.get<boolean>(`oauth:revoked_family:${payload.familyId}`);
    const jtiRevoked = await store.get<boolean>(`oauth:revoked_jti:${payload.jti}`);
    if (familyRevoked || jtiRevoked) {
      return oauthErrorJson('invalid_grant', 'Refresh token has been revoked.', 400);
    }

    // Enforce one-time rotation; reuse revokes the entire token family.
    const freshUse = await store.setIfAbsent(
      `oauth:rt_used:${payload.jti}`,
      true,
      Math.max(60, payload.exp - nowSec),
    );
    if (!freshUse) {
      await store.set(
        `oauth:revoked_family:${payload.familyId}`,
        true,
        config.refreshTokenTtlSeconds,
      );
      return oauthErrorJson('invalid_grant', 'Refresh token reuse detected; family revoked.', 400);
    }

    const requestedScope = params.get('scope');
    let nextScope = payload.scope;
    if (requestedScope) {
      const allowedSet = new Set(payload.scope.split(/\s+/));
      const narrowed = requestedScope
        .split(/\s+/)
        .filter((s) => allowedSet.has(s));
      if (narrowed.length === 0) {
        return oauthErrorJson('invalid_scope', 'Requested scope exceeds original grant.', 400);
      }
      nextScope = narrowed.join(' ');
    }

    const tokens = issueTokenPair({
      userId: payload.sub,
      clientId: payload.clientId,
      scope: nextScope,
      resource: payload.aud,
      familyId: payload.familyId,
    });

    await recordAuditEvent({
      event: 'oauth.token_refreshed',
      userId: payload.sub,
      clientId: sha256Hex(payload.clientId).slice(0, 16),
      outcome: 'success',
    });

    return jsonResponse(tokens, 200);
  }

  return oauthErrorJson('unsupported_grant_type', 'Supported grants: authorization_code, refresh_token.', 400);
}

/**
 * RFC 7009 Token Revocation
 */
export async function handleRevoke(req: Request): Promise<Response> {
  if (req.method !== 'POST') {
    return oauthErrorJson('invalid_request', 'POST is required.', 405);
  }

  const contentType = req.headers.get('content-type') ?? '';
  let params: URLSearchParams;
  if (contentType.includes('application/json')) {
    try {
      const body = (await req.json()) as Record<string, unknown>;
      params = new URLSearchParams();
      for (const [k, v] of Object.entries(body)) {
        if (typeof v === 'string') params.set(k, v);
      }
    } catch {
      return oauthErrorJson('invalid_request', 'Invalid JSON body.', 400);
    }
  } else {
    params = new URLSearchParams(await req.text());
  }

  const token = params.get('token') ?? '';
  const config = getConfig();
  const store = getStateStore();
  const nowSec = Math.floor(Date.now() / 1000);

  if (token) {
    const payload = verifySignedPayload<AccessTokenPayload | RefreshTokenPayload>(
      token,
      config.authSecret,
    );
    if (payload) {
      const ttl = Math.max(60, payload.exp - nowSec);
      await store.set(`oauth:revoked_jti:${payload.jti}`, true, ttl);
      if (payload.typ === 'refresh') {
        await store.set(`oauth:revoked_family:${payload.familyId}`, true, ttl);
      }
      await recordAuditEvent({
        event: 'oauth.token_revoked',
        userId: payload.sub,
        clientId: sha256Hex(payload.clientId).slice(0, 16),
        outcome: 'success',
      });
    }
  }

  // RFC 7009 requires 200 OK even if token was unknown/already invalid.
  return jsonResponse({ revoked: true }, 200);
}

/**
 * Verifies MCP Bearer access token and maps claims to MCP SDK AuthInfo.
 */
export async function verifyMcpBearerToken(
  _req: Request,
  bearerToken?: string,
): Promise<AuthInfo | undefined> {
  if (!bearerToken) {
    return undefined;
  }

  const config = getConfig();
  const payload = verifySignedPayload<AccessTokenPayload>(bearerToken, config.authSecret);
  if (!payload || payload.typ !== 'access') {
    return undefined;
  }

  const nowSec = Math.floor(Date.now() / 1000);
  if (payload.exp <= nowSec) {
    return undefined;
  }

  const store = getStateStore();
  const isRevoked = await store.get<boolean>(`oauth:revoked_jti:${payload.jti}`);
  if (isRevoked) {
    return undefined;
  }

  return {
    token: bearerToken,
    clientId: payload.clientId,
    scopes: payload.scope.split(/\s+/).filter(Boolean),
    expiresAt: payload.exp,
    extra: {
      userId: payload.sub,
      jti: payload.jti,
    },
  };
}
