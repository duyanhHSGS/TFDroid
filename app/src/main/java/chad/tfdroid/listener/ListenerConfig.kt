package chad.tfdroid.listener

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URI
import java.net.URISyntaxException

internal fun urlHost(host: String): String =
    if (':' in host && !host.startsWith('[')) "[$host]" else host

internal data class ListenerAddress(val host: String, val port: Int) {
    val authority: String get() = "${urlHost(host)}:$port"
    val endpointBase: String get() {
        val endpointHost = when (host) {
            "0.0.0.0" -> "127.0.0.1"
            "::" -> "::1"
            else -> host
        }
        return "http://${urlHost(endpointHost)}:$port"
    }
}

internal class ListenerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var host by mutableStateOf(prefs.getString("host", "127.0.0.1") ?: "127.0.0.1")
        private set
    var port by mutableStateOf(prefs.getString("port", "6767") ?: "6767")
        private set

    val portNumber: Int? get() = port.toIntOrNull()?.takeIf { it in 1024..65535 }
    val hostName: String? get() {
        val value = host.trim().removeSurrounding("[", "]")
        if (value.isEmpty() || '%' in value) return null
        val authority = urlHost(value)
        val uri = try {
            URI("http://$authority")
        } catch (_: URISyntaxException) {
            return null
        }
        return value.takeIf {
            uri.host != null && uri.rawAuthority == authority && uri.port == -1 &&
                uri.rawUserInfo == null && uri.rawPath.isEmpty() && uri.rawQuery == null && uri.rawFragment == null
        }
    }

    val address: ListenerAddress? get() = hostName?.let { host -> portNumber?.let { ListenerAddress(host, it) } }
    val validationError: String? get() = when {
        hostName == null -> "Enter a valid host address."
        portNumber == null -> "Enter a port from 1024 to 65535."
        else -> null
    }

    fun changeHost(value: String) {
        if (value.length <= 253 && value.none(Char::isISOControl)) {
            host = value
            prefs.edit().putString("host", value).apply()
        }
    }

    fun changePort(value: String) {
        if (value.length <= 5 && value.all { it in '0'..'9' }) {
            port = value
            prefs.edit().putString("port", value).apply()
        }
    }
}
