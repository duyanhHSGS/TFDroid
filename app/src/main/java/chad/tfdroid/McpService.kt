package chad.tfdroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Owns the listener independently of any activity. */
class McpService : Service() {
    private val model get() = (application as TFDroidApplication).model
    private val main = Handler(Looper.getMainLooper())
    private var listener: LocalServer? = null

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
            .addAction(Notification.Action.Builder(null, "Stop server", stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            model.markStopping()
            val active = listener
            if (active != null) active.stop() else {
                model.listenerClosed(null)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (listener != null) return START_NOT_STICKY
        val config = model.takeStartConfig()
        if (config == null) {
            // A foreground-service start must be acknowledged even if it was cancelled.
            try { promote("Server stopped") } catch (_: Exception) { }
            model.listenerClosed(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            promote("Starting MCP server")
            listener = LocalServer(
                applicationContext, config.host, config.port, config.authMode, config.origin, config.bearer,
                onReady = { main.post {
                    model.listenerReady()
                    if (model.status == ServerStatus.Running) {
                        getSystemService(NotificationManager::class.java).notify(ID, notification("MCP server running"))
                    }
                } },
                onRequest = { code -> main.post { model.responseCompleted(code) } },
                onToolLog = { level, message -> main.post { model.recordLog(level, message) } },
                onClosed = { error -> main.post {
                    listener = null
                    model.listenerClosed(error)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } },
            ).also { it.start() }
        } catch (e: Exception) {
            listener?.stop()
            listener = null
            model.listenerClosed("Could not start foreground service (${e.javaClass.simpleName}).")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun promote(message: String) {
        val notice = notification(message)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notice)
    }

    override fun onDestroy() {
        listener?.let {
            model.markStopping()
            it.stop()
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
