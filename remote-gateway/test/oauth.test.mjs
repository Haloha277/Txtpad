import test from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import { Readable } from "node:stream";
import Database from "better-sqlite3";
import { handleOAuth } from "../src/oauth.mjs";
import { createSecret, hashSecret, constantTimeEqual } from "../src/security.mjs";

function makeContext() {
  const db = new Database(":memory:");
  db.exec(`
    CREATE TABLE oauth_clients (client_id TEXT PRIMARY KEY, redirect_uris TEXT NOT NULL, client_name TEXT NOT NULL, created_at INTEGER NOT NULL);
    CREATE TABLE oauth_codes (code_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, redirect_uri TEXT NOT NULL, code_challenge TEXT NOT NULL, device_id TEXT NOT NULL, scopes TEXT NOT NULL, expires_at INTEGER NOT NULL, used_at INTEGER);
    CREATE TABLE oauth_tokens (token_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, device_id TEXT NOT NULL, scopes TEXT NOT NULL, expires_at INTEGER NOT NULL, revoked_at INTEGER);
    CREATE TABLE oauth_refresh_tokens (token_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, device_id TEXT NOT NULL, scopes TEXT NOT NULL, expires_at INTEGER NOT NULL, used_at INTEGER, revoked_at INTEGER);
    CREATE TABLE devices (id TEXT PRIMARY KEY, label TEXT NOT NULL, revoked_at INTEGER);
    INSERT INTO devices(id,label,revoked_at) VALUES('device-1','Test phone',NULL);
  `);
  return {
    db,
    liveDevices: new Map([["device-1", {}]]),
    publicBaseUrl: "https://gateway.example",
    randomToken: createSecret,
    sha: hashSecret,
    constantTimeEqual,
    json(res, status, body, headers = {}) {
      res.writeHead(status, { "content-type": "application/json", ...headers });
      res.end(JSON.stringify(body));
    },
    async readJsonBody(req) {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      return chunks.length ? JSON.parse(Buffer.concat(chunks).toString("utf8")) : {};
    }
  };
}

function makeRequest(method, body = "") {
  const req = Readable.from(body ? [Buffer.from(body)] : []);
  req.method = method;
  req.headers = {};
  return req;
}

function makeResponse() {
  return {
    status: 0, headers: {}, body: "",
    writeHead(status, headers = {}) { this.status = status; this.headers = headers; },
    end(body = "") { this.body = String(body); }
  };
}

async function call(context, method, url, body = "") {
  const req = makeRequest(method, body);
  const res = makeResponse();
  const handled = await handleOAuth(req, res, new URL(url, context.publicBaseUrl), context);
  assert.equal(handled, true);
  return res;
}

test("OAuth authorization code, PKCE, rotating refresh token and revocation", async () => {
  const context = makeContext();
  try {
    const redirectUri = "http://127.0.0.1:43123/callback";
    const registration = await call(context, "POST", "/oauth/register", JSON.stringify({
      client_name: "Test MCP client", redirect_uris: [redirectUri]
    }));
    assert.equal(registration.status, 201);
    const clientId = JSON.parse(registration.body).client_id;

    const verifier = createSecret(32);
    const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
    const authorizeUrl = "/oauth/authorize?" + new URLSearchParams({
      response_type: "code", client_id: clientId, redirect_uri: redirectUri,
      code_challenge: challenge, code_challenge_method: "S256",
      state: "state-value-123456", scope: "documents:read documents:write"
    });
    const consent = await call(context, "GET", authorizeUrl);
    assert.equal(consent.status, 200);
    assert.match(consent.body, /name="consent_id"/);
    assert.doesNotMatch(consent.body, /name="code_challenge"/);
    const consentId = consent.body.match(/name="consent_id" value="([^"]+)"/)[1];

    const approved = await call(context, "POST", "/oauth/authorize",
      new URLSearchParams({ consent_id: consentId, device_id: "device-1", decision: "approve" }).toString());
    assert.equal(approved.status, 302);
    const authorizationCode = new URL(approved.headers.location).searchParams.get("code");
    assert.ok(authorizationCode);

    const token = await call(context, "POST", "/oauth/token", new URLSearchParams({
      grant_type: "authorization_code", client_id: clientId, code: authorizationCode,
      redirect_uri: redirectUri, code_verifier: verifier
    }).toString());
    assert.equal(token.status, 200);
    const issued = JSON.parse(token.body);
    assert.ok(issued.access_token);
    assert.ok(issued.refresh_token);

    const refreshed = await call(context, "POST", "/oauth/token", new URLSearchParams({
      grant_type: "refresh_token", client_id: clientId, refresh_token: issued.refresh_token
    }).toString());
    assert.equal(refreshed.status, 200);
    const rotated = JSON.parse(refreshed.body);
    assert.notEqual(rotated.refresh_token, issued.refresh_token);

    const replay = await call(context, "POST", "/oauth/token", new URLSearchParams({
      grant_type: "refresh_token", client_id: clientId, refresh_token: issued.refresh_token
    }).toString());
    assert.equal(JSON.parse(replay.body).error, "invalid_grant");

    await call(context, "POST", "/oauth/revoke", new URLSearchParams({ token: rotated.refresh_token }).toString());
    const revoked = await call(context, "POST", "/oauth/token", new URLSearchParams({
      grant_type: "refresh_token", client_id: clientId, refresh_token: rotated.refresh_token
    }).toString());
    assert.equal(JSON.parse(revoked.body).error, "invalid_grant");
  } finally {
    context.db.close();
  }
});

test("dynamic registration rejects non-HTTPS non-loopback redirects", async () => {
  const context = makeContext();
  try {
    const response = await call(context, "POST", "/oauth/register", JSON.stringify({
      client_name: "Bad client", redirect_uris: ["http://example.com/callback"]
    }));
    assert.equal(response.status, 400);
    assert.equal(JSON.parse(response.body).error, "redirect_uri_must_use_https_or_loopback");
  } finally {
    context.db.close();
  }
});
