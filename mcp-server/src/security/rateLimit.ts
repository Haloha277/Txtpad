import { getConfig } from '../utils/config.js';
import { getStateStore } from '../utils/store.js';

export interface RateLimitResult {
  allowed: boolean;
  limit: number;
  remaining: number;
  resetAfterSeconds: number;
}

export function extractClientIp(req: Request): string {
  const forwardedFor = req.headers.get('x-forwarded-for');
  if (forwardedFor) {
    const first = forwardedFor.split(',')[0]?.trim();
    if (first) return first;
  }
  const realIp = req.headers.get('x-real-ip')?.trim();
  if (realIp) return realIp;
  return 'local-client';
}

export async function checkRateLimit(
  bucketKey: string,
  customMaxRequests?: number,
): Promise<RateLimitResult> {
  const config = getConfig();
  const windowSeconds = Math.max(1, Math.ceil(config.rateLimitWindowMs / 1000));
  const limit = customMaxRequests ?? config.rateLimitMaxRequests;
  const store = getStateStore();

  const windowSlot = Math.floor(Date.now() / (windowSeconds * 1000));
  const key = `ratelimit:${bucketKey}:${windowSlot}`;
  const count = await store.increment(key, windowSeconds);

  return {
    allowed: count <= limit,
    limit,
    remaining: Math.max(0, limit - count),
    resetAfterSeconds: windowSeconds,
  };
}
