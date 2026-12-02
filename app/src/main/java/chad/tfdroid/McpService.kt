package chad.tfdroid

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Keeps the listener alive independently of the activity. */
class McpService : Service() {
    private val model get() = (application as TFDroidApplication).model
    private var ownsListener = false

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(message: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "MCP server", NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, McpService::class.java).setAction(STOP), flags)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_server)
            .setContentTitle("TFDroid")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop listener", stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            if (ownsListener) {
                model.forwarding.disconnect()
                model.listener.stop()
            }
            return START_NOT_STICKY
        }
        if (ownsListener) return START_NOT_STICKY
        val address = model.listener.takeStartAddress()
        try {
            promote(if (address == null) "Listener stopped" else "Starting MCP listener")
            if (address == null) {
                model.listener.closed(null)
                finishListener()
                return START_NOT_STICKY
            }
            ownsListener = true
            model.listener.start(
                address, model.auth, { model.forwarding.requestOrigin },
                onReady = ::announceReady,
                onClosed = {
                    model.auth.endListenerRun()
                    if (ownsListener) finishListener()
                },
            )
        } catch (e: Exception) {
            model.listener.closed("Could not start the MCP listener (${e.javaClass.simpleName}).")
            finishListener()
        }
        return START_NOT_STICKY
    }

    private fun announceReady() {
        if (Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            getSystemService(NotificationManager::class.java).notify(ID, notification("MCP listener running"))
        }
    }

    private fun finishListener() {
        ownsListener = false
        model.forwarding.disconnect()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promote(message: String) {
        val notice = notification(message)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notice)
    }

    override fun onDestroy() {
        if (ownsListener) {
            ownsListener = false
            model.forwarding.disconnect()
            model.listener.stop()
        }
        super.onDestroy()
    }

    companion object {
        internal const val START = "chad.tfdroid.START_SERVER"
        internal const val STOP = "chad.tfdroid.STOP_SERVER"
        private const val CHANNEL = "mcp_server"
        private const val ID = 6767
    }
}
