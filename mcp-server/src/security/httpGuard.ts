import { getConfig } from '../utils/config.js';
import { getStateStore } from '../utils/store.js';

export const STANDARD_CORS_HEADERS: Record<string, string> = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS',
  'Access-Control-Allow-Headers':
    'Authorization, Content-Type, Accept, Mcp-Session-Id, Mcp-Protocol-Version, Last-Event-ID, X-Request-Nonce, X-TxtPad-Device-Token',
  'Access-Control-Expose-Headers': 'Mcp-Session-Id, X-RateLimit-Limit, X-RateLimit-Remaining',
  'Access-Control-Max-Age': '86400',
};

export function withSecurityHeaders(
  response: Response,
  extraHeaders: Record<string, string> = {},
): Response {
  const headers = new Headers(response.headers);
  for (const [k, v] of Object.entries(STANDARD_CORS_HEADERS)) {
    if (!headers.has(k)) {
      headers.set(k, v);
    }
  }
  headers.set('X-Content-Type-Options', 'nosniff');
  headers.set('X-Frame-Options', 'DENY');
  headers.set('Referrer-Policy', 'no-referrer');
  for (const [k, v] of Object.entries(extraHeaders)) {
    headers.set(k, v);
  }

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}

export function corsPreflightResponse(): Response {
  return new Response(null, {
    status: 204,
    headers: STANDARD_CORS_HEADERS,
  });
}

export function jsonResponse(
  data: unknown,
  status = 200,
  extraHeaders: Record<string, string> = {},
): Response {
  return withSecurityHeaders(
    new Response(JSON.stringify(data), {
      status,
      headers: {
        'Content-Type': 'application/json; charset=utf-8',
        'Cache-Control': 'no-store',
      },
    }),
    extraHeaders,
  );
}

export function enforceHttpsIfProduction(req: Request): Response | null {
  const config = getConfig();
  if (config.allowInsecureHttp) {
    return null;
  }

  const forwardedProto = req.headers.get('x-forwarded-proto')?.split(',')[0]?.trim().toLowerCase();
  const parsedUrl = new URL(req.url);
  const proto = forwardedProto || parsedUrl.protocol.replace(':', '').toLowerCase();
  const host = (req.headers.get('x-forwarded-host') || parsedUrl.host).toLowerCase();

  const isLocalHost =
    host.startsWith('localhost') ||
    host.startsWith('127.0.0.1') ||
    host.startsWith('[::1]');

  if (proto !== 'https' && !isLocalHost) {
    return jsonResponse(
      {
        error: 'https_required',
        error_description: 'HTTPS is required in production.',
      },
      400,
    );
  }
  return null;
}

/**
 * Prevents replay attacks when clients include an explicit X-Request-Nonce header.
 */
export async function checkReplayNonce(
  scope: string,
  nonce: string | null,
  ttlSeconds = 300,
): Promise<boolean> {
  if (!nonce) {
    return true;
  }
  if (nonce.length < 8 || nonce.length > 128) {
    return false;
  }
  const store = getStateStore();
  return store.setIfAbsent(`nonce:${scope}:${nonce}`, true, ttlSeconds);
}

export function getPublicOriginFromRequest(req: Request): string {
  const config = getConfig();
  if (config.publicBaseUrl) {
    return config.publicBaseUrl.replace(/\/+$/, '');
  }
  const forwardedHost = req.headers.get('x-forwarded-host')?.split(',')[0]?.trim();
  const forwardedProto = req.headers.get('x-forwarded-proto')?.split(',')[0]?.trim();
  if (forwardedHost) {
    return `${forwardedProto || 'https'}://${forwardedHost}`;
  }
  return new URL(req.url).origin;
}
