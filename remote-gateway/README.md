# TxtPad Remote MCP Gateway

This service is the first deployable gateway slice for the hybrid remote MCP architecture.

## Important status

This gateway currently implements a bearer-token-protected JSON-RPC/MCP subset and an outbound WebSocket device relay. It is **not yet a complete production OAuth 2.1 MCP authorization server**. Do not claim ChatGPT, Claude, Google AI Studio, or every MCP client can connect until each client's authorization requirements are implemented and tested. Some clients require OAuth discovery and authorization-code/PKCE; static bearer tokens are not universally accepted.

The current first slice supports:
- `GET /healthz`
- `POST /v1/admin/pairing-codes` (admin bearer)
- `POST /v1/device/pair` (one-time pairing code)
- `WS /device` (device bearer in Authorization header)
- `POST /v1/admin/clients` (admin bearer; issues one-time client token)
- `DELETE /v1/admin/clients/:id` (revoke client)
- `POST /mcp` (bearer-authenticated JSON-RPC initialize, ping, tools/list, tools/call)

## Deploy on Railway

Set:
- `PORT`: Railway injects this.
- `PUBLIC_BASE_URL`: generated HTTPS service URL, e.g. `https://txtpad-mcp-gateway.up.railway.app`.
- `ADMIN_API_KEY`: random secret of at least 32 characters.
- `DATA_DIR`: persistent volume path, recommended `/data`.

Mount a Railway volume at `/data`. The SQLite database contains token hashes, pairing metadata and client grants; raw client/device tokens are returned once and never stored.

Build command: `npm install`
Start command: `npm start`
Healthcheck: `/healthz`

## Device relay envelope

Gateway -> Android:
```json
{ "type":"tool_request", "id":"uuid", "payload":{"name":"read_document","arguments":{"document_id":"..."},"client_id":"...","scopes":["documents:read"]} }
```

Android -> Gateway:
```json
{ "type":"tool_result", "id":"uuid", "result":{"text":"...","isError":false} }
```

Android must validate the allowed tool, verify scopes again, deny locked documents, and execute through TxtPadRepository. It must initiate an outbound WSS connection and store the device token using Android Keystore. Never bind a new public HTTP listener on the phone.

## Security gaps before production

- Implement full OAuth 2.1 authorization-code + PKCE, authorization-server metadata, protected-resource metadata, client registration and consent UI.
- Add per-user account identity and multi-device selection. This first slice currently routes to the most recently active paired device in the database, which is not sufficient for multi-account production use.
- Add rate limiting, audit events, admin UI, robust session handling and CSRF protections.
- Add client ownership and device ownership relationship; this initial prototype is single-owner and should only be deployed in a private test environment.
- Implement Android foreground relay service, reconnect/backoff, pairing UI, scope enforcement and Keystore storage.
- Add automated integration tests with a real MCP client and Android emulator/device.
- Add encrypted cloud sync separately. This gateway does not sync document content to cloud storage; documents remain on the Android device.

## Local run

```sh
npm install
ADMIN_API_KEY='replace-with-long-random-secret' PUBLIC_BASE_URL='https://localhost' npm start
```
