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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Play-compliant Foreground Service (foregroundServiceType="dataSync") that keeps the
 * outbound HTTPS long-poll channel open while the user explicitly enables ChatGPT MCP Bridge Sync.
 */
class BridgeSyncService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val appContainer = (application as? TxtPadApplication)?.container
        if (intent?.action == ACTION_STOP) {
            appContainer?.bridgeManager?.let { manager ->
                serviceScope.launch {
                    runCatching { manager.setBridgeEnabled(false) }
                }
            }
            stopBridgeGracefully()
            return START_NOT_STICKY
        }

        val foregroundStarted = runCatching {
            ensureNotificationChannel()
            val notification = buildNotification(getString(R.string.mcp_bridge_notif_body))
            val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
        }.isSuccess

        if (!foregroundStarted) {
            // Do not crash the app if Android/OEM blocks or rejects Foreground Service start;
            // BridgePollEngine continues polling cleanly inside the app while open.
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        appContainer?.bridgeManager?.ensurePollingActive()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Required safety for Android 15+ dataSync foreground service execution limit.
        stopBridgeGracefully()
    }

    private fun stopBridgeGracefully() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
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
            .setSmallIcon(R.drawable.ic_stat_bridge_sync)
            .setContentTitle(getString(R.string.mcp_bridge_notif_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingOpen)
            .addAction(R.drawable.ic_stat_bridge_sync, "Disconnect", pendingStop)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "txtpad_mcp_bridge"
        private const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.example.bridge.ACTION_START"
        const val ACTION_STOP = "com.example.bridge.ACTION_STOP"

        fun start(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, BridgeSyncService::class.java).apply {
                    action = ACTION_START
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BridgeSyncService::class.java))
            }
        }
    }
}
