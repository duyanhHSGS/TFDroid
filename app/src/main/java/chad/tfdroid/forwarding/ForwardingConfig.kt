package chad.tfdroid.forwarding

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.CredentialStore
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

internal enum class Forwarding(val label: String) { Local("Local"), Ngrok("Grox") }

internal class ProviderConfig(val url: String = "", val credential: String = "") {
    fun matches(other: ProviderConfig): Boolean = url == other.url && credential == other.credential
}

internal class ForwardingConfig(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val credentials = CredentialStore(context)
    private val stored = runCatching {
        val fields = credentials.read("ngrok").split('\n', limit = 2)
        ProviderConfig(fields.first(), fields.getOrElse(1) { "" })
    }
    private var saved by mutableStateOf(stored.getOrDefault(ProviderConfig()))
    var error by mutableStateOf(if (stored.isFailure) "Could not load Grox settings." else null)
        private set
    var provider by mutableStateOf(Forwarding.entries.firstOrNull {
        it.name == prefs.getString("forwarding", null)
    } ?: Forwarding.Local)
        private set
    var grox by mutableStateOf(saved)
        private set

    val origin: String? get() = canonicalHttpsOrigin(grox.url)
    val isSaved: Boolean get() = grox.matches(saved) && error == null
    val isValid: Boolean get() = origin != null && grox.credential.isNotEmpty() &&
        grox.credential.all { it in '!'..'~' }

    fun changeProvider(value: Forwarding) {
        provider = value
        prefs.edit().putString("forwarding", value.name).apply()
    }

    fun changeUrl(value: String) {
        if (value.length <= 512) grox = ProviderConfig(value, grox.credential)
    }

    fun changeCredential(value: String) {
        if (value.length <= 2048) grox = ProviderConfig(grox.url, value)
    }

    fun saveGrox() {
        if (!isValid) return
        val config = ProviderConfig(requireNotNull(origin), grox.credential)
        try {
            credentials.write("ngrok", "${config.url}\n${config.credential}")
            saved = config
            grox = config
            error = null
        } catch (_: Exception) {
            error = "Could not save Grox settings."
        }
    }

    fun connectionSettings(): ProviderConfig? =
        saved.takeIf { provider == Forwarding.Ngrok && isValid && isSaved }
}

private fun canonicalHttpsOrigin(value: String): String? {
    val uri = try {
        URI(value.trim())
    } catch (_: URISyntaxException) {
        return null
    }
    val host = uri.host ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        (uri.port != -1 && uri.port != 443) || (uri.rawPath.isNotEmpty() && uri.rawPath != "/") ||
        uri.rawQuery != null || uri.rawFragment != null || '.' !in host || ':' in host) return null
    return "https://${host.lowercase(Locale.ROOT)}"
}
