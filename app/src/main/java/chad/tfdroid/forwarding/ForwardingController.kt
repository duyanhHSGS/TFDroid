package chad.tfdroid.forwarding

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.GroxTunnel
import chad.tfdroid.LogLevel
import java.net.URI

internal enum class ForwardingStatus(val label: String) {
    Inactive("Inactive"), Connecting("Connecting"), Connected("Connected"),
    Disconnecting("Disconnecting"), Error("Error")
}

internal class ForwardingController(context: Context, private val log: (LogLevel, String) -> Unit) {
    val config = ForwardingConfig(context)
    private val main = Handler(Looper.getMainLooper())
    private var tunnel: GroxTunnel? = null
    private var activeSettings by mutableStateOf<ProviderConfig?>(null)
    var status by mutableStateOf(ForwardingStatus.Inactive)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf<String?>(null)
        private set
    var activeOrigin by mutableStateOf<String?>(null)
        private set

    @Volatile
    var requestOrigin: URI? = null
        private set

    val available: Boolean get() = GroxTunnel.available
    val pendingChanges: Boolean get() = activeSettings?.let {
        config.provider != Forwarding.Ngrok || !it.matches(config.grox)
    } ?: false

    fun connect(listenerHost: String?, listenerPort: Int?) {
        if (tunnel != null || config.provider != Forwarding.Ngrok) return
        val compatibilityError = when {
            !available -> "Grox is unavailable on this build."
            listenerHost == null || listenerPort == null -> "Start the listener before connecting Grox."
            !supportsLoopback(listenerHost) -> "Grox requires the listener to accept IPv4 loopback at 127.0.0.1."
            !config.isValid -> "Enter a Grox HTTPS URL and authtoken."
            !config.isSaved -> "Save Grox settings before connecting."
            else -> null
        }
        if (compatibilityError != null) {
            closed(compatibilityError)
            return
        }
        val settings = config.connectionSettings() ?: return
        status = ForwardingStatus.Connecting
        error = null
        progress = "Connecting to Grox..."
        activeSettings = settings
        requestOrigin = URI(settings.url)
        val worker = GroxTunnel(
            onProgress = { message -> main.post {
                if (status == ForwardingStatus.Connecting) {
                    progress = message
                    log(LogLevel.Info, message)
                }
            } },
            onReady = { url -> main.post {
                if (status == ForwardingStatus.Connecting) {
                    activeOrigin = url
                    progress = null
                    status = ForwardingStatus.Connected
                    log(LogLevel.Info, "Grox connected.")
                }
            } },
            onClosed = { failure -> main.post { closed(failure) } },
        )
        tunnel = worker
        try {
            worker.start(settings.url, settings.credential, requireNotNull(listenerPort))
        } catch (_: Exception) {
            closed("Could not start Grox.")
        }
    }

    fun disconnect() {
        val worker = tunnel ?: return
        requestOrigin = null
        activeOrigin = null
        progress = null
        status = ForwardingStatus.Disconnecting
        worker.stop()
    }

    private fun closed(failure: String?) {
        val wasRunning = tunnel != null
        tunnel = null
        requestOrigin = null
        activeOrigin = null
        activeSettings = null
        progress = null
        error = failure
        status = if (failure == null) ForwardingStatus.Inactive else ForwardingStatus.Error
        if (failure != null) log(LogLevel.Error, failure)
        else if (wasRunning) log(LogLevel.Info, "Grox disconnected.")
    }

    private fun supportsLoopback(host: String): Boolean =
        host == "127.0.0.1" || host == "0.0.0.0" || host.equals("localhost", ignoreCase = true)
}
