import crypto from "node:crypto";

const escapeHtml = (value) => String(value).replace(/[&<>"']/g, (char) => ({
  "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
}[char]));

async function readForm(req, maxBytes) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > maxBytes) throw new Error("Payload too large");
    chunks.push(chunk);
  }
  return new URLSearchParams(Buffer.concat(chunks).toString("utf8"));
}

export async function handleOAuth(req, res, url, context) {
  const { db, liveDevices, publicBaseUrl, randomToken, sha, constantTimeEqual, json, readJsonBody } = context;
  const oauthMetadata = {
    issuer: publicBaseUrl,
    authorization_endpoint: publicBaseUrl + "/oauth/authorize",
    token_endpoint: publicBaseUrl + "/oauth/token",
    registration_endpoint: publicBaseUrl + "/oauth/register",
    response_types_supported: ["code"],
    grant_types_supported: ["authorization_code"],
    code_challenge_methods_supported: ["S256"],
    token_endpoint_auth_methods_supported: ["none"],
    scopes_supported: ["documents:read", "documents:write"]
  };

  if (req.method === "GET" && url.pathname === "/.well-known/oauth-authorization-server") {
    json(res, 200, oauthMetadata); return true;
  }

  if (req.method === "POST" && url.pathname === "/oauth/register") {
    try {
      const body = await readJsonBody(req);
      const redirects = Array.isArray(body.redirect_uris) ? body.redirect_uris : [];
      if (!redirects.length || redirects.length > 10) {
        json(res, 400, { error: "invalid_redirect_uris" }); return true;
      }
      for (const redirect of redirects) {
        const parsed = new URL(redirect);
        const loopback = ["localhost", "127.0.0.1", "[::1]"].includes(parsed.hostname);
        if (parsed.protocol !== "https:" && !(loopback && parsed.protocol === "http:")) {
          json(res, 400, { error: "redirect_uri_must_use_https_or_loopback" }); return true;
        }
      }
      const clientId = randomToken(24);
      const clientName = String(body.client_name || "MCP client").slice(0, 100);
      db.prepare("INSERT INTO oauth_clients(client_id,redirect_uris,client_name,created_at) VALUES(?,?,?,?)")
        .run(clientId, JSON.stringify(redirects), clientName, Date.now());
      json(res, 201, {
        client_id: clientId, client_name: clientName, redirect_uris: redirects,
        token_endpoint_auth_method: "none", grant_types: ["authorization_code"], response_types: ["code"]
      });
    } catch (error) {
      json(res, 400, { error: "invalid_client_metadata", error_description: error.message });
    }
    return true;
  }

  if (req.method === "GET" && url.pathname === "/oauth/authorize") {
    const clientId = url.searchParams.get("client_id") || "";
    const redirectUri = url.searchParams.get("redirect_uri") || "";
    const challenge = url.searchParams.get("code_challenge") || "";
    const state = url.searchParams.get("state") || "";
    const client = db.prepare("SELECT * FROM oauth_clients WHERE client_id=?").get(clientId);
    if (!client || !JSON.parse(client.redirect_uris).includes(redirectUri) ||
        url.searchParams.get("response_type") !== "code" ||
        url.searchParams.get("code_challenge_method") !== "S256" ||
        !/^[A-Za-z0-9_-]{43,128}$/.test(challenge) || state.length < 8) {
      json(res, 400, { error: "invalid_authorization_request" }); return true;
    }
    const devices = Array.from(liveDevices.keys())
      .map((id) => db.prepare("SELECT id,label FROM devices WHERE id=? AND revoked_at IS NULL").get(id))
      .filter(Boolean);
    if (!devices.length) {
      json(res, 503, { error: "no_txtpad_device_online", error_description: "Open TxtPad and connect Remote MCP before authorizing." });
      return true;
    }
    const requested = (url.searchParams.get("scope") || "documents:read")
      .split(" ").filter((scope) => ["documents:read", "documents:write"].includes(scope));
    const options = devices.map((device) =>
      '<option value="' + escapeHtml(device.id) + '">' + escapeHtml(device.label) + "</option>"
    ).join("");
    const html = '<!doctype html><html><head><meta name="viewport" content="width=device-width"><title>Authorize TxtPad</title></head>' +
      '<body style="font:16px system-ui;max-width:560px;margin:48px auto;padding:20px">' +
      "<h1>Connect to TxtPad</h1><p><b>" + escapeHtml(client.client_name) +
      "</b> requests access to your TxtPad documents.</p><p>Requested permissions: " +
      escapeHtml(requested.join(", ") || "documents:read") + "</p>" +
      '<form method="post" action="/oauth/authorize">' +
      '<input type="hidden" name="client_id" value="' + escapeHtml(clientId) + '">' +
      '<input type="hidden" name="redirect_uri" value="' + escapeHtml(redirectUri) + '">' +
      '<input type="hidden" name="code_challenge" value="' + escapeHtml(challenge) + '">' +
      '<input type="hidden" name="state" value="' + escapeHtml(state) + '">' +
      '<input type="hidden" name="scope" value="' + escapeHtml(requested.join(" ")) + '">' +
      '<label>TxtPad device <select name="device_id">' + options + "</select></label>" +
      '<p><button name="decision" value="approve">Approve connection</button> ' +
      '<button name="decision" value="deny">Deny</button></p></form>' +
      "<p>Locked documents remain inaccessible. You can revoke access from gateway administration.</p></body></html>";
    res.writeHead(200, {
      "content-type": "text/html; charset=utf-8", "cache-control": "no-store",
      "content-security-policy": "default-src 'none'; form-action 'self'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'"
    });
    res.end(html);
    return true;
  }

  if (req.method === "POST" && url.pathname === "/oauth/authorize") {
    try {
      const form = await readForm(req, 1024 * 1024);
      const clientId = form.get("client_id") || "";
      const redirectUri = form.get("redirect_uri") || "";
      const state = form.get("state") || "";
      const challenge = form.get("code_challenge") || "";
      const client = db.prepare("SELECT * FROM oauth_clients WHERE client_id=?").get(clientId);
      if (!client || !JSON.parse(client.redirect_uris).includes(redirectUri)) {
        json(res, 400, { error: "invalid_authorization_request" }); return true;
      }
      const target = new URL(redirectUri);
      target.searchParams.set("state", state);
      if (form.get("decision") !== "approve") {
        target.searchParams.set("error", "access_denied");
        res.writeHead(302, { location: target.toString(), "cache-control": "no-store" });
        res.end(); return true;
      }
      const deviceId = form.get("device_id") || "";
      if (!liveDevices.has(deviceId)) {
        json(res, 400, { error: "device_offline" }); return true;
      }
      const scopes = (form.get("scope") || "documents:read").split(" ")
        .filter((scope) => ["documents:read", "documents:write"].includes(scope));
      if (!scopes.includes("documents:read")) scopes.push("documents:read");
      const code = randomToken(32);
      db.prepare("INSERT INTO oauth_codes(code_hash,client_id,redirect_uri,code_challenge,device_id,scopes,expires_at) VALUES(?,?,?,?,?,?,?)")
        .run(sha(code), clientId, redirectUri, challenge, deviceId, JSON.stringify(scopes), Date.now() + 120000);
      target.searchParams.set("code", code);
      res.writeHead(302, { location: target.toString(), "cache-control": "no-store" });
      res.end();
    } catch (error) {
      json(res, 400, { error: "invalid_authorization_request", error_description: error.message });
    }
    return true;
  }

  if (req.method === "POST" && url.pathname === "/oauth/revoke") {
    try {
      const form = await readForm(req, 1024 * 1024);
      const token = form.get("token") || "";
      if (token) db.prepare("UPDATE oauth_tokens SET revoked_at=? WHERE token_hash=? AND revoked_at IS NULL").run(Date.now(), sha(token));
      res.writeHead(200, { "cache-control": "no-store" }); res.end();
    } catch (error) {
      json(res, 400, { error: "invalid_request", error_description: error.message });
    }
    return true;
  }

  if (req.method === "POST" && url.pathname === "/oauth/token") {
    try {
      const form = await readForm(req, 1024 * 1024);
      if (form.get("grant_type") !== "authorization_code") {
        json(res, 400, { error: "unsupported_grant_type" }); return true;
      }
      const clientId = form.get("client_id") || "";
      const code = form.get("code") || "";
      const redirectUri = form.get("redirect_uri") || "";
      const verifier = form.get("code_verifier") || "";
      if (!/^[A-Za-z0-9._~-]{43,128}$/.test(verifier)) {
        json(res, 400, { error: "invalid_grant" }); return true;
      }
      const row = db.prepare("SELECT * FROM oauth_codes WHERE code_hash=? AND client_id=? AND redirect_uri=? AND used_at IS NULL AND expires_at>?")
        .get(sha(code), clientId, redirectUri, Date.now());
      if (!row) { json(res, 400, { error: "invalid_grant" }); return true; }
      const challenge = crypto.createHash("sha256").update(verifier).digest("base64url");
      if (!constantTimeEqual(challenge, row.code_challenge)) {
        json(res, 400, { error: "invalid_grant" }); return true;
      }
      db.prepare("UPDATE oauth_codes SET used_at=? WHERE code_hash=? AND used_at IS NULL").run(Date.now(), sha(code));
      const accessToken = randomToken(32);
      db.prepare("INSERT INTO oauth_tokens(token_hash,client_id,device_id,scopes,expires_at) VALUES(?,?,?,?,?)")
        .run(sha(accessToken), clientId, row.device_id, row.scopes, Date.now() + 3600000);
      json(res, 200, {
        access_token: accessToken, token_type: "Bearer", expires_in: 3600,
        scope: JSON.parse(row.scopes).join(" ")
      });
    } catch (error) {
      json(res, 400, { error: "invalid_token_request", error_description: error.message });
    }
    return true;
  }

  return false;
}
