# TxtPad MCP Server

Production-ready **Model Context Protocol (MCP)** Server connecting **ChatGPT** to the **TxtPad Android** application using **Streamable HTTP**, **OAuth 2.1 with PKCE + Dynamic Client Registration**, and a **stateless Vercel-compatible Android Remote Bridge**.

> **Zero-Cloud-Storage Principle**: User `.txt` documents stay strictly on the Android device (Room + Storage Access Framework + Keystore vault). This server never stores document contents in any cloud database.

---

## 1. Architecture Overview

```text
┌─────────────────────┐        HTTPS / MCP Streamable HTTP        ┌───────────────────────────────┐
│      ChatGPT        │ ◄───────────────────────────────────────► │   Vercel Functions (/mcp)     │
│ (OAuth 2.1 + PKCE)  │    POST/DELETE /mcp (Bearer Token)        │  mcp-handler + MCP TS SDK     │
└─────────────────────┘                                           └──────────────┬────────────────┘
                                                                                 │
                                                                 [RemoteBridgeService]
                                                                (Ephemeral Command Queue)
                                                                                 ▲
                                                                   Outbound HTTPS Long-Poll
                                                                   (No inbound phone ports)
                                                                                 │
┌─────────────────────┐        Local File I/O (Room / SAF)        ┌──────────────┴────────────────┐
│  Local .txt Vault   │ ◄───────────────────────────────────────► │      TxtPad Android App       │
│ (On-Device Only)    │   PIN/AES Locked Notes Protected          │  Pair + Poll + Submit Result  │
└─────────────────────┘                                           └───────────────────────────────┘
```

### Why HTTP Command Queue Instead of Persistent WebSockets on Vercel?
Vercel Serverless Functions are stateless and terminate between requests, making persistent server-hosted WebSocket hubs unreliable on Vercel. `RemoteBridgeService` uses a decoupled `BridgeTransport` abstraction defaulting to `HttpQueueBridgeTransport` (short-TTL queue + `GET /api/bridge/commands?waitMs=12000` outbound long-poll + `POST /api/bridge/responses` correlation by unique `requestId`). An external persistent WebSocket relay can be swapped in via `BridgeTransport` without modifying `/mcp` or any MCP tool.

---

## 2. Folder Structure

```text
mcp-server/
├── api/
│   ├── bridge/
│   │   ├── commands.ts          # GET  /api/bridge/commands (Android long-poll)
│   │   ├── heartbeat.ts         # POST /api/bridge/heartbeat
│   │   ├── pair.ts              # POST /api/bridge/pair
│   │   ├── responses.ts         # POST /api/bridge/responses
│   │   └── status.ts            # GET  /api/bridge/status
│   ├── oauth/
│   │   ├── authorize.ts         # GET/POST /oauth/authorize (PKCE S256 consent)
│   │   ├── register.ts          # POST /oauth/register (RFC 7591 DCR)
│   │   ├── revoke.ts            # POST /oauth/revoke (RFC 7009)
│   │   └── token.ts             # POST /oauth/token (auth_code + refresh_token)
│   ├── well-known/
│   │   ├── oauth-authorization-server.ts  # RFC 8414 metadata
│   │   └── oauth-protected-resource.ts    # RFC 9728 metadata
│   ├── health.ts                # GET  /health & /api/health
│   └── mcp.ts                   # POST/GET/DELETE /mcp (Streamable HTTP)
├── docs/
│   └── android-integration.md   # Full Android client contract & OkHttp/backoff guide
├── scripts/
│   └── local-dev.ts             # Local Node LTS HTTP runner
├── src/
│   ├── auth/oauth.ts            # OAuth 2.1 AS + Bearer verifier
│   ├── bridge/
│   │   ├── commandBus.ts        # RemoteBridgeService + HttpQueueBridgeTransport
│   │   ├── httpRoutes.ts        # Bridge HTTP handlers
│   │   └── types.ts             # Bridge & tool Zod schemas
│   ├── mcp/handler.ts           # mcp-handler + withMcpAuth + session lifecycle
│   ├── security/
│   │   ├── audit.ts             # Metadata-only audit log (zero document content)
│   │   ├── crypto.ts            # HMAC-SHA256 tokens, PKCE S256, timing-safe eq
│   │   ├── httpGuard.ts         # HTTPS enforcement, CORS, replay-nonce guard
│   │   └── rateLimit.ts         # Rate limiter
│   ├── server/
│   │   ├── app.ts               # Shared Web-Standard router
│   │   └── nodeAdapter.ts       # Node http.Server <-> Web Request/Response
│   ├── tools/registerTools.ts   # All 7 MCP tools
│   └── utils/
│       ├── config.ts            # Runtime config (zero required env vars)
│       └── store.ts             # MemoryStateStore + optional UpstashRedisStateStore
├── tests/
│   ├── bridge.security.test.ts
│   ├── helpers.ts
│   ├── mcp.e2e.test.ts
│   └── oauth.test.ts
├── .env.example
├── package.json
├── tsconfig.json
└── vercel.json
```

---

## 3. Supported MCP Tools

| Tool Name | Scope | Description |
|---|---|---|
| `list_documents` | `txtpad:read` | Lists document metadata (`id`, `name`, `folder`, `tags`, `updatedAt`, `sizeBytes`, `isFavorite`, `isLocked`). Never returns file content. |
| `search_documents` | `txtpad:read` | Searches filenames and/or local content on Android. Locked notes never expose snippets. |
| `read_document` | `txtpad:read` | Reads full text of a single `.txt` file by `documentId`. Rejects locked notes (`DOCUMENT_LOCKED`). |
| `create_document` | `txtpad:write` | Creates a new local `.txt` document (`name`, `content`, optional `folder`, `tags`). |
| `update_document` | `txtpad:write` | Replaces document content by `documentId` (supports `expectedUpdatedAt` conflict check). |
| `append_document` | `txtpad:write` | Appends text to the end of an existing document with optional separator. |
| `rename_document` | `txtpad:write` | Renames a document safely (blocks path traversal / locked documents). |

---

## 4. Zero-Config Design & Optional Environment Variables

**No manual API keys, external databases, or secrets are required to boot locally or deploy to Vercel.**

- By default, tokens/codes/sessions use HMAC-SHA256 with a deployment-derived secret and `MemoryStateStore`.
- For multi-region/persistent production deployments across cold starts (token revocation persistence, cross-lambda command queue), optionally set in Vercel Project Settings:
  - `TXTPAD_AUTH_SECRET` — 32+ char random secret (recommended for stable tokens across redeployments).
  - `UPSTASH_REDIS_REST_URL` & `UPSTASH_REDIS_REST_TOKEN` — optional Upstash Redis REST backend (zero extra npm deps).

See `.env.example` for all optional tuning flags.

---

## 5. Local Development & Running Tests

```bash
cd mcp-server
npm install
npm run typecheck
npm test
```

Start local server (Node 20+ LTS):
```bash
npm run dev
# Listening on http://127.0.0.1:8787
```

---

## 6. Deploying to Vercel & GitHub

1. Push the repository (including `mcp-server/`) to GitHub.
2. In **Vercel Dashboard** → **Add New Project** → select your GitHub repository.
3. Set **Root Directory** to `mcp-server`.
4. Leave Build/Install defaults (Vercel detects `api/*.ts` functions and `vercel.json` rewrites automatically).
5. *(Optional)* Add `TXTPAD_AUTH_SECRET` and Upstash Redis vars in **Environment Variables**.
6. Deploy — your MCP endpoint will be live at `https://YOUR-DOMAIN.vercel.app/mcp`.

---

## 7. Connecting to ChatGPT (Custom MCP Connector)

1. Open **ChatGPT** → **Settings** → **Connectors / Apps** → **Create / Add Custom MCP Connector** (Developer Mode).
2. Set **MCP Server URL** to:
   ```text
   https://YOUR-DOMAIN.vercel.app/mcp
   ```
3. Choose **OAuth** authentication (ChatGPT discovers `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server` automatically and registers via `/oauth/register`).
4. Complete the PKCE authorization prompt with your TxtPad `user_id` (matching the `userId` paired in your TxtPad Android app).
5. Ensure your Android TxtPad app is paired (`/api/bridge/pair`) and polling (`/api/bridge/commands`).

---

## 8. `curl` Verification Examples

### Health Check
```bash
curl -s http://127.0.0.1:8787/health | jq .
```

### OAuth Discovery
```bash
curl -s http://127.0.0.1:8787/.well-known/oauth-authorization-server | jq .
curl -s http://127.0.0.1:8787/.well-known/oauth-protected-resource | jq .
```

### Dynamic Client Registration
```bash
curl -s -X POST http://127.0.0.1:8787/oauth/register \
  -H "Content-Type: application/json" \
  -d '{
    "client_name": "Curl Test Client",
    "redirect_uris": ["http://localhost:9999/callback"],
    "token_endpoint_auth_method": "none"
  }' | jq .
```

### MCP Initialize & List Tools (after obtaining `ACCESS_TOKEN`)
```bash
curl -i -s -X POST http://127.0.0.1:8787/mcp \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "initialize",
    "params": {
      "protocolVersion": "2025-03-26",
      "capabilities": {},
      "clientInfo": { "name": "curl-client", "version": "1.0.0" }
    }
  }'

curl -s -X POST http://127.0.0.1:8787/mcp \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Mcp-Session-Id: $MCP_SESSION_ID" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{
    "jsonrpc": "2.0",
    "id": 2,
    "method": "tools/list",
    "params": {}
  }'
```

---

## 9. Troubleshooting

- **`401 Unauthorized` on `/mcp`**: Ensure `Authorization: Bearer <access_token>` is present and not expired/revoked.
- **`DEVICE_NOT_PAIRED` or `DEVICE_OFFLINE`**: Android TxtPad must call `POST /api/bridge/pair` first and maintain active polling (`GET /api/bridge/commands`) or heartbeats within `DEVICE_OFFLINE_TTL_MS` (45s default).
- **`DOCUMENT_LOCKED`**: Expected security behavior — PIN/AES-locked documents in TxtPad cannot be read, modified, or leaked via snippets over MCP.
- **Cross-region cold starts on Vercel**: Configure `TXTPAD_AUTH_SECRET` and `UPSTASH_REDIS_REST_URL` + `UPSTASH_REDIS_REST_TOKEN` for durable cross-instance state.
