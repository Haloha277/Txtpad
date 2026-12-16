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
 * Coordinates the outbound HTTPS long-poll loop safely in a supervised IO coroutine scope
 * owned by TxtPadApplication / BridgeManager.
 * Includes silent auto-re-pair on 401/403 and immediate burst draining for chained MCP calls.
 */
class BridgePollEngine(
    private val store: BridgePreferencesStore,
    private val apiClient: BridgeApiClient,
    private val executor: RemoteBridgeExecutor,
    private val onAuthRejected: suspend () -> Boolean = { false },
    private val onShouldStopService: () -> Unit = {}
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
        var authRecoveryAttempts = 0
        var nextWaitMs = 6_000L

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
                waitMs = nextWaitMs
            )

            pollResult.onSuccess { poll ->
                failureStreak = 0
                authRecoveryAttempts = 0
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = BridgeConnectionState.ONLINE,
                        lastHeartbeatEpochMs = System.currentTimeMillis(),
                        lastErrorMessage = null,
                        serverPersistenceMode = poll.persistence ?: it.serverPersistenceMode
                    )
                }

                if (poll.commands.isNotEmpty()) {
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
                    // Drain any follow-up MCP tool call immediately without waiting.
                    nextWaitMs = 0L
                } else {
                    nextWaitMs = 6_000L
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                nextWaitMs = 6_000L

                if (err is BridgeHttpException && (err.statusCode == 401 || err.statusCode == 403)) {
                    if (authRecoveryAttempts < 3) {
                        authRecoveryAttempts += 1
                        val rePaired = runCatching { onAuthRejected() }.getOrDefault(false)
                        if (rePaired) {
                            failureStreak = 0
                            delay(150L)
                            return@onFailure
                        }
                    }
                    runCatching { store.setBridgeEnabled(false) }
                    store.updateRuntimeStatus {
                        it.copy(
                            connectionState = BridgeConnectionState.ERROR,
                            lastErrorMessage = "Device authorization rejected by server. Check server URL / User ID and tap Pair."
                        )
                    }
                    onShouldStopService()
                    return
                }

                failureStreak += 1
                if (failureStreak == 1) {
                    // Quick silent retry for transient edge/socket blips without flashing errors.
                    delay(350L)
                } else {
                    val backoffMs = minOf(
                        5_000L,
                        500L shl (failureStreak - 2).coerceAtMost(4)
                    ) + Random.nextLong(50L, 250L)

                    store.updateRuntimeStatus {
                        it.copy(
                            connectionState = BridgeConnectionState.ERROR,
                            lastErrorMessage = err.message ?: "Network unreachable; reconnecting…"
                        )
                    }
                    delay(backoffMs)
                }
            }
        }
    }
}
