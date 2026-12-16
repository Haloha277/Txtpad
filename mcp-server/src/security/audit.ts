import { getStateStore } from '../utils/store.js';
import { sha256Hex } from './crypto.js';

export type AuditOutcome = 'success' | 'error' | 'denied';

export interface AuditMetadataEntry {
  timestamp: string;
  event: string;
  actorHash?: string;
  clientId?: string;
  requestId?: string;
  outcome: AuditOutcome;
  errorCode?: string;
}

/**
 * Records strictly metadata-only audit events.
 * Document filenames, document text contents, OAuth tokens, and secrets are NEVER logged or stored.
 */
export async function recordAuditEvent(params: {
  event: string;
  userId?: string;
  clientId?: string;
  requestId?: string;
  outcome: AuditOutcome;
  errorCode?: string;
}): Promise<void> {
  const entry: AuditMetadataEntry = {
    timestamp: new Date().toISOString(),
    event: params.event,
    actorHash: params.userId ? sha256Hex(params.userId).slice(0, 16) : undefined,
    clientId: params.clientId,
    requestId: params.requestId,
    outcome: params.outcome,
    errorCode: params.errorCode,
  };

  try {
    const store = getStateStore();
    await store.pushToList('audit:metadata', entry, 200, 86_400);
  } catch {
    // Audit logging must never crash primary request flow.
  }
}

export async function getRecentAuditEvents(): Promise<AuditMetadataEntry[]> {
  const store = getStateStore();
  return store.getList<AuditMetadataEntry>('audit:metadata');
}
