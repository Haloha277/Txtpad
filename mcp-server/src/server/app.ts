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

export function handleHealth(): Response {
  const config = getConfig();
  const bridge = getRemoteBridge();

  return jsonResponse({
    status: 'ok',
    service: 'txtpad-mcp-server',
    version: '1.0.0',
    transport: 'streamable-http',
    bridgeTransport: bridge.getTransportMode(),
    persistence:
      config.upstashRedisRestUrl && config.upstashRedisRestToken
        ? 'upstash-redis'
        : 'in-memory-ephemeral',
    authSecretConfigured: !config.usingEphemeralSecret,
    timestamp: new Date().toISOString(),
  });
}

export async function handleAppRequest(req: Request): Promise<Response> {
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
    return handleHealth();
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
    return handleClientRegistration(req);
  }
  if (path === '/oauth/authorize' || path === '/api/oauth/authorize') {
    return handleAuthorize(req);
  }
  if (path === '/oauth/token' || path === '/api/oauth/token') {
    return handleToken(req);
  }
  if (path === '/oauth/revoke' || path === '/api/oauth/revoke') {
    return handleRevoke(req);
  }

  // Android Remote Bridge Endpoints
  if (path === '/api/bridge/pair' || path === '/bridge/pair') {
    return handleBridgePair(req);
  }
  if (path === '/api/bridge/heartbeat' || path === '/bridge/heartbeat') {
    return handleBridgeHeartbeat(req);
  }
  if (path === '/api/bridge/commands' || path === '/bridge/commands') {
    return handleBridgePollCommands(req);
  }
  if (path === '/api/bridge/responses' || path === '/bridge/responses') {
    return handleBridgeSubmitResponse(req);
  }
  if (path === '/api/bridge/status' || path === '/bridge/status') {
    return handleBridgeStatus(req);
  }

  // Primary MCP Streamable HTTP Endpoint
  if (path === '/mcp' || path === '/api/mcp') {
    return handleMcpRequest(req);
  }

  return jsonResponse(
    {
      error: 'not_found',
      message: `No route matched ${req.method} ${path}`,
    },
    404,
  );
}
