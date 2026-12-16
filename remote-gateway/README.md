# TxtPad Remote MCP Gateway

This service is the first deployable gateway slice for the hybrid remote MCP architecture.

## Important status

This gateway implements OAuth authorization-code with PKCE (S256), dynamic client registration, an explicit browser consent screen, bearer access tokens, revocation, MCP protected-resource metadata, JSON-RPC Streamable HTTP POST handling, and an outbound WebSocket device relay. This is a standards-oriented implementation, not proof of universal client compatibility: each client still needs an end-to-end conformance test.

The current first slice supports:
- `GET /healthz`
- `POST /v1/admin/pairing-codes` (admin bearer)
- `POST /v1/device/register` (self-service registration for a new TxtPad device)
- `POST /v1/device/pair` (legacy one-time pairing code exchange)
- `WS /device` (device bearer in Authorization header)
- Legacy admin-issued bearer client grants remain available for private testing; OAuth is the preferred client authorization flow.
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

## Pair a TxtPad device

1. Deploy the gateway and keep its HTTPS URL.
2. In TxtPad Settings → AI Integration · MCP, enter the gateway HTTPS URL.
3. Tap **Pair device**, then **Connect relay**. The device credential is encrypted with Android Keystore.
4. Keep TxtPad open while using the relay; the first Android release does not yet run a foreground relay service.

OAuth-capable MCP clients register dynamically at `/oauth/register`, then use the advertised authorization server metadata and PKCE flow. The browser consent page lets the user select an online paired device and approve requested document scopes.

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

## Remaining work before production

- Validate OAuth discovery and PKCE against the exact remote MCP clients you intend to use; protocol implementations vary.
- Add per-user account identity, explicit device ownership and multi-device management. Current pairing is a single-owner prototype and should remain private until ownership boundaries are implemented.
- Expand rate limiting beyond device registration/pairing, add audit events and administration UI, and review consent/session CSRF protections before public multi-user use.
- Add client ownership and device ownership relationship; this initial prototype is single-owner and should only be deployed in a private test environment.
- Add an Android foreground relay service with robust reconnect/backoff and a visible notification; current relay runs in the app process and is not guaranteed to survive Android background process reclamation.
- Complete real-device lifecycle tests (pair, reconnect, unpair/revoke, offline recovery) and end-to-end tests with the exact MCP clients you intend to use.
- Add automated integration tests with a real MCP client and Android emulator/device.
- Add encrypted cloud sync separately. This gateway does not sync document content to cloud storage; documents remain on the Android device.

## Local run

```sh
npm install
ADMIN_API_KEY='replace-with-long-random-secret' PUBLIC_BASE_URL='https://localhost' npm start
```
