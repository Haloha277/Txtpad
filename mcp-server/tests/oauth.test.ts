import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { signPayload } from '../src/security/crypto.js';
import { getConfig } from '../src/utils/config.js';
import { generatePkcePair, performOAuthFlow, startTestServer, type TestHarness } from './helpers.js';

describe('OAuth 2.1 PKCE + Dynamic Client Registration + Token Lifecycle', () => {
  let harness: TestHarness;

  beforeEach(async () => {
    harness = await startTestServer();
  });

  afterEach(async () => {
    await harness.close();
  });

  it('serves RFC 8414 authorization server metadata and RFC 9728 protected resource metadata', async () => {
    const asMetaRes = await fetch(`${harness.baseUrl}/.well-known/oauth-authorization-server`);
    expect(asMetaRes.status).toBe(200);
    const asMeta = (await asMetaRes.json()) as Record<string, unknown>;
    expect(asMeta.issuer).toBe(harness.baseUrl);
    expect(asMeta.code_challenge_methods_supported).toEqual(['S256']);
    expect(asMeta.registration_endpoint).toBe(`${harness.baseUrl}/oauth/register`);

    const prMetaRes = await fetch(`${harness.baseUrl}/.well-known/oauth-protected-resource`);
    expect(prMetaRes.status).toBe(200);
    const prMeta = (await prMetaRes.json()) as Record<string, unknown>;
    expect(prMeta.resource).toBe(`${harness.baseUrl}/mcp`);
    expect(prMeta.authorization_servers).toEqual([harness.baseUrl]);
  });

  it('rejects unauthenticated /mcp calls with 401 and WWW-Authenticate resource_metadata', async () => {
    const res = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'initialize' }),
    });
    expect(res.status).toBe(401);
    const wwwAuth = res.headers.get('www-authenticate') ?? '';
    expect(wwwAuth).toContain('Bearer');
    expect(wwwAuth).toContain(`${harness.baseUrl}/.well-known/oauth-protected-resource`);
  });

  it('enforces PKCE S256 verification and rejects invalid code_verifier and code replay', async () => {
    const redirectUri = 'https://chatgpt.com/connector_platform_oauth_redirect';
    const regRes = await fetch(`${harness.baseUrl}/oauth/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        client_name: 'PKCE Test',
        redirect_uris: [redirectUri],
      }),
    });
    const { client_id } = (await regRes.json()) as { client_id: string };
    const { verifier, challenge } = generatePkcePair();

    const authRes = await fetch(`${harness.baseUrl}/oauth/authorize`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({
        client_id,
        redirect_uri: redirectUri,
        code_challenge: challenge,
        code_challenge_method: 'S256',
        user_id: 'user-pkce',
        decision: 'approve',
      }),
    });
    const { code } = (await authRes.json()) as { code: string };

    // Wrong verifier fails
    const badTokenRes = await fetch(`${harness.baseUrl}/oauth/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code,
        redirect_uri: redirectUri,
        client_id,
        code_verifier: 'wrong-verifier-that-is-over-43-characters-long-00000',
      }).toString(),
    });
    expect(badTokenRes.status).toBe(400);

    // Valid verifier succeeds once
    const goodTokenRes = await fetch(`${harness.baseUrl}/oauth/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code,
        redirect_uri: redirectUri,
        client_id,
        code_verifier: verifier,
      }).toString(),
    });
    expect(goodTokenRes.status).toBe(200);

    // Replaying the same authorization code fails
    const replayRes = await fetch(`${harness.baseUrl}/oauth/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'authorization_code',
        code,
        redirect_uri: redirectUri,
        client_id,
        code_verifier: verifier,
      }).toString(),
    });
    expect(replayRes.status).toBe(400);
  });

  it('supports refresh token rotation, rejects reused refresh tokens, and honors token revocation', async () => {
    const { clientId, accessToken, refreshToken } = await performOAuthFlow({
      baseUrl: harness.baseUrl,
      userId: 'user-rotate',
    });

    const refreshRes = await fetch(`${harness.baseUrl}/oauth/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'refresh_token',
        refresh_token: refreshToken,
        client_id: clientId,
      }).toString(),
    });
    expect(refreshRes.status).toBe(200);
    const rotated = (await refreshRes.json()) as {
      access_token: string;
      refresh_token: string;
    };
    expect(rotated.access_token).not.toBe(accessToken);

    // Reusing old refresh token must fail and revoke family
    const reuseRes = await fetch(`${harness.baseUrl}/oauth/token`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'refresh_token',
        refresh_token: refreshToken,
        client_id: clientId,
      }).toString(),
    });
    expect(reuseRes.status).toBe(400);

    // Explicit revocation blocks access token on /mcp
    const revokeRes = await fetch(`${harness.baseUrl}/oauth/revoke`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token: rotated.access_token }),
    });
    expect(revokeRes.status).toBe(200);

    const mcpRes = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${rotated.access_token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list' }),
    });
    expect(mcpRes.status).toBe(401);
  });

  it('rejects expired access tokens', async () => {
    const config = getConfig();
    const expiredToken = signPayload(
      {
        typ: 'access',
        jti: 'at_expired',
        sub: 'user-expired',
        clientId: 'cli_test',
        scope: 'txtpad:read txtpad:write',
        iat: 1000,
        exp: Math.floor(Date.now() / 1000) - 60,
      },
      config.authSecret,
    );

    const res = await fetch(`${harness.baseUrl}/mcp`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${expiredToken}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list' }),
    });
    expect(res.status).toBe(401);
  });
});
