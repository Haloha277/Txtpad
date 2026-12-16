import {
  handleAuthorizationServerMetadata,
  handleAuthorize,
  handleClientRegistration,
  handleProtectedResourceMetadata,
  handleRevoke,
  handleToken,
} from '../auth/oauth.js';
import { getRemoteBridge } from '../bridge/commandBus.js';
import {
  handleBridgeHeartbeat,
  handleBridgePair,
  handleBridgePollCommands,
  handleBridgeStatus,
  handleBridgeSubmitResponse,
} from '../bridge/httpRoutes.js';
import { handleMcpRequest } from '../mcp/handler.js';
import {
  corsPreflightResponse,
  enforceHttpsIfProduction,
  jsonResponse,
} from '../security/httpGuard.js';
import { getConfig } from '../utils/config.js';
import { getPersistenceDiagnostics, getStateStore } from '../utils/store.js';

export async function handleHealth(req?: Request): Promise<Response> {
  const config = getConfig();
  const bridge = getRemoteBridge();

  if (req) {
    const url = new URL(req.url);
    if (url.searchParams.get('checkRedis') === '1') {
      await getStateStore().set('__txtpad_health_probe__', { ts: Date.now() }, 10);
    }
  }

  const persistence = getPersistenceDiagnostics();

  return jsonResponse({
    status: 'ok',
    service: 'txtpad-mcp-server',
    version: '1.0.0',
    transport: 'streamable-http',
    bridgeTransport: bridge.getTransportMode(),
    persistence: persistence.mode,
    ...(persistence.lastError ? { redisWarning: persistence.lastError } : {}),
    authSecretConfigured: !config.usingEphemeralSecret,
    timestamp: new Date().toISOString(),
  });
}

export async function handleAppRequest(req: Request): Promise<Response> {
  try {
    if (req.method === 'OPTIONS') {
      return corsPreflightResponse();
    }

    const httpsError = enforceHttpsIfProduction(req);
    if (httpsError) {
      return httpsError;
    }

    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';

    // Root / Health
    if (path === '/' || path === '/health' || path === '/api/health') {
      return await handleHealth(req);
    }

    // OAuth 2.1 Discovery (RFC 8414 & RFC 9728)
    if (
      path === '/.well-known/oauth-authorization-server' ||
      path === '/api/well-known/oauth-authorization-server'
    ) {
      return handleAuthorizationServerMetadata(req);
    }

    if (
      path === '/.well-known/oauth-protected-resource' ||
      path === '/.well-known/oauth-protected-resource/mcp' ||
      path === '/api/well-known/oauth-protected-resource'
    ) {
      return handleProtectedResourceMetadata(req);
    }

    // OAuth 2.1 Endpoints
    if (path === '/oauth/register' || path === '/api/oauth/register') {
      return await handleClientRegistration(req);
    }
    if (path === '/oauth/authorize' || path === '/api/oauth/authorize') {
      return await handleAuthorize(req);
    }
    if (path === '/oauth/token' || path === '/api/oauth/token') {
      return await handleToken(req);
    }
    if (path === '/oauth/revoke' || path === '/api/oauth/revoke') {
      return await handleRevoke(req);
    }

    // Android Remote Bridge Endpoints
    if (path === '/api/bridge/pair' || path === '/bridge/pair') {
      return await handleBridgePair(req);
    }
    if (path === '/api/bridge/heartbeat' || path === '/bridge/heartbeat') {
      return await handleBridgeHeartbeat(req);
    }
    if (path === '/api/bridge/commands' || path === '/bridge/commands') {
      return await handleBridgePollCommands(req);
    }
    if (path === '/api/bridge/responses' || path === '/bridge/responses') {
      return await handleBridgeSubmitResponse(req);
    }
    if (path === '/api/bridge/status' || path === '/bridge/status') {
      return await handleBridgeStatus(req);
    }

    // Primary MCP Streamable HTTP Endpoint
    if (path === '/mcp' || path === '/api/mcp') {
      return await handleMcpRequest(req);
    }

    return jsonResponse(
      {
        error: 'not_found',
        message: `No route matched ${req.method} ${path}`,
      },
      404,
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Unexpected server error.';
    console.error('[txtpad-app] Unhandled request error:', message);
    return jsonResponse(
      {
        error: 'internal_error',
        message,
      },
      500,
    );
  }
}
