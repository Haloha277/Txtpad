package com.example.bridge

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

enum class BridgeConnectionState(val label: String) {
    UNPAIRED("Not Paired"),
    DISCONNECTED("Offline"),
    CONNECTING("Connecting…"),
    ONLINE("Online"),
    ERROR("Reconnecting")
}

@Serializable
data class BridgePairRequest(
    val userId: String,
    val deviceId: String,
    val deviceName: String,
    val appVersion: String = "1.0.0"
)

@Serializable
data class BridgeDeviceStatus(
    val userId: String,
    val deviceId: String,
    val deviceName: String,
    val appVersion: String? = null,
    val lastHeartbeatAt: Long = 0L,
    val pairedAt: Long = 0L,
    val online: Boolean = false
)

@Serializable
data class BridgePairResponse(
    val deviceToken: String,
    val expiresIn: Long,
    val device: BridgeDeviceStatus,
    val persistence: String? = null
)

@Serializable
data class BridgeCommandEnvelope(
    val requestId: String,
    val userId: String,
    val deviceId: String,
    val action: String,
    val payload: JsonObject = JsonObject(emptyMap()),
    val idempotencyKey: String? = null,
    val createdAt: Long = 0L,
    val expiresAt: Long = 0L,
    val attempt: Int = 1
)

@Serializable
data class BridgeCommandsPollResponse(
    val serverTime: Long = 0L,
    val deviceId: String = "",
    val persistence: String? = null,
    val commands: List<BridgeCommandEnvelope> = emptyList()
)

@Serializable
data class BridgeErrorPayload(
    val code: String,
    val message: String,
    val retryable: Boolean = false
)

@Serializable
data class BridgeCommandResponsePayload(
    val requestId: String,
    val ok: Boolean,
    val data: JsonElement? = null,
    val error: BridgeErrorPayload? = null
)

@Serializable
data class BridgeDocumentSummary(
    val id: String,
    val name: String,
    val extension: String = "txt",
    val folder: String? = null,
    val tags: List<String> = emptyList(),
    val updatedAt: String,
    val sizeBytes: Long,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false
)

@Serializable
data class BridgeDocumentWithContent(
    val id: String,
    val name: String,
    val extension: String = "txt",
    val folder: String? = null,
    val tags: List<String> = emptyList(),
    val updatedAt: String,
    val sizeBytes: Long,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val content: String
)

@Serializable
data class BridgeSearchMatch(
    val id: String,
    val name: String,
    val extension: String = "txt",
    val folder: String? = null,
    val tags: List<String> = emptyList(),
    val updatedAt: String,
    val sizeBytes: Long,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val snippet: String? = null,
    val matchedIn: String? = null
)

data class BridgeStoredConfig(
    val serverUrl: String = "",
    val userId: String = "txtpad-default-user",
    val deviceId: String = "",
    val deviceToken: String? = null,
    val bridgeEnabled: Boolean = false,
    val handledCommandCount: Int = 0
) {
    val isPaired: Boolean
        get() = serverUrl.isNotBlank() && !deviceToken.isNullOrBlank()
}

data class BridgeRuntimeStatus(
    val connectionState: BridgeConnectionState = BridgeConnectionState.UNPAIRED,
    val lastHeartbeatEpochMs: Long = 0L,
    val lastCommandAction: String? = null,
    val lastErrorMessage: String? = null,
    val sessionCommandCount: Int = 0,
    val serverPersistenceMode: String? = null
)
