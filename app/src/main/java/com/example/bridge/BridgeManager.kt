package com.example.bridge

import android.os.Build
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class BridgeManager(
    private val store: BridgePreferencesStore,
    private val apiClient: BridgeApiClient,
    private val executor: RemoteBridgeExecutor
) {
    val configFlow: Flow<BridgeStoredConfig> = store.configFlow
    val runtimeStatus: StateFlow<BridgeRuntimeStatus> = store.runtimeStatus

    private val pollEngine: BridgePollEngine by lazy {
        BridgePollEngine(
            store = store,
            apiClient = apiClient,
            executor = executor,
            onAuthRejected = { rePairSilently() }
        )
    }

    suspend fun getSnapshot(): BridgeStoredConfig = store.getSnapshot()

    fun ensurePollingActive() {
        pollEngine.ensurePolling()
    }

    suspend fun rePairSilently(): Boolean {
        val snapshot = runCatching { store.getSnapshot() }.getOrNull() ?: return false
        if (snapshot.serverUrl.isBlank() || snapshot.userId.isBlank()) return false
        return pairDevice(snapshot.serverUrl, snapshot.userId).isSuccess
    }

    suspend fun syncServiceWithStoredPreference() {
        val snapshot = runCatching { store.getSnapshot() }.getOrNull() ?: return
        if (snapshot.bridgeEnabled) {
            if (snapshot.isPaired) {
                pollEngine.ensurePolling()
            } else if (rePairSilently()) {
                pollEngine.ensurePolling()
            }
        } else {
            pollEngine.stopPolling()
            store.updateRuntimeStatus {
                it.copy(
                    connectionState = if (snapshot.isPaired) {
                        BridgeConnectionState.DISCONNECTED
                    } else {
                        BridgeConnectionState.UNPAIRED
                    }
                )
            }
        }
    }

    suspend fun pairDevice(
        serverUrl: String,
        userId: String
    ): Result<BridgePairResponse> {
        val cleanUser = userId.trim()
        if (!Regex("^[A-Za-z0-9._:-]{3,64}$").matches(cleanUser)) {
            return Result.failure(
                IllegalArgumentException("Workspace / User ID must be 3–64 characters (letters, digits, ., _, :, -).")
            )
        }

        val normalizedUrl = runCatching { BridgeApiClient.normalizeBaseUrl(serverUrl) }
            .getOrElse { return Result.failure(it) }

        val snapshot = store.getSnapshot()
        val deviceName = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}"
            .trim()
            .ifBlank { "TxtPad Android" }
            .take(80)

        val response = apiClient.pairDevice(
            serverUrl = normalizedUrl,
            requestPayload = BridgePairRequest(
                userId = cleanUser,
                deviceId = snapshot.deviceId,
                deviceName = deviceName,
                appVersion = "1.0.0"
            )
        )

        return response.onSuccess { pairRes ->
            store.savePairing(
                serverUrl = normalizedUrl,
                userId = cleanUser,
                deviceId = snapshot.deviceId,
                deviceToken = pairRes.deviceToken
            )
            store.updateRuntimeStatus {
                it.copy(serverPersistenceMode = pairRes.persistence ?: it.serverPersistenceMode)
            }
        }.onFailure { err ->
            store.updateRuntimeStatus {
                it.copy(
                    connectionState = if (snapshot.isPaired) {
                        BridgeConnectionState.ERROR
                    } else {
                        BridgeConnectionState.UNPAIRED
                    },
                    lastErrorMessage = err.message
                )
            }
        }
    }

    suspend fun setBridgeEnabled(enabled: Boolean): Result<Unit> {
        return runCatching {
            var snapshot = store.getSnapshot()
            if (enabled && !snapshot.isPaired) {
                if (snapshot.serverUrl.isNotBlank() && snapshot.userId.isNotBlank()) {
                    pairDevice(snapshot.serverUrl, snapshot.userId).getOrThrow()
                    snapshot = store.getSnapshot()
                } else {
                    throw IllegalStateException("Enter your MCP Server URL first.")
                }
            }
            store.setBridgeEnabled(enabled)
            if (enabled) {
                store.updateRuntimeStatus {
                    it.copy(connectionState = BridgeConnectionState.CONNECTING, lastErrorMessage = null)
                }
                pollEngine.ensurePolling()
            } else {
                pollEngine.stopPolling()
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = if (snapshot.isPaired) {
                            BridgeConnectionState.DISCONNECTED
                        } else {
                            BridgeConnectionState.UNPAIRED
                        },
                        lastErrorMessage = null
                    )
                }
            }
        }
    }

    suspend fun unpairDevice() {
        pollEngine.stopPolling()
        store.clearPairing()
    }
}
