import http from "node:http";
import crypto from "node:crypto";
import { hashSecret as sha, createSecret as randomToken, createPairingCode, constantTimeEqual } from "./security.mjs";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import Database from "better-sqlite3";
import { WebSocketServer, WebSocket } from "ws";
import { handleOAuth } from "./oauth.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PORT = Number(process.env.PORT || 8080);
const HOST = "0.0.0.0";
const DATA_DIR = process.env.DATA_DIR || path.resolve(__dirname, "../data");
const PUBLIC_BASE_URL = (process.env.PUBLIC_BASE_URL || "").replace(/\/$/, "");
const ADMIN_API_KEY = process.env.ADMIN_API_KEY || "";
const MAX_BODY_BYTES = 1024 * 1024;
const DEVICE_TIMEOUT_MS = 30_000;
const REQUEST_TIMEOUT_MS = 25_000;

if (!ADMIN_API_KEY || ADMIN_API_KEY.length < 32) {
  console.error("ADMIN_API_KEY must be configured with at least 32 characters.");
  process.exit(1);
}
if (!PUBLIC_BASE_URL.startsWith("https://")) {
  console.error("PUBLIC_BASE_URL must be the public HTTPS origin, e.g. https://your-service.up.railway.app");
  process.exit(1);
}

fs.mkdirSync(DATA_DIR, { recursive: true });
const db = new Database(path.join(DATA_DIR, "gateway.sqlite"));
db.pragma("journal_mode = WAL");
db.pragma("foreign_keys = ON");
db.exec(`
CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY, label TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL, last_seen INTEGER NOT NULL DEFAULT 0, revoked_at INTEGER
);
CREATE TABLE IF NOT EXISTS clients (
  id TEXT PRIMARY KEY, label TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
  device_id TEXT, scopes TEXT NOT NULL, created_at INTEGER NOT NULL, revoked_at INTEGER
);
CREATE TABLE IF NOT EXISTS pairing_codes (
  code_hash TEXT PRIMARY KEY, label TEXT NOT NULL, expires_at INTEGER NOT NULL,
  used_at INTEGER
);
CREATE TABLE IF NOT EXISTS oauth_clients (
  client_id TEXT PRIMARY KEY, redirect_uris TEXT NOT NULL, client_name TEXT NOT NULL, created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS oauth_codes (
  code_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, redirect_uri TEXT NOT NULL,
  code_challenge TEXT NOT NULL, device_id TEXT NOT NULL, scopes TEXT NOT NULL,
  expires_at INTEGER NOT NULL, used_at INTEGER
);
CREATE TABLE IF NOT EXISTS oauth_tokens (
  token_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, device_id TEXT NOT NULL,
  scopes TEXT NOT NULL, expires_at INTEGER NOT NULL, revoked_at INTEGER
);
CREATE TABLE IF NOT EXISTS oauth_refresh_tokens (
  token_hash TEXT PRIMARY KEY, client_id TEXT NOT NULL, device_id TEXT NOT NULL,
  scopes TEXT NOT NULL, expires_at INTEGER NOT NULL, used_at INTEGER, revoked_at INTEGER
);
CREATE TABLE IF NOT EXISTS sessions (
  id TEXT PRIMARY KEY, client_id TEXT NOT NULL, created_at INTEGER NOT NULL,
  FOREIGN KEY(client_id) REFERENCES clients(id)
);
`);
const clientColumns = db.prepare("PRAGMA table_info(clients)").all().map((column) => column.name);
if (!clientColumns.includes("device_id")) db.exec("ALTER TABLE clients ADD COLUMN device_id TEXT");


const json = (res, status, body, headers = {}) => {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers });
  res.end(JSON.stringify(body));
};
const readBody = async (req) => {
  let size = 0; const chunks = [];
  for await (const chunk of req) { size += chunk.length; if (size > MAX_BODY_BYTES) throw new Error("Payload too large"); chunks.push(chunk); }
  return chunks.length ? JSON.parse(Buffer.concat(chunks).toString("utf8")) : {};
};
const bearer = (req) => {
  const value = req.headers.authorization || "";
  return value.startsWith("Bearer ") ? value.slice(7) : "";
};
const requireAdmin = (req) => constantTimeEqual(bearer(req), ADMIN_API_KEY);
const getClient = (req) => {
  const token = bearer(req); if (!token) return null;
  const grant = db.prepare("SELECT client_id AS id, device_id, scopes FROM oauth_tokens WHERE token_hash=? AND revoked_at IS NULL AND expires_at>?").get(sha(token), Date.now());
  if (grant) return grant;
  return db.prepare("SELECT id, device_id, scopes FROM clients WHERE token_hash=? AND revoked_at IS NULL").get(sha(token)) || null;
};
const pairingAttempts = new Map();
function allowPairAttempt(ip) {
  const now = Date.now();
  const recent = (pairingAttempts.get(ip) || []).filter((time) => now - time < 10 * 60_000);
  if (recent.length >= 12) { pairingAttempts.set(ip, recent); return false; }
  recent.push(now); pairingAttempts.set(ip, recent);
  if (pairingAttempts.size > 5000) {
    for (const [key, values] of pairingAttempts) if (!values.some((time) => now - time < 10 * 60_000)) pairingAttempts.delete(key);
  }
  return true;
}
const liveDevices = new Map();
const pending = new Map();

function sendToDevice(deviceId, payload) {
  const socket = liveDevices.get(deviceId);
  if (!socket || socket.readyState !== WebSocket.OPEN) return Promise.reject(new Error("Paired TxtPad device is offline."));
  const id = crypto.randomUUID();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { pending.delete(id); reject(new Error("TxtPad device request timed out.")); }, REQUEST_TIMEOUT_MS);
    pending.set(id, { resolve, reject, timer, deviceId });
    socket.send(JSON.stringify({ type: "tool_request", id, payload }));
  });
}

const tools = [
  { name: "list_documents", description: "List TxtPad documents. Locked documents are metadata-only.", inputSchema: { type: "object", properties: {} } },
  { name: "search_documents", description: "Search document names and unlocked content.", inputSchema: { type: "object", properties: { query: { type: "string" } }, required: ["query"] } },
  { name: "read_document", description: "Read an unlocked document by TxtPad document ID.", inputSchema: { type: "object", properties: { document_id: { type: "string" } }, required: ["document_id"] } },
  { name: "create_document", description: "Create a local TxtPad draft.", inputSchema: { type: "object", properties: { title: { type: "string" }, content: { type: "string" } }, required: ["title"] } },
  { name: "update_document", description: "Replace an unlocked document's content.", inputSchema: { type: "object", properties: { document_id: { type: "string" }, content: { type: "string" } }, required: ["document_id", "content"] } },
  { name: "append_document", description: "Append text to an unlocked document.", inputSchema: { type: "object", properties: { document_id: { type: "string" }, text: { type: "string" } }, required: ["document_id", "text"] } },
  { name: "rename_document", description: "Rename a TxtPad document record.", inputSchema: { type: "object", properties: { document_id: { type: "string" }, new_title: { type: "string" } }, required: ["document_id", "new_title"] } }
];

const metadata = {
  resource: PUBLIC_BASE_URL + "/mcp",
  authorization_servers: [PUBLIC_BASE_URL],
  bearer_methods_supported: ["header"],
  scopes_supported: ["documents:read", "documents:write"]
};

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url || "/", PUBLIC_BASE_URL);

  // Accept both the service origin and the explicit /mcp endpoint. This lets
  // MCP clients configured with the Railway base URL complete discovery and
  // send their authenticated JSON-RPC requests without hitting a 404.
  if (url.pathname === "/" && req.method === "POST") url.pathname = "/mcp";
  if (url.pathname === "/" && req.method === "GET") {
    return json(res, 200, {
      ok: true,
      service: "txtpad-remote-mcp-gateway",
      version: "0.1.0",
      mcp_endpoint: PUBLIC_BASE_URL + "/mcp",
      health_endpoint: PUBLIC_BASE_URL + "/healthz"
    });
  }
  if (req.method === "GET" && url.pathname === "/healthz") return json(res, 200, { ok: true, service: "txtpad-remote-mcp-gateway", version: "0.1.0" });
  if (req.method === "GET" && url.pathname === "/.well-known/oauth-protected-resource") return json(res, 200, metadata);
  if (req.method === "GET" && url.pathname === "/.well-known/oauth-protected-resource/mcp") return json(res, 200, metadata);
  if (await handleOAuth(req, res, url, {
    db, liveDevices, publicBaseUrl: PUBLIC_BASE_URL, randomToken, sha, constantTimeEqual, json, readJsonBody: readBody
  })) return;

  if (url.pathname === "/v1/admin/pairing-codes" && req.method === "POST") {
    if (!requireAdmin(req)) return json(res, 401, { error: "unauthorized" });
    try {
      const body = await readBody(req);
      const code = crypto.randomBytes(4).toString("hex").toUpperCase();
      const expiresAt = Date.now() + 5 * 60_000;
      db.prepare("INSERT INTO pairing_codes(code_hash,label,expires_at) VALUES(?,?,?)").run(sha(code), String(body.label || "TxtPad device").slice(0, 80), expiresAt);
      return json(res, 201, { code, expires_at: new Date(expiresAt).toISOString(), instructions: "Enter this one-time code in the TxtPad Remote MCP pairing screen. It expires in five minutes." });
    } catch (e) { return json(res, 400, { error: e.message }); }
  }

  if (url.pathname === "/v1/admin/devices" && req.method === "GET") {
    if (!requireAdmin(req)) return json(res, 401, { error: "unauthorized" });
    return json(res, 200, { devices: db.prepare("SELECT id,label,created_at,last_seen,revoked_at FROM devices ORDER BY created_at DESC").all() });
  }

  if (url.pathname === "/v1/admin/clients" && req.method === "POST") {
    if (!requireAdmin(req)) return json(res, 401, { error: "unauthorized" });
    try {
      const body = await readBody(req);
      const deviceId = String(body.device_id || "");
      const device = db.prepare("SELECT id FROM devices WHERE id=? AND revoked_at IS NULL").get(deviceId);
      if (!device) return json(res, 400, { error: "valid_device_id_required" });
      const token = randomToken(32); const id = crypto.randomUUID();
      const scopes = Array.isArray(body.scopes) ? body.scopes.filter(s => ["documents:read", "documents:write"].includes(s)) : ["documents:read"];
      if (!scopes.includes("documents:read")) scopes.push("documents:read");
      db.prepare("INSERT INTO clients(id,label,token_hash,device_id,scopes,created_at) VALUES(?,?,?,?,?,?)")
        .run(id, String(body.label || "MCP client").slice(0, 80), sha(token), deviceId, JSON.stringify(scopes), Date.now());
      return json(res, 201, { id, label: body.label || "MCP client", device_id: deviceId, token, scopes, warning: "Store this token securely. It is shown only once." });
    } catch (e) { return json(res, 400, { error: e.message }); }
  }

  if (url.pathname.startsWith("/v1/admin/clients/") && req.method === "DELETE") {
    if (!requireAdmin(req)) return json(res, 401, { error: "unauthorized" });
    const id = url.pathname.split("/").pop();
    const result = db.prepare("UPDATE clients SET revoked_at=? WHERE id=? AND revoked_at IS NULL").run(Date.now(), id);
    return json(res, result.changes ? 200 : 404, { revoked: result.changes === 1 });
  }

  if (url.pathname === "/v1/device/register" && req.method === "POST") {
    const ip = String(req.headers["x-forwarded-for"] || req.socket.remoteAddress || "unknown").split(",")[0].trim();
    if (!allowPairAttempt(ip)) return json(res, 429, { error: "device_registration_rate_limit_exceeded" }, { "retry-after": "600" });
    try {
      const body = await readBody(req);
      const id = crypto.randomUUID();
      const token = randomToken(32);
      const label = String(body.label || "TxtPad Android device").slice(0, 80);
      db.prepare("INSERT INTO devices(id,label,token_hash,created_at) VALUES(?,?,?,?)").run(id, label, sha(token), Date.now());
      return json(res, 201, {
        device_id: id, device_token: token,
        relay_url: PUBLIC_BASE_URL.replace(/^https:/, "wss:") + "/device",
        warning: "Store the device token securely. It cannot be retrieved later."
      });
    } catch (error) { return json(res, 400, { error: error.message }); }
  }

  if (url.pathname === "/v1/device/revoke" && req.method === "POST") {
    const token = bearer(req);
    if (!token) return json(res, 401, { error: "unauthorized" });
    const device = db.prepare("SELECT id FROM devices WHERE token_hash=? AND revoked_at IS NULL").get(sha(token));
    if (!device) return json(res, 401, { error: "unauthorized" });
    db.prepare("UPDATE devices SET revoked_at=? WHERE id=?").run(Date.now(), device.id);
    for (const [id, item] of pending) if (item.deviceId === device.id) {
      clearTimeout(item.timer); pending.delete(id); item.reject(new Error("TxtPad device revoked."));
    }
    liveDevices.get(device.id)?.close(4003, "Device revoked");
    liveDevices.delete(device.id);
    return json(res, 200, { revoked: true });
  }

  if (url.pathname === "/v1/device/pair" && req.method === "POST") {
    const ip = String(req.headers["x-forwarded-for"] || req.socket.remoteAddress || "unknown").split(",")[0].trim();
    if (!allowPairAttempt(ip)) return json(res, 429, { error: "pairing_rate_limit_exceeded" }, { "retry-after": "600" });
    try {
      const body = await readBody(req);
      const code = String(body.code || "").toUpperCase();
      if (!/^[A-Z0-9]{8}$/.test(code)) return json(res, 400, { error: "invalid_pairing_code" });
      const row = db.prepare("SELECT * FROM pairing_codes WHERE code_hash=? AND used_at IS NULL AND expires_at>?").get(sha(code), Date.now());
      if (!row) return json(res, 400, { error: "pairing_code_invalid_or_expired" });
      const id = crypto.randomUUID(); const token = randomToken(32);
      const tx = db.transaction(() => {
        db.prepare("UPDATE pairing_codes SET used_at=? WHERE code_hash=? AND used_at IS NULL").run(Date.now(), sha(code));
        db.prepare("INSERT INTO devices(id,label,token_hash,created_at) VALUES(?,?,?,?)").run(id, row.label, sha(token), Date.now());
      });
      tx();
      return json(res, 201, { device_id: id, device_token: token, relay_url: PUBLIC_BASE_URL.replace(/^https:/, "wss:") + "/device", warning: "Store the device token in Android Keystore. It cannot be retrieved later." });
    } catch (e) { return json(res, 400, { error: e.message }); }
  }

  if (url.pathname === "/mcp" && req.method === "GET") {
    res.writeHead(405, { allow: "POST", "cache-control": "no-store" }); return res.end();
  }
  if (url.pathname === "/mcp" && req.method === "DELETE") {
    res.writeHead(405, { allow: "POST", "cache-control": "no-store" }); return res.end();
  }
  if (url.pathname === "/mcp" && req.method === "POST") {
    const client = getClient(req);
    if (!client) return json(res, 401, { error: "unauthorized" }, { "www-authenticate": 'Bearer resource_metadata="' + PUBLIC_BASE_URL + '/.well-known/oauth-protected-resource"' });
    const scopes = JSON.parse(client.scopes);
    try {
      const body = await readBody(req);
      if (body.jsonrpc !== "2.0" || typeof body.method !== "string") return json(res, 400, { error: "invalid_jsonrpc" });
      const supportedVersions = ["2025-03-26", "2025-06-18"];
      if (body.method !== "initialize" && !supportedVersions.includes(String(req.headers["mcp-protocol-version"] || ""))) {
        return json(res, 400, { error: "missing_or_unsupported_protocol_version" });
      }
      if (body.method === "notifications/initialized" || body.method.startsWith("notifications/")) return res.writeHead(202).end();
      if (body.method === "initialize") {
        const protocolVersion = supportedVersions.includes(body.params?.protocolVersion) ? body.params.protocolVersion : "2025-03-26";
        return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { protocolVersion, capabilities: { tools: { listChanged: false } }, serverInfo: { name: "TxtPad Remote MCP", version: "0.1.0" } } }, { "MCP-Protocol-Version": protocolVersion });
      }
      if (body.method === "ping") return json(res, 200, { jsonrpc: "2.0", id: body.id, result: {} });
      if (body.method === "tools/list") return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { tools } });
      if (body.method === "tools/call") {
        const name = body.params?.name;
        const tool = tools.find(t => t.name === name);
        if (!tool) return json(res, 200, { jsonrpc: "2.0", id: body.id, error: { code: -32602, message: "Unknown tool" } });
        const write = ["create_document", "update_document", "append_document", "rename_document"].includes(name);
        if (write && !scopes.includes("documents:write")) return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { isError: true, content: [{ type: "text", text: "This MCP client has read-only permission." }] } });
        const device = db.prepare("SELECT * FROM devices WHERE id=? AND revoked_at IS NULL").get(client.device_id);
        if (!device || !liveDevices.has(device.id)) return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { isError: true, content: [{ type: "text", text: "TxtPad device is offline. Open TxtPad and enable Remote MCP." }] } });
        try {
          const result = await sendToDevice(device.id, { name, arguments: body.params?.arguments || {}, client_id: client.id, scopes });
          return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { content: [{ type: "text", text: String(result?.text ?? JSON.stringify(result)) }], isError: Boolean(result?.isError) } });
        } catch (e) {
          return json(res, 200, { jsonrpc: "2.0", id: body.id, result: { isError: true, content: [{ type: "text", text: e.message }] } });
        }
      }
      return json(res, 200, { jsonrpc: "2.0", id: body.id, error: { code: -32601, message: "Method not found" } });
    } catch (e) { return json(res, 400, { error: e.message }); }
  }

  return json(res, 404, { error: "not_found" });
});

const wss = new WebSocketServer({ noServer: true, maxPayload: MAX_BODY_BYTES });
server.on("upgrade", (req, socket, head) => {
  const url = new URL(req.url || "/", PUBLIC_BASE_URL);
  if (url.pathname !== "/device") return socket.destroy();
  const auth = req.headers.authorization || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  const device = token ? db.prepare("SELECT * FROM devices WHERE token_hash=? AND revoked_at IS NULL").get(sha(token)) : null;
  if (!device) return socket.destroy();
  wss.handleUpgrade(req, socket, head, (ws) => {
    wss.emit("connection", ws, req, device);
  });
});

wss.on("connection", (ws, _req, device) => {
  const previous = liveDevices.get(device.id);
  if (previous && previous !== ws) previous.close(4001, "Replaced by a newer device session");
  liveDevices.set(device.id, ws);
  db.prepare("UPDATE devices SET last_seen=? WHERE id=?").run(Date.now(), device.id);
  ws.send(JSON.stringify({ type: "connected", device_id: device.id }));
  ws.on("message", (raw) => {
    let msg; try { msg = JSON.parse(raw.toString()); } catch { return; }
    if (msg.type === "pong") {
      db.prepare("UPDATE devices SET last_seen=? WHERE id=?").run(Date.now(), device.id);
      return;
    }
    if (msg.type === "tool_result" && typeof msg.id === "string") {
      const item = pending.get(msg.id);
      if (!item || item.deviceId !== device.id) return;
      clearTimeout(item.timer); pending.delete(msg.id); item.resolve(msg.result || {});
    }
  });
  ws.on("close", () => {
    if (liveDevices.get(device.id) === ws) liveDevices.delete(device.id);
    for (const [id, item] of pending) if (item.deviceId === device.id) {
      clearTimeout(item.timer); pending.delete(id); item.reject(new Error("TxtPad device disconnected."));
    }
  });
  ws.on("error", () => {});
});

const heartbeat = setInterval(() => {
  for (const ws of liveDevices.values()) if (ws.readyState === WebSocket.OPEN) ws.ping();
}, 25_000);
server.listen(PORT, HOST, () => console.log(`TxtPad remote MCP gateway listening on ${HOST}:${PORT}`));
process.on("SIGTERM", () => {
  clearInterval(heartbeat);
  for (const ws of liveDevices.values()) ws.close(1001, "Gateway shutting down");
  server.close(() => { db.close(); process.exit(0); });
});
