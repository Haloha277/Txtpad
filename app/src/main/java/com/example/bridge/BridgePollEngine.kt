package com.example.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Coordinates the outbound HTTPS long-poll loop safely in a supervised IO coroutine scope.
 * Shared by both BridgeSyncService (when foreground service is active) and BridgeManager
 * (as an immediate, crash-proof in-app fallback if OEM/OS restricts foreground services).
 */
class BridgePollEngine(
    private val store: BridgePreferencesStore,
    private val apiClient: BridgeApiClient,
    private val executor: RemoteBridgeExecutor,
    private val onShouldStopService: () -> Unit
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable is CancellationException) return@CoroutineExceptionHandler
        store.updateRuntimeStatus {
            it.copy(
                connectionState = BridgeConnectionState.ERROR,
                lastErrorMessage = throwable.message ?: "Bridge sync interrupted; retrying…"
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val lock = Any()
    private var pollJob: Job? = null

    fun ensurePolling() {
        synchronized(lock) {
            if (pollJob?.isActive == true) return
            pollJob = scope.launch { runOutboundPollLoop() }
        }
    }

    fun stopPolling() {
        synchronized(lock) {
            pollJob?.cancel()
            pollJob = null
        }
    }

    private suspend fun runOutboundPollLoop() {
        var failureStreak = 0

        while (scope.isActive) {
            val config = runCatching { store.getSnapshot() }.getOrNull()
            if (config == null || !config.bridgeEnabled || !config.isPaired || config.deviceToken.isNullOrBlank()) {
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = if (config?.isPaired == true) {
                            BridgeConnectionState.DISCONNECTED
                        } else {
                            BridgeConnectionState.UNPAIRED
                        }
                    )
                }
                onShouldStopService()
                return
            }

            if (failureStreak == 0) {
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = if (it.lastHeartbeatEpochMs == 0L) {
                            BridgeConnectionState.CONNECTING
                        } else {
                            BridgeConnectionState.ONLINE
                        }
                    )
                }
            }

            val pollResult = apiClient.pollCommands(
                serverUrl = config.serverUrl,
                deviceToken = config.deviceToken,
                waitMs = 12_000L
            )

            pollResult.onSuccess { poll ->
                failureStreak = 0
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = BridgeConnectionState.ONLINE,
                        lastHeartbeatEpochMs = System.currentTimeMillis(),
                        lastErrorMessage = null
                    )
                }

                for (cmd in poll.commands) {
                    val reply = executor.execute(cmd)
                    apiClient.submitResponse(
                        serverUrl = config.serverUrl,
                        deviceToken = config.deviceToken,
                        payload = reply
                    ).onSuccess {
                        runCatching { store.incrementHandledCount(cmd.action) }
                    }.onFailure { err ->
                        store.updateRuntimeStatus {
                            it.copy(lastErrorMessage = err.message)
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err

                if (err is BridgeHttpException && (err.statusCode == 401 || err.statusCode == 403)) {
                    runCatching { store.setBridgeEnabled(false) }
                    store.updateRuntimeStatus {
                        it.copy(
                            connectionState = BridgeConnectionState.ERROR,
                            lastErrorMessage = "Device authorization expired or rejected. Re-pair device."
                        )
                    }
                    onShouldStopService()
                    return
                }

                failureStreak += 1
                val backoffMs = minOf(
                    30_000L,
                    1_000L shl (failureStreak - 1).coerceAtMost(5)
                ) + Random.nextLong(100L, 600L)

                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = BridgeConnectionState.ERROR,
                        lastErrorMessage = err.message ?: "Network unreachable; retrying…"
                    )
                }
                delay(backoffMs)
            }
        }
    }
}
