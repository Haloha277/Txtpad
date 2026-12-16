import { EventEmitter } from 'node:events';
import { getConfig } from '../utils/config.js';
import { getStateStore } from '../utils/store.js';
import {
  generateId,
  signPayload,
  verifySignedPayload,
} from '../security/crypto.js';
import { recordAuditEvent } from '../security/audit.js';
import {
  type BridgeAction,
  type BridgeCommandEnvelope,
  BridgeError,
  type BridgeResponsePayload,
  type DeviceStatusRecord,
  type DeviceTokenPayload,
} from './types.js';

export interface BridgeTransport {
  readonly mode: 'vercel-http-queue' | 'external-ws-relay';
  enqueueCommand(command: BridgeCommandEnvelope): Promise<void>;
  waitForResponse(
    requestId: string,
    timeoutMs: number,
  ): Promise<BridgeResponsePayload>;
}

const BRIDGE_EVENTS_KEY = '__txtpad_bridge_events__';

function getBridgeEvents(): EventEmitter {
  const globalObj = globalThis as Record<string, unknown>;
  const existing = globalObj[BRIDGE_EVENTS_KEY] as EventEmitter | undefined;
  if (existing) return existing;
  const emitter = new EventEmitter();
  emitter.setMaxListeners(500);
  globalObj[BRIDGE_EVENTS_KEY] = emitter;
  return emitter;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Vercel-compatible HTTP command queue + long-poll relay transport.
 * Android maintains only outbound HTTPS calls; zero public ports or device IPs required.
 */
export class HttpQueueBridgeTransport implements BridgeTransport {
  readonly mode = 'vercel-http-queue' as const;

  async enqueueCommand(command: BridgeCommandEnvelope): Promise<void> {
    const store = getStateStore();
    const queueKey = `bridge:queue:${command.userId}:${command.deviceId}`;
    const existingIds = (await store.get<string[]>(queueKey)) ?? [];
    existingIds.push(command.requestId);

    const ttlSec = Math.max(60, Math.ceil((command.expiresAt - Date.now()) / 1000) + 30);
    await store.set(`bridge:cmd:${command.requestId}`, command, ttlSec);
    await store.set(queueKey, existingIds, ttlSec);

    getBridgeEvents().emit(`cmd:${command.userId}:${command.deviceId}`);
  }

  async waitForResponse(
    requestId: string,
    timeoutMs: number,
  ): Promise<BridgeResponsePayload> {
    const store = getStateStore();
    const responseKey = `bridge:res:${requestId}`;
    const events = getBridgeEvents();
    const eventName = `res:${requestId}`;
    const deadline = Date.now() + timeoutMs;

    const immediate = await store.get<BridgeResponsePayload>(responseKey);
    if (immediate) {
      await store.delete(responseKey);
      return immediate;
    }

    return new Promise<BridgeResponsePayload>((resolve, reject) => {
      let settled = false;
      let pollTimer: NodeJS.Timeout | undefined;
      let timeoutTimer: NodeJS.Timeout | undefined;

      const cleanup = () => {
        if (pollTimer) clearInterval(pollTimer);
        if (timeoutTimer) clearTimeout(timeoutTimer);
        events.off(eventName, onEvent);
      };

      const tryCheckStore = async () => {
        if (settled) return;
        const payload = await store.get<BridgeResponsePayload>(responseKey);
        if (payload && !settled) {
          settled = true;
          cleanup();
          await store.delete(responseKey);
          resolve(payload);
        } else if (Date.now() >= deadline && !settled) {
          settled = true;
          cleanup();
          reject(
            new BridgeError(
              'BRIDGE_TIMEOUT',
              `Timed out waiting for TxtPad Android device response after ${timeoutMs}ms.`,
              504,
              true,
            ),
          );
        }
      };

      const onEvent = () => {
        void tryCheckStore();
      };

      events.on(eventName, onEvent);

      // Periodic fallback check covers multi-instance / Redis delivery across lambdas.
      pollTimer = setInterval(() => {
        void tryCheckStore();
      }, 150);

      timeoutTimer = setTimeout(() => {
        if (!settled) {
          settled = true;
          cleanup();
          reject(
            new BridgeError(
              'BRIDGE_TIMEOUT',
              `Timed out waiting for TxtPad Android device response after ${timeoutMs}ms.`,
              504,
              true,
            ),
          );
        }
      }, timeoutMs);
    });
  }
}

export class RemoteBridgeService {
  constructor(
    private readonly transport: BridgeTransport = new HttpQueueBridgeTransport(),
  ) {}

  getTransportMode(): BridgeTransport['mode'] {
    return this.transport.mode;
  }

  /**
   * Issues a signed device bridge token and registers an active device slot for the user.
   */
  async pairDevice(params: {
    userId: string;
    deviceId: string;
    deviceName: string;
    appVersion?: string;
  }): Promise<{
    deviceToken: string;
    expiresIn: number;
    device: DeviceStatusRecord;
  }> {
    const config = getConfig();
    const store = getStateStore();
    const nowMs = Date.now();
    const nowSec = Math.floor(nowMs / 1000);
    const ttlSeconds = 90 * 24 * 3600;

    const tokenPayload: DeviceTokenPayload = {
      typ: 'device',
      jti: generateId('dev'),
      userId: params.userId,
      deviceId: params.deviceId,
      deviceName: params.deviceName,
      iat: nowSec,
      exp: nowSec + ttlSeconds,
    };

    const deviceToken = `tp_dev_${signPayload(tokenPayload, config.authSecret)}`;
    const record: DeviceStatusRecord = {
      userId: params.userId,
      deviceId: params.deviceId,
      deviceName: params.deviceName,
      appVersion: params.appVersion,
      pairedAt: nowMs,
      lastHeartbeatAt: nowMs,
      online: true,
    };

    await store.set(`bridge:active_device:${params.userId}`, record, 86_400);
    await store.set(
      `bridge:device:${params.userId}:${params.deviceId}`,
      record,
      86_400,
    );

    await recordAuditEvent({
      event: 'bridge.device_paired',
      userId: params.userId,
      outcome: 'success',
    });

    return {
      deviceToken,
      expiresIn: ttlSeconds,
      device: record,
    };
  }

  verifyDeviceToken(rawToken?: string | null): DeviceTokenPayload | null {
    if (!rawToken) return null;
    const token = rawToken.startsWith('Bearer ') ? rawToken.slice(7).trim() : rawToken.trim();
    if (!token.startsWith('tp_dev_')) return null;

    const config = getConfig();
    const payload = verifySignedPayload<DeviceTokenPayload>(
      token.slice('tp_dev_'.length),
      config.authSecret,
    );
    if (!payload || payload.typ !== 'device') return null;
    if (payload.exp <= Math.floor(Date.now() / 1000)) return null;
    return payload;
  }

  async recordHeartbeat(
    device: DeviceTokenPayload,
    appVersion?: string,
  ): Promise<DeviceStatusRecord> {
    const store = getStateStore();
    const nowMs = Date.now();
    const existing = await store.get<DeviceStatusRecord>(
      `bridge:device:${device.userId}:${device.deviceId}`,
    );

    const record: DeviceStatusRecord = {
      userId: device.userId,
      deviceId: device.deviceId,
      deviceName: device.deviceName,
      appVersion: appVersion ?? existing?.appVersion,
      pairedAt: existing?.pairedAt ?? device.iat * 1000,
      lastHeartbeatAt: nowMs,
      online: true,
    };

    await store.set(
      `bridge:device:${device.userId}:${device.deviceId}`,
      record,
      86_400,
    );
    await store.set(`bridge:active_device:${device.userId}`, record, 86_400);
    return record;
  }

  async markDeviceOffline(userId: string, deviceId: string): Promise<void> {
    const store = getStateStore();
    const existing = await store.get<DeviceStatusRecord>(
      `bridge:device:${userId}:${deviceId}`,
    );
    if (existing) {
      const updated: DeviceStatusRecord = {
        ...existing,
        online: false,
        lastHeartbeatAt: 0,
      };
      await store.set(`bridge:device:${userId}:${deviceId}`, updated, 86_400);
      await store.set(`bridge:active_device:${userId}`, updated, 86_400);
    }
  }

  async getDeviceStatus(userId: string): Promise<DeviceStatusRecord | null> {
    const store = getStateStore();
    const config = getConfig();
    const record = await store.get<DeviceStatusRecord>(
      `bridge:active_device:${userId}`,
    );
    if (!record) return null;

    const isFresh =
      record.online &&
      record.lastHeartbeatAt > 0 &&
      Date.now() - record.lastHeartbeatAt <= config.deviceOfflineTtlMs;

    return {
      ...record,
      online: isFresh,
    };
  }

  /**
   * Called by the Android TxtPad app (outbound HTTPS long-poll) to fetch queued commands.
   */
  async pollPendingCommands(
    device: DeviceTokenPayload,
    waitMs = 0,
    appVersion?: string,
  ): Promise<BridgeCommandEnvelope[]> {
    await this.recordHeartbeat(device, appVersion);
    const store = getStateStore();
    const config = getConfig();
    const clampedWaitMs = Math.max(0, Math.min(waitMs, config.bridgePollMaxWaitMs));
    const queueKey = `bridge:queue:${device.userId}:${device.deviceId}`;

    const drainQueue = async (): Promise<BridgeCommandEnvelope[]> => {
      const ids = (await store.get<string[]>(queueKey)) ?? [];
      if (ids.length === 0) return [];
      await store.delete(queueKey);

      const now = Date.now();
      const commands: BridgeCommandEnvelope[] = [];
      for (const id of ids) {
        const cmd = await store.get<BridgeCommandEnvelope>(`bridge:cmd:${id}`);
        if (cmd && cmd.expiresAt > now) {
          commands.push(cmd);
        }
      }
      return commands;
    };

    const immediate = await drainQueue();
    if (immediate.length > 0 || clampedWaitMs === 0) {
      return immediate;
    }

    const events = getBridgeEvents();
    const eventKey = `cmd:${device.userId}:${device.deviceId}`;
    const deadline = Date.now() + clampedWaitMs;

    while (Date.now() < deadline) {
      await new Promise<void>((resolve) => {
        let done = false;
        const finish = () => {
          if (!done) {
            done = true;
            events.off(eventKey, finish);
            clearTimeout(timer);
            resolve();
          }
        };
        const remaining = Math.max(20, Math.min(250, deadline - Date.now()));
        const timer = setTimeout(finish, remaining);
        events.once(eventKey, finish);
      });

      const found = await drainQueue();
      if (found.length > 0) {
        return found;
      }
    }

    return [];
  }

  /**
   * Called by Android TxtPad app to deliver execution results for a specific requestId.
   */
  async submitCommandResponse(
    device: DeviceTokenPayload,
    payload: BridgeResponsePayload,
  ): Promise<void> {
    const store = getStateStore();

    // Reject duplicate / replayed responses even if the command record was already consumed.
    const alreadyDone = await store.get<boolean>(`bridge:res_done:${payload.requestId}`);
    if (alreadyDone) {
      throw new BridgeError(
        'CONFLICT',
        `Duplicate response rejected for requestId: ${payload.requestId}`,
        409,
      );
    }

    const command = await store.get<BridgeCommandEnvelope>(
      `bridge:cmd:${payload.requestId}`,
    );

    if (!command) {
      throw new BridgeError(
        'NOT_FOUND',
        `Unknown or expired requestId: ${payload.requestId}`,
        404,
      );
    }

    if (
      command.userId !== device.userId ||
      command.deviceId !== device.deviceId
    ) {
      await recordAuditEvent({
        event: 'bridge.response_forbidden',
        userId: device.userId,
        requestId: payload.requestId,
        outcome: 'denied',
        errorCode: 'PERMISSION_DENIED',
      });
      throw new BridgeError(
        'PERMISSION_DENIED',
        'Device is not authorized to respond to this command.',
        403,
      );
    }

    // Atomic claim to reject concurrent duplicate responses for the same requestId.
    const accepted = await store.setIfAbsent(
      `bridge:res_done:${payload.requestId}`,
      true,
      300,
    );
    if (!accepted) {
      throw new BridgeError(
        'CONFLICT',
        `Duplicate response rejected for requestId: ${payload.requestId}`,
        409,
      );
    }

    await store.set(`bridge:res:${payload.requestId}`, payload, 60);
    getBridgeEvents().emit(`res:${payload.requestId}`);
  }

  /**
   * Dispatches an authenticated MCP tool action to the user's online Android device.
   */
  async dispatchCommand<TResult = unknown>(params: {
    userId: string;
    clientId?: string;
    action: BridgeAction;
    payload: Record<string, unknown>;
    idempotencyKey?: string;
    timeoutMs?: number;
  }): Promise<{ requestId: string; data: TResult }> {
    const config = getConfig();
    const store = getStateStore();

    if (params.idempotencyKey) {
      const dedupeKey = `bridge:idemp:${params.userId}:${params.action}:${params.idempotencyKey}`;
      const cached = await store.get<{ requestId: string; data: TResult }>(dedupeKey);
      if (cached) {
        return cached;
      }
    }

    const activeDevice = await this.getDeviceStatus(params.userId);
    if (!activeDevice) {
      await recordAuditEvent({
        event: `bridge.${params.action}`,
        userId: params.userId,
        clientId: params.clientId,
        outcome: 'error',
        errorCode: 'DEVICE_NOT_PAIRED',
      });
      throw new BridgeError(
        'DEVICE_NOT_PAIRED',
        'No TxtPad Android device is paired with this workspace. Pair your TxtPad app first.',
        503,
      );
    }

    if (!activeDevice.online) {
      await recordAuditEvent({
        event: `bridge.${params.action}`,
        userId: params.userId,
        clientId: params.clientId,
        outcome: 'error',
        errorCode: 'DEVICE_OFFLINE',
      });
      throw new BridgeError(
        'DEVICE_OFFLINE',
        'TxtPad Android device is currently offline. Open TxtPad with bridge sync active and retry.',
        503,
      );
    }

    const maxAttempts = 1 + config.bridgeMaxRetries;
    const timeoutMs = params.timeoutMs ?? config.bridgeTimeoutMs;
    let lastError: unknown;

    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      const requestId = generateId('req');
      const now = Date.now();
      const envelope: BridgeCommandEnvelope = {
        requestId,
        userId: params.userId,
        deviceId: activeDevice.deviceId,
        action: params.action,
        payload: params.payload,
        idempotencyKey: params.idempotencyKey,
        createdAt: now,
        expiresAt: now + timeoutMs,
        attempt,
      };

      try {
        await this.transport.enqueueCommand(envelope);
        const response = await this.transport.waitForResponse(requestId, timeoutMs);
        await store.delete(`bridge:cmd:${requestId}`);

        if (!response.ok) {
          const code = response.error?.code ?? 'STORAGE_ERROR';
          const message = response.error?.message ?? 'TxtPad device reported an error.';
          const retryable = response.error?.retryable === true;
          throw new BridgeError(code, message, 400, retryable);
        }

        const result = {
          requestId,
          data: response.data as TResult,
        };

        if (params.idempotencyKey) {
          await store.set(
            `bridge:idemp:${params.userId}:${params.action}:${params.idempotencyKey}`,
            result,
            60,
          );
        }

        await recordAuditEvent({
          event: `bridge.${params.action}`,
          userId: params.userId,
          clientId: params.clientId,
          requestId,
          outcome: 'success',
        });

        return result;
      } catch (err) {
        await store.delete(`bridge:cmd:${requestId}`);
        lastError = err;

        const isRetryable =
          err instanceof BridgeError &&
          err.retryable &&
          attempt < maxAttempts;

        if (isRetryable) {
          // Verify device is still considered online before retrying.
          const refreshed = await this.getDeviceStatus(params.userId);
          if (!refreshed || !refreshed.online) {
            throw new BridgeError(
              'DEVICE_OFFLINE',
              'TxtPad Android connection dropped before retry.',
              503,
            );
          }
          await sleep(100);
          continue;
        }

        const errCode = err instanceof BridgeError ? err.code : 'BRIDGE_DISCONNECTED';
        await recordAuditEvent({
          event: `bridge.${params.action}`,
          userId: params.userId,
          clientId: params.clientId,
          requestId,
          outcome: 'error',
          errorCode: errCode,
        });
        throw err;
      }
    }

    throw lastError instanceof Error
      ? lastError
      : new BridgeError('BRIDGE_DISCONNECTED', 'Bridge dispatch failed.', 502);
  }
}

const GLOBAL_BRIDGE_KEY = '__txtpad_remote_bridge_service__';

export function getRemoteBridge(): RemoteBridgeService {
  const globalObj = globalThis as Record<string, unknown>;
  const existing = globalObj[GLOBAL_BRIDGE_KEY] as RemoteBridgeService | undefined;
  if (existing) return existing;
  const service = new RemoteBridgeService();
  globalObj[GLOBAL_BRIDGE_KEY] = service;
  return service;
}

export function setRemoteBridgeForTests(service: RemoteBridgeService): void {
  const globalObj = globalThis as Record<string, unknown>;
  globalObj[GLOBAL_BRIDGE_KEY] = service;
}
