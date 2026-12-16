package com.example.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.TxtPadApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Play-compliant Foreground Service (foregroundServiceType="dataSync") that keeps an outbound
 * HTTPS long-poll channel open while the user explicitly enables ChatGPT MCP Bridge Sync.
 */
class BridgeSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBridgeGracefully()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification(getString(R.string.mcp_bridge_notif_body))
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)

        if (pollJob?.isActive != true) {
            pollJob = serviceScope.launch { runOutboundPollLoop() }
        }
        return START_STICKY
    }

    private suspend fun runOutboundPollLoop() {
        val appContainer = (application as TxtPadApplication).container
        val store = appContainer.bridgePreferencesStore
        val apiClient = appContainer.bridgeApiClient
        val executor = appContainer.remoteBridgeExecutor

        var failureStreak = 0

        while (serviceScope.isActive) {
            val config = store.getSnapshot()
            if (!config.bridgeEnabled || !config.isPaired || config.deviceToken.isNullOrBlank()) {
                store.updateRuntimeStatus {
                    it.copy(
                        connectionState = if (config.isPaired) {
                            BridgeConnectionState.DISCONNECTED
                        } else {
                            BridgeConnectionState.UNPAIRED
                        }
                    )
                }
                stopBridgeGracefully()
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
                        store.incrementHandledCount(cmd.action)
                    }.onFailure { err ->
                        store.updateRuntimeStatus {
                            it.copy(lastErrorMessage = err.message)
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err

                if (err is BridgeHttpException && (err.statusCode == 401 || err.statusCode == 403)) {
                    store.setBridgeEnabled(false)
                    store.updateRuntimeStatus {
                        it.copy(
                            connectionState = BridgeConnectionState.ERROR,
                            lastErrorMessage = "Device authorization expired or rejected. Re-pair device."
                        )
                    }
                    stopBridgeGracefully()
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

    private fun stopBridgeGracefully() {
        pollJob?.cancel()
        pollJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.mcp_bridge_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows when TxtPad Remote Bridge is actively waiting for ChatGPT MCP commands."
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BridgeSyncService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.mcp_bridge_notif_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingOpen)
            .addAction(0, "Disconnect", pendingStop)
            .build()
    }

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "txtpad_mcp_bridge"
        private const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.example.bridge.ACTION_START"
        const val ACTION_STOP = "com.example.bridge.ACTION_STOP"

        fun start(context: Context) {
            val intent = Intent(context, BridgeSyncService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeSyncService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
