import { createHash, createHmac, randomBytes, randomUUID, timingSafeEqual } from 'node:crypto';

export function generateId(prefix = ''): string {
  const id = randomUUID().replace(/-/g, '');
  return prefix ? `${prefix}_${id}` : id;
}

export function generateSecret(byteLength = 32): string {
  return randomBytes(byteLength).toString('base64url');
}

export function sha256Base64Url(input: string): string {
  return createHash('sha256').update(input, 'utf8').digest('base64url');
}

export function sha256Hex(input: string): string {
  return createHash('sha256').update(input, 'utf8').digest('hex');
}

export function safeEqual(a: string, b: string): boolean {
  const bufA = Buffer.from(a, 'utf8');
  const bufB = Buffer.from(b, 'utf8');
  if (bufA.length !== bufB.length) {
    return false;
  }
  return timingSafeEqual(bufA, bufB);
}

/**
 * Verifies OAuth 2.1 PKCE S256 code_verifier against stored code_challenge.
 */
export function verifyPkceS256(codeVerifier: string, expectedChallenge: string): boolean {
  // RFC 7636: code_verifier length 43..128 unreserved chars
  if (!/^[A-Za-z0-9\-._~]{43,128}$/.test(codeVerifier)) {
    return false;
  }
  const computed = sha256Base64Url(codeVerifier);
  return safeEqual(computed, expectedChallenge);
}

export function signPayload<T extends object>(payload: T, secret: string): string {
  const encodedPayload = Buffer.from(JSON.stringify(payload), 'utf8').toString('base64url');
  const signature = createHmac('sha256', secret)
    .update(encodedPayload, 'utf8')
    .digest('base64url');
  return `${encodedPayload}.${signature}`;
}

export function verifySignedPayload<T extends object>(
  token: string,
  secret: string,
): T | null {
  const dotIndex = token.indexOf('.');
  if (dotIndex <= 0 || dotIndex === token.length - 1) {
    return null;
  }
  const encodedPayload = token.slice(0, dotIndex);
  const providedSig = token.slice(dotIndex + 1);
  if (!encodedPayload || !providedSig) {
    return null;
  }
  const expectedSig = createHmac('sha256', secret)
    .update(encodedPayload, 'utf8')
    .digest('base64url');

  if (!safeEqual(providedSig, expectedSig)) {
    return null;
  }

  try {
    const json = Buffer.from(encodedPayload, 'base64url').toString('utf8');
    return JSON.parse(json) as T;
  } catch {
    return null;
  }
}
