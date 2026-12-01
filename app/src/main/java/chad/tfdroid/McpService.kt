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

/** Owns the listener and tunnel independently of any activity. */
class McpService : Service() {
    private class ServerRun {
        var listener: LocalServer? = null
        var tunnel: GroxTunnel? = null
        var failure: String? = null
    }

    private val model get() = (application as TFDroidApplication).model
    private val main = Handler(Looper.getMainLooper())
    private var active: ServerRun? = null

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
            val run = active
            if (run != null) {
                if (run.tunnel != null) run.tunnel?.stop() else run.listener?.stop()
                finishIfClosed(run)
            } else {
                model.listenerClosed(null)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (active != null) return START_NOT_STICKY
        val config = model.takeStartConfig()
        if (config == null) {
            // A foreground-service start must be acknowledged even if it was cancelled.
            try { promote("Server stopped") } catch (_: Exception) { }
            model.listenerClosed(null)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val run = ServerRun()
        active = run
        try {
            promote("Starting MCP server")
            val listener = LocalServer(
                applicationContext, config.host, config.port, config.authMode, config.origin, config.bearer,
                publicOrigin = config.grox?.url,
                onReady = { main.post {
                    if (active === run && model.status == ServerStatus.Starting) {
                        if (config.grox == null) announceReady() else startGrox(run, config.grox, config.port)
                    }
                } },
                onRequest = { code -> main.post { model.responseCompleted(code) } },
                onToolLog = { level, message -> main.post { model.recordLog(level, message) } },
                onClosed = { error -> main.post {
                    if (active === run) {
                        run.listener = null
                        if (error != null) run.failure = error
                        run.tunnel?.stop()
                        finishIfClosed(run)
                    }
                } },
            )
            run.listener = listener
            listener.start()
        } catch (e: Exception) {
            run.listener = null
            run.failure = "Could not start foreground service (${e.javaClass.simpleName})."
            finishIfClosed(run)
        }
        return START_NOT_STICKY
    }

    private fun startGrox(run: ServerRun, config: ProviderConfig, port: Int) {
        val tunnel = GroxTunnel(
            onProgress = { message -> main.post {
                if (active === run) model.startupProgress(message)
            } },
            onReady = { url -> main.post {
                if (active === run) announceReady(url)
            } },
            onClosed = { error -> main.post {
                if (active === run) {
                    run.tunnel = null
                    if (error != null && run.failure == null) run.failure = error
                    run.listener?.stop()
                    finishIfClosed(run)
                }
            } },
        )
        run.tunnel = tunnel
        try {
            tunnel.start(config.url, config.credential, port)
        } catch (_: Exception) {
            run.tunnel = null
            run.failure = "Could not start Grox."
            run.listener?.stop()
            finishIfClosed(run)
        }
    }

    private fun announceReady(publicOrigin: String? = null) {
        if (model.status != ServerStatus.Starting) return
        model.listenerReady(publicOrigin)
        getSystemService(NotificationManager::class.java).notify(ID, notification("MCP server running"))
    }

    private fun finishIfClosed(run: ServerRun) {
        if (active !== run || run.listener != null || run.tunnel != null) return
        active = null
        model.listenerClosed(run.failure)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promote(message: String) {
        val notice = notification(message)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, notice)
    }

    override fun onDestroy() {
        active?.let {
            model.markStopping()
            it.tunnel?.stop()
            it.listener?.stop()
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
