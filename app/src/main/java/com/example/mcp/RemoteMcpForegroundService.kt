package com.example.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.TxtPadApplication

/**
 * Owns the user-enabled Remote MCP connection independently of the Activity lifecycle.
 * The Android MCP listener remains bound to 127.0.0.1; only the outbound WSS relay is persistent.
 */
class RemoteMcpForegroundService : Service() {
    private var startedLocalMcp = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelay()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startAsForeground()
        startRelay()
        return START_STICKY
    }

    private fun startRelay() {
        val app = application as TxtPadApplication
        val container = app.container
        if (!container.remoteMcpRelay.isPaired()) {
            publishStatus(false, container.mcpServer.isRunning())
            stopSelf()
            return
        }

        try {
            if (!container.mcpServer.isRunning()) {
                container.mcpServer.start()
                startedLocalMcp = true
            }
            val endpoint = container.mcpServer.endpoint()
            val token = container.mcpServer.getAccessToken()
                ?: throw IllegalStateException("Local MCP access token is unavailable.")
            container.remoteMcpRelay.connect(endpoint, token) { connected ->
                publishStatus(connected, container.mcpServer.isRunning())
                updateNotification(connected)
            }
            publishStatus(container.remoteMcpRelay.isConnected(), container.mcpServer.isRunning())
        } catch (error: Exception) {
            publishStatus(false, container.mcpServer.isRunning())
            updateNotification(false, error.message)
        }
    }

    private fun stopRelay() {
        val container = (application as TxtPadApplication).container
        container.remoteMcpRelay.disconnect()
        if (startedLocalMcp) {
            container.mcpServer.stop()
            startedLocalMcp = false
        }
        publishStatus(false, container.mcpServer.isRunning())
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun publishStatus(connected: Boolean, localRunning: Boolean) {
        sendBroadcast(
            Intent(ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(EXTRA_CONNECTED, connected)
                .putExtra(EXTRA_LOCAL_RUNNING, localRunning)
        )
    }

    private fun startAsForeground() {
        val notification = buildNotification(false)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(connected: Boolean, detail: String? = null) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(connected, detail))
    }

    private fun buildNotification(connected: Boolean, detail: String? = null): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, RemoteMcpForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val status = when {
            detail != null -> "Relay paused: $detail"
            connected -> "Connected · documents remain on this device"
            else -> "Connecting · waiting for secure gateway"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("TxtPad Remote MCP")
            .setContentText(status)
            .setStyle(NotificationCompat.BigTextStyle().bigText(status))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Stop connection", stop)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Remote MCP connection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the user-enabled TxtPad remote connection available while the screen is off."
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // Release resources if Android destroys the service but leaves the app process alive.
        // START_STICKY can recreate the service and establish a fresh relay session.
        stopRelay()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.txtpad.action.STOP_REMOTE_MCP"
        const val ACTION_STATUS = "com.example.txtpad.action.REMOTE_MCP_STATUS"
        const val EXTRA_CONNECTED = "connected"
        const val EXTRA_LOCAL_RUNNING = "local_running"
        private const val CHANNEL_ID = "txtpad_remote_mcp"
        private const val NOTIFICATION_ID = 4107
    }
}
