package chad.tfdroid.listener

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.auth.AuthConfig
import chad.tfdroid.tools.CapabilityRegistry
import java.net.URI
import chad.tfdroid.LogLevel

internal enum class ListenerStatus(val label: String) {
    Stopped("Stopped"), Starting("Starting"), Running("Running"), Stopping("Stopping"), Error("Error")
}

internal class ListenerController(
    private val context: Context,
    private val registry: CapabilityRegistry,
    private val log: (LogLevel, String) -> Unit,
) {
    val config = ListenerConfig(context)
    private val main = Handler(Looper.getMainLooper())
    private var server: LocalServer? = null
    private var pendingStart: ListenerAddress? = null
    var status by mutableStateOf(ListenerStatus.Stopped)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var activeAddress by mutableStateOf<ListenerAddress?>(null)
        private set
    var startedAt by mutableStateOf<Long?>(null)
        private set
    var requests by mutableStateOf(0L)
        private set
    var notFoundRequests by mutableStateOf(0L)
        private set
    var successfulRequests by mutableStateOf(0L)
        private set

    val inProgress: Boolean get() =
        status == ListenerStatus.Starting || status == ListenerStatus.Running || status == ListenerStatus.Stopping

    fun prepareStart(): Boolean {
        if (inProgress) return false
        pendingStart = config.address ?: return false
        error = null
        status = ListenerStatus.Starting
        requests = 0
        successfulRequests = 0
        notFoundRequests = 0
        log(LogLevel.Info, "Starting local MCP listener.")
        return true
    }

    fun takeStartAddress(): ListenerAddress? =
        pendingStart.takeIf { status == ListenerStatus.Starting }.also { pendingStart = null }

    fun start(
        address: ListenerAddress,
        auth: AuthConfig,
        publicOrigin: () -> URI?,
        onReady: () -> Unit,
        onClosed: () -> Unit,
    ) {
        lateinit var instance: LocalServer
        instance = LocalServer(
            context, registry, address, auth, publicOrigin,
            onReady = { main.post {
                if (server === instance && status == ListenerStatus.Starting) {
                    activeAddress = address
                    startedAt = SystemClock.elapsedRealtime()
                    status = ListenerStatus.Running
                    log(LogLevel.Info, "Listening on ${address.authority}.")
                    onReady()
                }
            } },
            onRequest = { code -> main.post {
                if (server === instance) {
                    requests++
                    if (code == 200) successfulRequests++
                    if (code == 404) notFoundRequests++
                    log(if (code >= 400) LogLevel.Warning else LogLevel.Debug, "HTTP response: $code")
                }
            } },
            onToolLog = { level, message -> main.post { log(level, message) } },
            onClosed = { failure -> main.post {
                if (server === instance) {
                    closed(failure)
                    onClosed()
                }
            } },
        )
        server = instance
        instance.start()
    }

    fun markStopping() {
        if (inProgress) status = ListenerStatus.Stopping
    }

    fun stop() {
        markStopping()
        val instance = server
        if (instance == null) closed(null) else instance.stop()
    }

    fun closed(failure: String?) {
        server = null
        pendingStart = null
        activeAddress = null
        startedAt = null
        error = failure
        status = if (failure == null) ListenerStatus.Stopped else ListenerStatus.Error
        log(if (failure == null) LogLevel.Info else LogLevel.Error, failure ?: "Listener stopped.")
    }
}
