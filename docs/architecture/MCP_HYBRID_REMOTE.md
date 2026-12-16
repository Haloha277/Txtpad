# TxtPad Hybrid Remote MCP Architecture

Status: architecture baseline; implementation and deployment are not yet complete.
Target branch: feature/mcp-hybrid-remote
Base: feature/mcp-server

## Goals

- Keep Room as the authoritative on-device document store.
- Offer optional encrypted cloud backup/synchronization for selected documents.
- Expose one stable HTTPS MCP endpoint to compatible remote MCP clients.
- Keep Android as the authority for local-only documents and locked-document policy.
- Support multiple independently authorized AI clients and revoke access per client.
- Work across networks without exposing the Android HTTP listener to the public internet.

## Non-goals

- Do not bind the Android MCP server to 0.0.0.0.
- Do not expose the bearer token currently displayed by the local-only Settings screen.
- Do not make cloud-hosted AI clients connect to 127.0.0.1.
- Do not upload all documents by default.
- Do not treat a Cloudflare Tunnel alone as authentication, authorization, sync, or a complete remote MCP implementation.

## Target architecture

```
Remote MCP clients (ChatGPT / Claude / IDEs / other compatible clients)
        | HTTPS + per-client OAuth authorization
        v
Remote MCP Gateway (stable public URL)
        | authenticated device command channel
        v
TxtPad Android Relay (outbound WSS; device-initiated connection)
        | loopback HTTP / MCP
        v
Existing TxtPad MCP server -> TxtPadRepository -> Room / SAF / Keystore

Optional sync path:
TxtPad Android Sync Engine <-> HTTPS Sync API <-> encrypted cloud object store
       local-first                 metadata + ciphertext       ciphertext only
```

## Hybrid storage rules

1. Room remains the source of truth for documents created or edited locally.
2. Cloud sync is opt-in globally and selectable per document/folder.
3. Sync uploads encrypted document payloads, not plaintext, where feasible.
4. Encryption keys are generated and retained on-device using Android Keystore-backed key wrapping. A deliberate multi-device key-transfer/recovery design is required before enabling cross-device decryption.
5. Locked documents are excluded from remote MCP and sync by default. A future explicit user-controlled policy may allow encrypted backup, never plaintext upload.
6. Every sync record carries a stable document UUID, revision, content hash, updated timestamp, and tombstone state.
7. Conflict handling is explicit: preserve both versions or show a conflict resolver. Never silently last-write-wins over user edits.
8. SAF-linked files remain governed by Android Storage Access Framework permissions; cloud sync does not imply permission to modify arbitrary external files.

## Remote MCP transport

- Public client endpoint: HTTPS Streamable HTTP MCP endpoint.
- Android relay: outbound TLS WebSocket from the device to the gateway. No inbound phone port is opened.
- Gateway correlates request IDs, enforces request timeouts, validates JSON-RPC/MCP messages, and routes only to the paired device.
- The gateway must not log document bodies, bearer tokens, OAuth codes, or relay payloads.
- Device disconnects return a clear unavailable/offline error; requests are not silently queued for document mutation.
- Read/write capabilities are enforced at both gateway and Android layers. Android remains the final authorization point.
- Per-client scopes: documents:read, documents:write, sync:read, sync:write. Write scope is off by default and separately revocable.

## Pairing and identity

1. User signs in to the TxtPad account service from the Android app.
2. App requests a short-lived one-time pairing code.
3. User authorizes a named AI client at the gateway.
4. Gateway issues a separate revocable client credential / OAuth grant.
5. Android establishes its own outbound relay using a device-bound credential.
6. Settings lists connected clients/devices, last-seen status, scopes, and revoke controls.
7. Pairing codes are single-use, short-lived, rate-limited, and never reused as long-lived access tokens.

## Cloud components (proposed)

Cloudflare is the proposed first deployment target:
- Workers: public HTTPS MCP gateway and sync API.
- Durable Objects: live device relay sessions and request correlation.
- D1: account/device/client authorization metadata, sync revisions and tombstones.
- R2: encrypted sync blobs.
- Workers Secrets: signing keys and service credentials.

These services are a proposed design, not deployed infrastructure. Actual account bindings, secrets, migrations, deployment, domain and OAuth registration must be configured and verified before the endpoint can be called production-ready.

## Required security controls

- OAuth 2.1-compatible authorization for remote MCP clients; do not use a shared static token across all clients.
- TLS for all public and relay traffic.
- PKCE/state/nonce protections as appropriate to the authorization flow.
- Short-lived access tokens, refresh-token rotation, revocation and audience validation.
- Strict per-user and per-device authorization; no cross-account routing.
- Android Keystore-protected device credentials.
- Replay protection and request correlation.
- Rate limits, payload-size limits, timeouts and abuse controls.
- Redaction of secrets and document content from logs.
- Locked-document denial enforced on device regardless of cloud claims.
- Explicit confirmation for destructive bulk operations.
- Security tests for unauthorized, expired, revoked, cross-user and disconnected-device cases.

## Delivery phases

### Phase 0 — Existing local MCP baseline
Present on feature/mcp-server: loopback-only MCP endpoint, random bearer token, read tools, write tools behind a local toggle. This is not remote access.

### Phase 1 — Cloud gateway contract
Define JSON-RPC relay envelope, device pairing lifecycle, account/device/client identity, error mapping, timeouts and revocation. Add protocol tests before connecting Android.

### Phase 2 — Cloud gateway implementation
Implement Worker + Durable Object relay, OAuth authorization, D1 metadata and deployment configuration. Deploy to a test environment and verify the remote MCP handshake and tools/list with an independent MCP client.

### Phase 3 — Android relay
Add a foreground/managed relay connection with reconnect/backoff, device credential storage, pairing UI, connection state and safe shutdown. Keep the local MCP listener bound to 127.0.0.1.

### Phase 4 — Optional encrypted sync
Implement opt-in sync selection, encrypted blob upload/download, revisions, tombstones, conflict UI and key recovery/device transfer. Test offline/online transitions and interrupted sync.

### Phase 5 — End-to-end validation
Test two Android devices, at least two independent MCP clients, per-client scopes, revocation, offline phone, conflict recovery, locked docs, large documents and network changes. Only then mark universal remote MCP ready.

## Definition of done

- A compatible remote client can complete initialize, tools/list and tools/call through the public HTTPS endpoint.
- The paired Android device is the only device receiving its account's relay commands.
- Revoking a client/device takes effect promptly.
- A disconnected phone returns a truthful unavailable error.
- Room remains usable with no network.
- Cloud contains ciphertext only for synced document bodies.
- Conflicts never silently discard edits.
- Automated tests and a real end-to-end test pass.
- No secret appears in Settings screenshots, logs, Git history or build artifacts.
