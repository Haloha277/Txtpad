# Android TxtPad Integration Guide (Remote Bridge Contract)

This document defines the exact outbound HTTP/JSON contract required for the Android **TxtPad** client to connect to the TxtPad MCP Server without opening any public ports, requiring a public IP, or uploading local documents to the cloud.

---

## 1. Architecture Summary

```text
ChatGPT  ──(HTTPS + OAuth 2.1 Bearer)──▶  Vercel MCP Server (/mcp)
                                                 │
                                     [In-flight Command Queue]
                                                 ▲
Android TxtPad App  ──(Outbound HTTPS Long-Poll)─┘
        │
        ▼
Local Room + SAF + Keystore Vault (.txt files stay on device)
```

- **Zero Inbound Ports on Android**: TxtPad initiates **only outbound HTTPS requests**.
- **Privacy Preservation**: Document metadata and content are transmitted only in ephemeral in-flight command/response payloads over TLS and are never persisted in any cloud database.
- **Lock Enforcement**: Locked/encrypted documents (`isLocked == true`) in TxtPad **must** return `DOCUMENT_LOCKED` unless explicitly unlocked locally by the user.

---

## 2. Step-by-Step Android Client Protocol

### Step 1: Pair Device (`POST /api/bridge/pair`)

Called once when the user enables **ChatGPT MCP Sync** in TxtPad Settings.

**Request:**
```json
{
  "userId": "txtpad-default-user",
  "deviceId": "pixel9-android-uuid",
  "deviceName": "Pixel 9 Pro",
  "appVersion": "1.0.0"
}
```

**Response (`201 Created`):**
```json
{
  "deviceToken": "tp_dev_<signed_payload>",
  "expiresIn": 7776000,
  "device": {
    "userId": "txtpad-default-user",
    "deviceId": "pixel9-android-uuid",
    "deviceName": "Pixel 9 Pro",
    "lastHeartbeatAt": 1765840000000,
    "online": true
  }
}
```
Store `deviceToken` in Android `EncryptedSharedPreferences` / Keystore-backed storage.

---

### Step 2: Outbound Long-Poll Loop (`GET /api/bridge/commands?waitMs=12000`)

While TxtPad Remote Bridge is active (e.g., foreground service or active editor session):

**Headers:**
```http
X-TxtPad-Device-Token: tp_dev_<signed_payload>
```

Each poll automatically refreshes the device heartbeat (`lastHeartbeatAt`).

**Response (`200 OK`):**
```json
{
  "serverTime": 1765840001000,
  "deviceId": "pixel9-android-uuid",
  "commands": [
    {
      "requestId": "req_a1b2c3d4e5f6",
      "userId": "txtpad-default-user",
      "deviceId": "pixel9-android-uuid",
      "action": "read_document",
      "payload": {
        "documentId": "42"
      },
      "createdAt": 1765840000500,
      "expiresAt": 1765840015500,
      "attempt": 1
    }
  ]
}
```

If `commands` is empty, immediately issue the next long-poll request (or back off exponentially on network errors: `1s -> 2s -> 4s -> max 30s`).

---

### Step 3: Execute Locally & Submit Response (`POST /api/bridge/responses`)

Execute each command against TxtPad's local Room + SAF layer (`DocumentRepository`), check `expiresAt > System.currentTimeMillis()`, and post the result back with `requestId` correlation.

**Headers:**
```http
Content-Type: application/json
X-TxtPad-Device-Token: tp_dev_<signed_payload>
X-Request-Nonce: <unique-uuid-per-attempt>
```

**Success Body:**
```json
{
  "requestId": "req_a1b2c3d4e5f6",
  "ok": true,
  "data": {
    "document": {
      "id": "42",
      "name": "notes.txt",
      "extension": "txt",
      "folder": "Work",
      "tags": ["sprint"],
      "updatedAt": "2026-12-15T12:00:00.000Z",
      "sizeBytes": 128,
      "isFavorite": true,
      "isLocked": false,
      "content": "Plain text body..."
    }
  }
}
```

**Error Body (e.g., Locked Document):**
```json
{
  "requestId": "req_a1b2c3d4e5f6",
  "ok": false,
  "error": {
    "code": "DOCUMENT_LOCKED",
    "message": "Document is locked by user PIN/AES vault.",
    "retryable": false
  }
}
```

---

## 3. Command Payload Contracts

| Action | Request `payload` | Expected `data` |
|---|---|---|
| `list_documents` | `{ folder?, tag?, favoritesOnly?, includeLocked?, limit?, cursor? }` | `{ documents: DocumentSummary[], nextCursor?: string \| null, totalCount?: number }` |
| `search_documents` | `{ query, searchContent?, includeSnippet?, folder?, tag?, limit? }` | `{ matches: Array<DocumentSummary & { matchedIn?, snippet? }> }` |
| `read_document` | `{ documentId }` | `{ document: DocumentSummary & { content: string } }` |
| `create_document` | `{ name, content, folder?, tags? }` | `{ document: DocumentSummary }` |
| `update_document` | `{ documentId, content, expectedUpdatedAt? }` | `{ document: DocumentSummary }` |
| `append_document` | `{ documentId, content, separator? }` | `{ document: DocumentSummary }` |
| `rename_document` | `{ documentId, newName }` | `{ document: DocumentSummary }` |

### Standard Error Codes

- `DOCUMENT_LOCKED` — Note is PIN/AES-locked on Android; do not decrypt remotely.
- `NOT_FOUND` — Document ID does not exist locally.
- `CONFLICT` — Optimistic `expectedUpdatedAt` check failed.
- `PERMISSION_DENIED` — SAF URI permission revoked or unauthorized.
- `VALIDATION_ERROR` — Invalid filename/payload rejected by device.
- `STORAGE_ERROR` — Local disk / SAF I/O failure.

---

## 4. Recommended Android Libraries & Reconnection Strategy

- **HTTP Client**: OkHttp `4.12+` with `readTimeout = 20s` (above server `waitMs = 12s`).
- **Lifecycle**: Foreground Service (`dataSync`) or `WorkManager` / active lifecycle coroutine scope when user toggles **Bridge Online**.
- **Reconnect Backoff**: Exponential backoff with jitter (`min(30_000, 1000 * 2^attempt) + random(0..500)ms`) on network drops; reset `attempt = 0` on any `200 OK`.
- **Heartbeat**: If not long-polling continuously, send `POST /api/bridge/heartbeat` every `25s` so the server maintains accurate online status (`DEVICE_OFFLINE_TTL_MS = 45000ms`).
