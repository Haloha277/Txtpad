import test from "node:test";
import assert from "node:assert/strict";
import { createPairingCode, createSecret, hashSecret, constantTimeEqual } from "../src/security.mjs";

test("pairing codes are 8 uppercase hexadecimal characters", () => {
  const code = createPairingCode();
  assert.match(code, /^[A-F0-9]{8}$/);
});

test("device and client secrets are high-entropy URL-safe tokens", () => {
  const token = createSecret(32);
  assert.match(token, /^[A-Za-z0-9_-]{43}$/);
  assert.equal(token.length, 43);
});

test("secret hashes are deterministic and do not equal the raw secret", () => {
  const token = createSecret();
  assert.equal(hashSecret(token), hashSecret(token));
  assert.notEqual(hashSecret(token), token);
});

test("constant-time comparison accepts only identical values", () => {
  assert.equal(constantTimeEqual("same-token", "same-token"), true);
  assert.equal(constantTimeEqual("same-token", "other-token"), false);
  assert.equal(constantTimeEqual("short", "longer"), false);
});
