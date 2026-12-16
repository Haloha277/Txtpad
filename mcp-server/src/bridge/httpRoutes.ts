import { checkRateLimit, extractClientIp } from '../security/rateLimit.js';
import { checkReplayNonce, jsonResponse } from '../security/httpGuard.js';
import { verifyMcpBearerToken } from '../auth/oauth.js';
import { getPersistenceDiagnostics } from '../utils/store.js';
import { getRemoteBridge } from './commandBus.js';
import {
  BridgeError,
  bridgeResponsePayloadSchema,
  heartbeatSchema,
  pairDeviceSchema,
} from './types.js';

function getDeviceTokenFromRequest(req: Request): string | null {
  return (
    req.headers.get('x-txtpad-device-token') ??
    req.headers.get('authorization')
  );
}

/**
 * POST /api/bridge/pair
 * Pairs an Android TxtPad device to a userId and returns a signed device credential.
 */
export async function handleBridgePair(req: Request): Promise<Response> {
  if (req.method !== 'POST') {
    return jsonResponse({ error: 'method_not_allowed' }, 405);
  }

  const ip = extractClientIp(req);
  const rl = await checkRateLimit(`bridge_pair:${ip}`, 30);
  if (!rl.allowed) {
    return jsonResponse({ error: 'too_many_requests' }, 429);
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: 'invalid_json', message: 'Request body must be valid JSON.' }, 400);
  }

  const parsed = pairDeviceSchema.safeParse(body);
  if (!parsed.success) {
    return jsonResponse(
      {
        error: 'validation_error',
        message: parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; '),
      },
      400,
    );
  }

  // If caller sends an OAuth Bearer token, verify userId ownership matches token sub.
  const authHeader = req.headers.get('authorization');
  if (authHeader?.toLowerCase().startsWith('bearer ') && !authHeader.includes('tp_dev_')) {
    const authInfo = await verifyMcpBearerToken(req, authHeader.slice(7).trim());
    if (!authInfo) {
      return jsonResponse({ error: 'unauthorized', message: 'Invalid OAuth bearer token.' }, 401);
    }
    const tokenUserId = authInfo.extra?.userId;
    if (typeof tokenUserId === 'string' && tokenUserId !== parsed.data.userId) {
      return jsonResponse(
        { error: 'forbidden', message: 'Cannot pair device for a different userId.' },
        403,
      );
    }
  }

  const bridge = getRemoteBridge();
  const result = await bridge.pairDevice(parsed.data);
  const persistence = getPersistenceDiagnostics();
  return jsonResponse({ ...result, persistence: persistence.mode }, 201);
}

/**
 * POST /api/bridge/heartbeat
 * Outbound device heartbeat keeping the Android device marked online.
 */
export async function handleBridgeHeartbeat(req: Request): Promise<Response> {
  if (req.method !== 'POST') {
    return jsonResponse({ error: 'method_not_allowed' }, 405);
  }

  const bridge = getRemoteBridge();
  const device = bridge.verifyDeviceToken(getDeviceTokenFromRequest(req));
  if (!device) {
    return jsonResponse({ error: 'unauthorized', message: 'Valid device token required.' }, 401);
  }

  let appVersion: string | undefined;
  const contentLength = req.headers.get('content-length');
  if (contentLength !== '0') {
    try {
      const text = await req.text();
      if (text.trim()) {
        const parsed = heartbeatSchema.safeParse(JSON.parse(text));
        if (!parsed.success) {
          return jsonResponse({ error: 'validation_error' }, 400);
        }
        appVersion = parsed.data.appVersion;
      }
    } catch {
      return jsonResponse({ error: 'invalid_json' }, 400);
    }
  }

  const status = await bridge.recordHeartbeat(device, appVersion);
  return jsonResponse({ status, serverTime: Date.now() }, 200);
}

/**
 * GET /api/bridge/commands?waitMs=10000
 * Outbound long-poll endpoint called by Android TxtPad to claim queued MCP commands.
 */
export async function handleBridgePollCommands(req: Request): Promise<Response> {
  if (req.method !== 'GET') {
    return jsonResponse({ error: 'method_not_allowed' }, 405);
  }

  const bridge = getRemoteBridge();
  const device = bridge.verifyDeviceToken(getDeviceTokenFromRequest(req));
  if (!device) {
    return jsonResponse({ error: 'unauthorized', message: 'Valid device token required.' }, 401);
  }

  const url = new URL(req.url);
  const rawWait = Number.parseInt(url.searchParams.get('waitMs') ?? '0', 10);
  const waitMs = Number.isFinite(rawWait) && rawWait > 0 ? rawWait : 0;
  const appVersion = url.searchParams.get('appVersion') ?? undefined;

  const commands = await bridge.pollPendingCommands(device, waitMs, appVersion);
  const persistence = getPersistenceDiagnostics();
  return jsonResponse({
    serverTime: Date.now(),
    deviceId: device.deviceId,
    persistence: persistence.mode,
    commands,
  });
}

/**
 * POST /api/bridge/responses
 * Android TxtPad submits local document execution results back to the server.
 */
export async function handleBridgeSubmitResponse(req: Request): Promise<Response> {
  if (req.method !== 'POST') {
    return jsonResponse({ error: 'method_not_allowed' }, 405);
  }

  const bridge = getRemoteBridge();
  const device = bridge.verifyDeviceToken(getDeviceTokenFromRequest(req));
  if (!device) {
    return jsonResponse({ error: 'unauthorized', message: 'Valid device token required.' }, 401);
  }

  const nonceOk = await checkReplayNonce(
    `bridge_res:${device.deviceId}`,
    req.headers.get('x-request-nonce'),
  );
  if (!nonceOk) {
    return jsonResponse({ error: 'replay_detected', message: 'Duplicate X-Request-Nonce.' }, 409);
  }

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: 'invalid_json' }, 400);
  }

  const parsed = bridgeResponsePayloadSchema.safeParse(body);
  if (!parsed.success) {
    return jsonResponse(
      {
        error: 'validation_error',
        message: parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; '),
      },
      400,
    );
  }

  try {
    await bridge.submitCommandResponse(device, parsed.data);
    return jsonResponse({ accepted: true, requestId: parsed.data.requestId }, 200);
  } catch (err) {
    if (err instanceof BridgeError) {
      return jsonResponse(
        { error: err.code, message: err.message },
        err.httpStatus,
      );
    }
    throw err;
  }
}

/**
 * GET /api/bridge/status
 * Checks current device bridge status for authenticated OAuth user or paired device.
 */
export async function handleBridgeStatus(req: Request): Promise<Response> {
  if (req.method !== 'GET') {
    return jsonResponse({ error: 'method_not_allowed' }, 405);
  }

  const bridge = getRemoteBridge();
  const device = bridge.verifyDeviceToken(getDeviceTokenFromRequest(req));
  let userId: string | undefined = device?.userId;

  if (!userId) {
    const authHeader = req.headers.get('authorization');
    const bearer = authHeader?.toLowerCase().startsWith('bearer ')
      ? authHeader.slice(7).trim()
      : undefined;
    const authInfo = await verifyMcpBearerToken(req, bearer);
    if (!authInfo || typeof authInfo.extra?.userId !== 'string') {
      return jsonResponse({ error: 'unauthorized' }, 401);
    }
    userId = authInfo.extra.userId;
  }

  const status = await bridge.getDeviceStatus(userId);
  return jsonResponse({
    transportMode: bridge.getTransportMode(),
    paired: Boolean(status),
    device: status,
  });
}
