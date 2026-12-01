package chad.tfdroid

import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.ui.Appearance
import chad.tfdroid.ui.ThemePalette
import chad.tfdroid.ui.UiScale
import java.net.URI
import java.security.SecureRandom

enum class Forwarding(val label: String, val urlLabel: String, val credentialLabel: String?) {
    Local("Local only", "", null),
    Ngrok("ngrok", "ngrok URL", "ngrok authtoken"),
    Cloudflare("Cloudflare Tunnel", "Public hostname", "Tunnel token"),
    OpenAI("OpenAI Secure Tunnel", "Public URL", "Tunnel credential"),
    Custom("Custom", "Custom public URL", null)
}
enum class LogLevel(val label: String) { Debug("Debug"), Info("Info"), Warning("Warning"), Error("Error") }
enum class ServerStatus(val label: String) { Stopped("Stopped"), Starting("Starting"), Running("Running"), Stopping("Stopping"), Error("Error") }
data class LogEntry(val time: Long, val level: LogLevel, val message: String) {
    fun formatted(): String {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(time))
        return "$stamp [${level.name.uppercase()}] $message"
    }
}

data class ProviderConfig(val url: String = "", val credential: String = "")

internal fun urlHost(host: String): String = if (':' in host) "[$host]" else host

private data class ListenerAddress(val host: String, val port: Int) {
    val authority: String get() = "${urlHost(host)}:$port"
    val endpointBase: String get() = "http://${urlHost(when (host) {
        "0.0.0.0" -> "127.0.0.1"
        "::" -> "::1"
        else -> host
    })}:$port"
}

internal data class ServerConfig(
    val host: String, val port: Int, val authMode: AuthMode,
    val origin: String?, val bearer: String?,
    val grox: ProviderConfig?,
)

class ServerModel(private val application: Application) {
    private val prefs = application.getSharedPreferences("settings", 0)
    init { prefs.edit().remove("publicOrigin").apply() }
    private var pendingStart: ServerConfig? = null
    private val registry = CapabilityRegistry(application)
    internal var capabilityStates by mutableStateOf(registry.snapshot())
        private set
    internal var management by mutableStateOf(managementStatus(application))
        private set

    fun refreshCapabilities() {
        capabilityStates = registry.snapshot()
        management = managementStatus(application)
    }

    internal fun changeCapability(capability: Capability, enabled: Boolean) {
        registry.setEnabled(capability, enabled)
        refreshCapabilities()
    }

    var status by mutableStateOf(ServerStatus.Stopped)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var startingMessage by mutableStateOf<String?>(null)
        private set
    var forwarding by mutableStateOf(readEnum("forwarding", Forwarding.Local))
        private set
    var host by mutableStateOf(prefs.getString("host", "127.0.0.1") ?: "127.0.0.1")
        private set
    private var activeAddress by mutableStateOf<ListenerAddress?>(null)
    private var activeGroxOrigin by mutableStateOf<String?>(null)
    var port by mutableStateOf(prefs.getString("port", "6767") ?: "6767")
        private set
    var logLevel by mutableStateOf(readEnum("level", LogLevel.Info))
        private set
    var authMode by mutableStateOf(readEnum("authMode", if (prefs.getBoolean("oauth", false)) AuthMode.OAuth else AuthMode.None))
        private set
    private val credentials = CredentialStore(application)
    private val initialBearer = runCatching { credentials.read("bearer") }
    private var savedBearer by mutableStateOf(initialBearer.getOrDefault(""))
    var bearer by mutableStateOf(savedBearer)
        private set
    var credentialError by mutableStateOf(if (initialBearer.isFailure) "Could not load bearer." else null)
        private set
    val bearerSaved: Boolean get() = bearer == savedBearer && credentialError == null
    val bearerValid: Boolean get() = bearer.length in 32..256 && bearer.matches(Regex("[A-Za-z0-9._~+/-]+=*"))
    private val localOrigin: String? get() = (activeAddress ?: configuredAddress)?.endpointBase
    val endpointOrigin: String? get() = when (forwarding) {
        Forwarding.Local -> localOrigin
        Forwarding.Ngrok -> activeGroxOrigin
        else -> null
    }
    val oauthOrigin: String? get() = if (forwarding == Forwarding.Ngrok) activeGroxOrigin ?: ngrokOrigin else localOrigin
    val oauthEndpoint: String? get() = authMode.protectedPath?.let { path -> oauthOrigin?.plus(path) }
    var appearance by mutableStateOf(readEnum("appearance", Appearance.Dark))
        private set
    var palette by mutableStateOf(readEnum("palette", ThemePalette.Lagoon))
        private set
    var uiScale by mutableStateOf(UiScale.normalize(prefs.getInt(
        "uiScale", if (prefs.getString("fontSize", null) == "Large") 110 else UiScale.DEFAULT,
    )))
        private set
    private val initialNgrok = runCatching {
        val fields = credentials.read("ngrok").split('\n', limit = 2)
        ProviderConfig(fields.first(), fields.getOrElse(1) { "" })
    }
    private var savedNgrok by mutableStateOf(initialNgrok.getOrDefault(ProviderConfig()))
    var ngrokCredentialError by mutableStateOf(if (initialNgrok.isFailure) "Could not load Grox settings." else null)
        private set
    var providers by mutableStateOf(Forwarding.entries.associateWith {
        if (it == Forwarding.Ngrok) savedNgrok else ProviderConfig()
    })
        private set
    private val ngrokConfig: ProviderConfig get() = providers.getValue(Forwarding.Ngrok)
    val ngrokAvailable: Boolean get() = GroxTunnel.available
    val ngrokOrigin: String? get() = canonicalHttpsOrigin(ngrokConfig.url)
    val ngrokSaved: Boolean get() = ngrokConfig == savedNgrok && ngrokCredentialError == null
    val ngrokValid: Boolean get() = ngrokOrigin != null && ngrokConfig.credential.isNotEmpty() &&
        ngrokConfig.credential.all { it in '!'..'~' }
    var developerMode by mutableStateOf(prefs.getBoolean("developerMode", false))
        private set
    var startedAt by mutableStateOf<Long?>(null)
        private set
    var requests by mutableStateOf(0L)
        private set
    var notFoundRequests by mutableStateOf(0L)
        private set
    var successfulRequests by mutableStateOf(0L)
        private set
    var logs by mutableStateOf(listOf(LogEntry(System.currentTimeMillis(), LogLevel.Info, "Configuration loaded.")))
        private set

    private inline fun <reified T : Enum<T>> readEnum(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: fallback

    val busy: Boolean get() = status in setOf(ServerStatus.Starting, ServerStatus.Running, ServerStatus.Stopping)
    val portNumber: Int? get() = port.toIntOrNull()?.takeIf { it in 1024..65535 }
    val hostName: String? get() {
        val value = host.trim().removeSurrounding("[", "]")
        if (value.isEmpty() || '%' in value) return null
        val authority = urlHost(value)
        return try {
            val uri = URI("http://$authority")
            value.takeIf { uri.host != null && uri.rawAuthority == authority && uri.port == -1 && uri.rawUserInfo == null && uri.rawPath.isEmpty() && uri.rawQuery == null && uri.rawFragment == null }
        } catch (_: java.net.URISyntaxException) { null }
    }
    private val configuredAddress: ListenerAddress? get() {
        val name = if (forwarding == Forwarding.Ngrok) "127.0.0.1" else hostName ?: return null
        return ListenerAddress(name, portNumber ?: return null)
    }
    val activeListener: String? get() = activeAddress?.authority
    val pendingAddressChange: Boolean get() = activeAddress?.let { it != configuredAddress } ?: false
    val configuredEndpoint: String? get() = configuredAddress?.endpointBase?.plus("/mcp")
    val endpoint: String? get() = endpointOrigin?.plus("/mcp")
    val healthEndpoint: String? get() = endpointOrigin?.plus("/health")
    val blockedReason: String? get() = when {
        forwarding == Forwarding.Local && hostName == null -> "Enter a valid host address."
        portNumber == null -> "Enter a port from 1024 to 65535."
        forwarding != Forwarding.Local && forwarding != Forwarding.Ngrok -> "${forwarding.label} forwarding is unavailable."
        forwarding == Forwarding.Ngrok && !ngrokAvailable -> "Grox is unavailable on this build."
        forwarding == Forwarding.Ngrok && !ngrokValid -> "Enter a Grox HTTPS URL and authtoken."
        forwarding == Forwarding.Ngrok && !ngrokSaved -> "Save Grox settings."
        authMode != AuthMode.None && !bearerValid -> "Enter a bearer of at least 32 characters."
        authMode != AuthMode.None && !bearerSaved -> "Save the bearer."
        else -> null
    }
    val arguments: String get() = "--host ${configuredAddress?.host ?: host}\n--port $port\n--forwarding ${forwarding.name.lowercase()}\n--auth ${authMode.name.lowercase()}\n--log-level ${logLevel.name.lowercase()}"

    fun changeForwarding(value: Forwarding) { if (!busy) { forwarding = value; prefs.edit().putString("forwarding", value.name).apply() } }
    fun changeHost(value: String) {
        if (value.length <= 253 && value.none(Char::isISOControl)) {
            host = value
            clearAddressError()
            prefs.edit().putString("host", value).apply()
        }
    }
    fun changePort(value: String) {
        if (value.length <= 5 && value.all { it in '0'..'9' }) {
            port = value
            clearAddressError()
            prefs.edit().putString("port", value).apply()
        }
    }
    private fun clearAddressError() {
        if (status == ServerStatus.Error) { status = ServerStatus.Stopped; failure = null }
    }
    fun changeLevel(value: LogLevel) { if (!busy) { logLevel = value; prefs.edit().putString("level", value.name).apply() } }
    fun changeAuthMode(value: AuthMode) {
        if (!busy) {
            authMode = value
            clearAddressError()
            prefs.edit().putString("authMode", value.name).remove("oauth").apply()
            refreshCapabilities()
        }
    }
    fun changeBearer(value: String) {
        if (!busy && value.length <= 256 && value.none(Char::isISOControl)) {
            bearer = value
            clearAddressError()
        }
    }
    fun saveBearer() {
        if (busy || !bearerValid) return
        try {
            credentials.write("bearer", bearer)
            savedBearer = bearer
            credentialError = null
            clearAddressError()
        } catch (_: Exception) {
            credentialError = "Could not save bearer."
        }
    }
    fun generateBearer() {
        if (!busy) {
            val bytes = ByteArray(64)
            SecureRandom().nextBytes(bytes)
            bearer = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            saveBearer()
        }
    }
    fun changeProviderUrl(value: String) {
        if (!busy && value.length <= 512) {
            providers = providers + (forwarding to providers.getValue(forwarding).copy(url = value))
            // URLs may contain secrets; retain only in memory.
        }
    }
    fun changeCredential(value: String) {
        if (!busy && value.length <= 2048) providers = providers + (forwarding to providers.getValue(forwarding).copy(credential = value))
    }
    fun saveNgrok() {
        if (busy || !ngrokValid) return
        val config = ProviderConfig(requireNotNull(ngrokOrigin), ngrokConfig.credential)
        try {
            credentials.write("ngrok", "${config.url}\n${config.credential}")
            savedNgrok = config
            providers = providers + (Forwarding.Ngrok to config)
            ngrokCredentialError = null
            clearAddressError()
        } catch (_: Exception) {
            ngrokCredentialError = "Could not save Grox settings."
        }
    }
    fun changeAppearance(value: Appearance) { appearance = value; prefs.edit().putString("appearance", value.name).apply() }
    fun changePalette(value: ThemePalette) {
        palette = value
        prefs.edit().putString("palette", value.name).apply()
    }
    fun changeScale(value: Int) {
        val normalized = UiScale.normalize(value)
        if (uiScale == normalized) return
        uiScale = normalized
        prefs.edit().putInt("uiScale", normalized).remove("fontSize").apply()
    }
    fun resetAppearance() {
        palette = ThemePalette.Lagoon
        appearance = Appearance.Dark
        uiScale = UiScale.DEFAULT
        prefs.edit().putString("palette", palette.name).putString("appearance", appearance.name)
            .putInt("uiScale", uiScale).remove("fontSize").apply()
    }
    fun changeDeveloperMode(enabled: Boolean) {
        developerMode = enabled
        prefs.edit().putBoolean("developerMode", enabled).apply()
    }
    fun clearLogs() { logs = emptyList() }
    private fun log(level: LogLevel, message: String) {
        if (level.ordinal >= logLevel.ordinal) logs = (logs + LogEntry(System.currentTimeMillis(), level, message)).takeLast(200)
    }
    fun start() {
        if (busy || blockedReason != null) return
        val address = configuredAddress ?: return
        failure = null
        startingMessage = "Starting MCP listener..."
        activeAddress = address
        val grox = savedNgrok.takeIf { forwarding == Forwarding.Ngrok }
        pendingStart = ServerConfig(
            address.host, address.port, authMode,
            if (authMode == AuthMode.None) null else grox?.url ?: address.endpointBase,
            if (authMode == AuthMode.None) null else savedBearer,
            grox,
        )
        status = ServerStatus.Starting
        requests = 0
        successfulRequests = 0
        notFoundRequests = 0
        startedAt = null
        log(LogLevel.Info, "Starting local MCP server.")
        try {
            application.startForegroundService(Intent(application, McpService::class.java).setAction(McpService.START))
        } catch (e: Exception) {
            listenerClosed("Could not start foreground service (${e.javaClass.simpleName}).")
        }
    }

    internal fun takeStartConfig(): ServerConfig? =
        pendingStart.takeIf { status == ServerStatus.Starting }.also { pendingStart = null }

    internal fun startupProgress(message: String) {
        if (status != ServerStatus.Starting) return
        startingMessage = message
        log(LogLevel.Info, message)
    }

    internal fun listenerReady(publicOrigin: String? = null) {
        if (status != ServerStatus.Starting) return
        activeGroxOrigin = publicOrigin
        startingMessage = null
        startedAt = SystemClock.elapsedRealtime()
        status = ServerStatus.Running
        log(LogLevel.Info, "Listening on ${activeAddress?.authority}.")
    }

    internal fun responseCompleted(code: Int) {
        requests++
        if (code == 200) successfulRequests++
        if (code == 404) notFoundRequests++
        log(if (code >= 400) LogLevel.Warning else LogLevel.Debug, "HTTP response: $code")
    }

    internal fun recordLog(level: LogLevel, message: String) = log(level, message)

    internal fun listenerClosed(error: String?) {
        pendingStart = null
        activeAddress = null
        activeGroxOrigin = null
        startingMessage = null
        startedAt = null
        failure = error
        status = if (error == null) ServerStatus.Stopped else ServerStatus.Error
        log(if (error == null) LogLevel.Info else LogLevel.Error, error ?: "Server stopped.")
    }

    internal fun markStopping() {
        if (busy) status = ServerStatus.Stopping
    }

    fun stop() {
        if (status != ServerStatus.Running && status != ServerStatus.Starting) return
        markStopping()
        application.startService(Intent(application, McpService::class.java).setAction(McpService.STOP))
    }
}

private fun canonicalHttpsOrigin(value: String): String? {
    val uri = try {
        URI(value.trim())
    } catch (_: java.net.URISyntaxException) {
        return null
    }
    val host = uri.host ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.port !in listOf(-1, 443) || uri.rawPath !in listOf("", "/") ||
        uri.rawQuery != null || uri.rawFragment != null || '.' !in host || ':' in host) return null
    return "https://${host.lowercase(java.util.Locale.ROOT)}"
}
