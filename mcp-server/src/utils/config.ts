import { createHash, randomBytes } from 'node:crypto';

export interface AppConfig {
  nodeEnv: string;
  isProduction: boolean;
  authSecret: string;
  usingEphemeralSecret: boolean;
  allowInsecureHttp: boolean;
  publicBaseUrl?: string;
  upstashRedisRestUrl?: string;
  upstashRedisRestToken?: string;
  upstashConfigWarning?: string;
  accessTokenTtlSeconds: number;
  refreshTokenTtlSeconds: number;
  authCodeTtlSeconds: number;
  sessionTtlSeconds: number;
  deviceOfflineTtlMs: number;
  bridgeTimeoutMs: number;
  bridgePollMaxWaitMs: number;
  bridgeMaxRetries: number;
  rateLimitWindowMs: number;
  rateLimitMaxRequests: number;
  maxDocumentChars: number;
}

const EPHEMERAL_FALLBACK_KEY = '__txtpad_mcp_ephemeral_secret__';

function getOrCreateFallbackSecret(): string {
  const globalObj = globalThis as Record<string, unknown>;
  const existing = globalObj[EPHEMERAL_FALLBACK_KEY];
  if (typeof existing === 'string' && existing.length >= 32) {
    return existing;
  }

  // Deterministic across workers of the same Vercel deployment if VERCEL_DEPLOYMENT_ID exists,
  // otherwise cryptographically random for local/single-process runs (zero manual env vars required).
  const deploymentSeed = process.env.VERCEL_DEPLOYMENT_ID || process.env.VERCEL_URL;
  const secret = deploymentSeed
    ? createHash('sha256')
        .update(`txtpad-mcp-deployment-secret:${deploymentSeed}:${process.env.VERCEL_PROJECT_ID ?? 'default'}`)
        .digest('hex')
    : randomBytes(32).toString('hex');

  globalObj[EPHEMERAL_FALLBACK_KEY] = secret;
  return secret;
}

function cleanEnvValue(raw: string | undefined): string | undefined {
  if (!raw) return undefined;
  let cleaned = raw.trim();
  // Strip accidental surrounding quotes from dashboard paste.
  if (
    (cleaned.startsWith('"') && cleaned.endsWith('"')) ||
    (cleaned.startsWith("'") && cleaned.endsWith("'"))
  ) {
    cleaned = cleaned.slice(1, -1).trim();
  }
  return cleaned.length > 0 ? cleaned : undefined;
}

function normalizeUpstashRestConfig(): {
  url?: string;
  token?: string;
  warning?: string;
} {
  const rawUrl =
    cleanEnvValue(process.env.UPSTASH_REDIS_REST_URL) ??
    cleanEnvValue(process.env.KV_REST_API_URL);
  const rawToken =
    cleanEnvValue(process.env.UPSTASH_REDIS_REST_TOKEN) ??
    cleanEnvValue(process.env.KV_REST_API_TOKEN);

  if (!rawUrl || !rawToken) {
    return {};
  }

  const candidateUrl = rawUrl.replace(/\/+$/, '');
  try {
    const parsed = new URL(candidateUrl);
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') {
      return {
        warning: `Invalid UPSTASH_REDIS_REST_URL protocol (${parsed.protocol}); expected https:// Upstash REST URL, not redis://.`,
      };
    }
    return {
      url: candidateUrl,
      token: rawToken,
    };
  } catch {
    return {
      warning: 'Invalid UPSTASH_REDIS_REST_URL format; expected https://<endpoint>.upstash.io.',
    };
  }
}

function parsePositiveInt(raw: string | undefined, fallback: number): number {
  if (!raw) return fallback;
  const parsed = Number.parseInt(raw, 10);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
}

export function getConfig(): AppConfig {
  const nodeEnv = process.env.NODE_ENV ?? 'development';
  const isProduction = nodeEnv === 'production' || process.env.VERCEL === '1';
  const configuredSecret = cleanEnvValue(process.env.TXTPAD_AUTH_SECRET);
  const usingEphemeralSecret = !configuredSecret || configuredSecret.length < 16;
  const upstash = normalizeUpstashRestConfig();

  return {
    nodeEnv,
    isProduction,
    authSecret: !usingEphemeralSecret ? configuredSecret : getOrCreateFallbackSecret(),
    usingEphemeralSecret,
    allowInsecureHttp:
      process.env.ALLOW_INSECURE_HTTP === 'true' || !isProduction,
    publicBaseUrl: cleanEnvValue(process.env.PUBLIC_BASE_URL)?.replace(/\/+$/, ''),
    upstashRedisRestUrl: upstash.url,
    upstashRedisRestToken: upstash.token,
    upstashConfigWarning: upstash.warning,
    accessTokenTtlSeconds: parsePositiveInt(process.env.ACCESS_TOKEN_TTL_SECONDS, 3600),
    refreshTokenTtlSeconds: parsePositiveInt(process.env.REFRESH_TOKEN_TTL_SECONDS, 30 * 24 * 3600),
    authCodeTtlSeconds: parsePositiveInt(process.env.AUTH_CODE_TTL_SECONDS, 300),
    sessionTtlSeconds: parsePositiveInt(process.env.MCP_SESSION_TTL_SECONDS, 3600),
    deviceOfflineTtlMs: parsePositiveInt(process.env.DEVICE_OFFLINE_TTL_MS, 45_000),
    bridgeTimeoutMs: parsePositiveInt(process.env.BRIDGE_TIMEOUT_MS, 15_000),
    bridgePollMaxWaitMs: parsePositiveInt(process.env.BRIDGE_POLL_MAX_WAIT_MS, 12_000),
    bridgeMaxRetries: parsePositiveInt(process.env.BRIDGE_MAX_RETRIES, 1),
    rateLimitWindowMs: parsePositiveInt(process.env.RATE_LIMIT_WINDOW_MS, 60_000),
    rateLimitMaxRequests: parsePositiveInt(process.env.RATE_LIMIT_MAX_REQUESTS, 120),
    maxDocumentChars: parsePositiveInt(process.env.MAX_DOCUMENT_CHARS, 500_000),
  };
}
