import crypto from "node:crypto";

export const hashSecret = (value) =>
  crypto.createHash("sha256").update(String(value)).digest("hex");

export const createSecret = (bytes = 32) =>
  crypto.randomBytes(bytes).toString("base64url");

export const createPairingCode = () =>
  crypto.randomBytes(4).toString("hex").toUpperCase();

export const constantTimeEqual = (left, right) => {
  const a = Buffer.from(String(left));
  const b = Buffer.from(String(right));
  return a.length === b.length && crypto.timingSafeEqual(a, b);
};
