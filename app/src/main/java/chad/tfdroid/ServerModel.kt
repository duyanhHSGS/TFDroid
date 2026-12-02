package chad.tfdroid

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.ui.Appearance
import chad.tfdroid.ui.ThemePalette
import chad.tfdroid.ui.UiScale
import chad.tfdroid.auth.AuthConfig
import chad.tfdroid.auth.AuthMode
import chad.tfdroid.auth.CallerAccess
import chad.tfdroid.tools.Capability
import chad.tfdroid.tools.CapabilityRegistry
import chad.tfdroid.tools.ShellBackend
import chad.tfdroid.tools.managementStatus
import chad.tfdroid.listener.ListenerController
import chad.tfdroid.listener.ListenerStatus
import chad.tfdroid.forwarding.ForwardingController

enum class LogLevel(val label: String) { Debug("Debug"), Info("Info"), Warning("Warning"), Error("Error") }
data class LogEntry(val time: Long, val level: LogLevel, val message: String) {
    fun formatted(): String {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(time))
        return "$stamp [${level.name.uppercase()}] $message"
    }
}

class ServerModel(private val application: Application) {
    private val prefs = application.getSharedPreferences("settings", 0)
    init { prefs.edit().remove("publicOrigin").apply() }
    private val registry = CapabilityRegistry(application)
    internal var management by mutableStateOf(managementStatus(application))
        private set

    fun refreshCapabilities() {
        capabilityStates = registry.snapshot(summaryCaller)
        anonymousExecutableCount = countAnonymousExecutables()
        shellBackend = registry.shellBackend
        management = managementStatus(application)
    }

    internal fun changeCapability(capability: Capability, enabled: Boolean) {
        registry.setEnabled(capability, enabled)
        refreshCapabilities()
    }

    internal fun changeShellBackend(backend: ShellBackend) {
        registry.setShellBackend(backend)
        refreshCapabilities()
    }

    private val summaryCaller: CallerAccess get() =
        if ((auth.activeMode ?: auth.mode) == AuthMode.None) CallerAccess.Anonymous else CallerAccess.Authenticated

    private fun countAnonymousExecutables(): Int? = if ((auth.activeMode ?: auth.mode) == AuthMode.Both) {
        registry.snapshot(CallerAccess.Anonymous).sumOf { it.executableTools.size }
    } else null

    internal val listener = ListenerController(application, registry, ::recordLog)
    internal val forwarding = ForwardingController(application, ::recordLog)
    var logLevel by mutableStateOf(readEnum("level", LogLevel.Info))
        private set
    internal val auth = AuthConfig(application)
    internal var capabilityStates by mutableStateOf(registry.snapshot(summaryCaller))
        private set
    internal var anonymousExecutableCount by mutableStateOf(countAnonymousExecutables())
        private set
    internal var shellBackend by mutableStateOf(registry.shellBackend)
        private set
    var appearance by mutableStateOf(readEnum("appearance", Appearance.Dark))
        private set
    var palette by mutableStateOf(readEnum("palette", ThemePalette.Lagoon))
        private set
    var uiScale by mutableStateOf(UiScale.normalize(prefs.getInt(
        "uiScale", if (prefs.getString("fontSize", null) == "Large") 110 else UiScale.DEFAULT,
    )))
        private set
    var developerMode by mutableStateOf(prefs.getBoolean("developerMode", false))
        private set
    var logs by mutableStateOf(listOf(LogEntry(System.currentTimeMillis(), LogLevel.Info, "Configuration loaded.")))
        private set

    private inline fun <reified T : Enum<T>> readEnum(key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: fallback

    internal val listenerStartIssue: String?
        get() = listener.config.validationError ?: auth.validationError.takeIf { auth.policy == null }
    internal val canStartListener: Boolean get() = listenerStartIssue == null

    fun changeLevel(value: LogLevel) {
        logLevel = value
        prefs.edit().putString("level", value.name).apply()
    }

    internal fun applyAuth() {
        if (auth.apply()) refreshCapabilities()
    }

    internal fun connectForwarding() {
        val binding = listener.activeAddress.takeIf { listener.status == ListenerStatus.Running }
        forwarding.connect(binding?.host, binding?.port)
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
        if (listener.inProgress || !canStartListener) return
        if (auth.policy == null && !auth.apply()) return
        if (!listener.prepareStart()) return
        refreshCapabilities()
        try {
            application.startForegroundService(Intent(application, McpService::class.java).setAction(McpService.START))
        } catch (e: Exception) {
            listener.closed("Could not start foreground service (${e.javaClass.simpleName}).")
        }
    }

    internal fun recordLog(level: LogLevel, message: String) = log(level, message)

    fun stop() {
        if (listener.status != ListenerStatus.Running && listener.status != ListenerStatus.Starting) return
        listener.markStopping()
        try {
            application.startService(Intent(application, McpService::class.java).setAction(McpService.STOP))
        } catch (_: IllegalStateException) {
            forwarding.disconnect()
            listener.stop()
        }
    }
}
