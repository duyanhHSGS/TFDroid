package chad.tfdroid

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import kotlinx.serialization.json.*

internal enum class Capability(
    val label: String,
    val implemented: Boolean = false,
    val permission: String? = null,
    val feature: String? = null,
    val access: String = "Standard",
    val selectable: Boolean = false,
) {
    Battery("Battery", true, selectable = true),
    Device("Device information", true, selectable = true),
    Sensors("Sensors", true, selectable = true),
    Environment("Environment snapshot"),
    Camera("Camera", permission = Manifest.permission.CAMERA, feature = PackageManager.FEATURE_CAMERA_ANY, access = "Local capture session"),
    Microphone("Microphone", permission = Manifest.permission.RECORD_AUDIO, feature = PackageManager.FEATURE_MICROPHONE, access = "Local capture session"),
    Speaker("Speaker and TTS", permission = Manifest.permission.MODIFY_AUDIO_SETTINGS),
    Flashlight("Flashlight", permission = Manifest.permission.CAMERA, feature = PackageManager.FEATURE_CAMERA_FLASH),
    Vibration("Vibration", permission = Manifest.permission.VIBRATE),
    Network("Network diagnostics", permission = Manifest.permission.ACCESS_NETWORK_STATE),
    Location("Location", permission = Manifest.permission.ACCESS_COARSE_LOCATION, feature = PackageManager.FEATURE_LOCATION, access = "Local permission"),
    Files("Files", access = "Selected files and directories"),
    Applications("Applications", access = "Android package visibility / owner policies"),
    Screen("Screen sharing", access = "System capture approval"),
    Notifications("Notifications", permission = Manifest.permission.POST_NOTIFICATIONS),
    Policy("Device policy", true, access = "Status only; Device Owner for policy changes", selectable = true),
    Shell("Application shell", true, access = "App UID · Bearer OAuth only", selectable = true),
    Diagnostics("MCP diagnostics", true, selectable = true),
}

internal data class CapabilityState(
    val capability: Capability,
    val hardwareAvailable: Boolean?,
    val enabled: Boolean,
    val permissionStatus: String,
) {
    val available: Boolean get() = capability.implemented && hardwareAvailable != false && enabled
    val status: String get() = when {
        hardwareAvailable == false -> "Hardware unavailable"
        !capability.implemented -> "Not available"
        !enabled -> "Disabled"
        else -> "Available"
    }
    val toolNames: List<String> get() = when (capability) {
        Capability.Battery -> listOf("get_battery")
        Capability.Device -> listOf("get_device_info", "get_memory_info")
        Capability.Sensors -> listOf("get_available_sensors")
        Capability.Policy -> listOf("get_device_management_status")
        Capability.Shell -> listOf("run_terminal")
        Capability.Diagnostics -> listOf("get_server_status", "get_capabilities")
        else -> emptyList()
    }
    fun json() = buildJsonObject {
        put("id", capability.name.lowercase(java.util.Locale.ROOT))
        put("label", capability.label)
        put("implemented", capability.implemented)
        put("hardware_available", hardwareAvailable?.let(::JsonPrimitive) ?: JsonNull)
        put("enabled", enabled)
        put("available", available)
        put("permission_status", permissionStatus)
        put("access", capability.access)
        put("status", status)
        putJsonArray("tools") {
            if (capability != Capability.Shell || permissionStatus == "App sandbox") {
                toolNames.forEach { add(it) }
            }
        }
    }
}

internal class CapabilityRegistry(private val context: Context, private val listenerAuth: AuthMode? = null) {
    private val prefs = context.getSharedPreferences("capabilities", Context.MODE_PRIVATE)

    private fun shellAuthenticated(): Boolean = listenerAuth?.let { it == AuthMode.OAuth }
        ?: (context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("authMode", null) == AuthMode.OAuth.name)

    fun enabled(capability: Capability): Boolean =
        capability.implemented && (capability != Capability.Shell || shellAuthenticated()) &&
            (!capability.selectable || prefs.getBoolean(capability.name, true))

    fun setEnabled(capability: Capability, enabled: Boolean) {
        if (capability.selectable) prefs.edit().putBoolean(capability.name, enabled).apply()
    }

    private fun permission(capability: Capability): String {
        if (capability == Capability.Shell) return if (shellAuthenticated()) "App sandbox" else "Select Bearer OAuth"
        if (capability == Capability.Location) {
            return when {
                permissionGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> "Precise"
                permissionGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION) -> "Approximate"
                else -> "Not granted"
            }
        }
        if (capability == Capability.Network) {
            return if (permissionGranted(context, Manifest.permission.ACCESS_NETWORK_STATE) &&
                permissionGranted(context, Manifest.permission.ACCESS_WIFI_STATE)) "Granted" else "Not granted"
        }
        val name = capability.permission ?: return "Not required"
        if (name == Manifest.permission.POST_NOTIFICATIONS) {
            val manager = context.getSystemService(NotificationManager::class.java)
            return if (manager?.areNotificationsEnabled() == true) "Allowed" else "Not allowed"
        }
        return if (permissionGranted(context, name)) "Granted" else "Not granted"
    }

    fun state(capability: Capability): CapabilityState {
        val hardware = when (capability) {
            Capability.Sensors -> context.getSystemService(SensorManager::class.java)
                ?.getSensorList(Sensor.TYPE_ALL)?.isNotEmpty() == true
            else -> capability.feature?.let(context.packageManager::hasSystemFeature)
        }
        return CapabilityState(capability, hardware, enabled(capability), permission(capability))
    }

    fun snapshot(): List<CapabilityState> = Capability.entries.map(::state)

    fun json() = buildJsonObject {
        put("management", managementStatus(context).json())
        putJsonArray("capabilities") { snapshot().forEach { add(it.json()) } }
    }
}

internal fun permissionGranted(context: Context, name: String): Boolean =
    context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

internal enum class RuntimePermission(val label: String) {
    Camera("Camera"),
    Microphone("Microphone"),
    Location("Location"),
    Bluetooth("Bluetooth"),
    Notifications("Notifications");

    val permissions: List<String> get() = when (this) {
        Camera -> listOf(Manifest.permission.CAMERA)
        Microphone -> listOf(Manifest.permission.RECORD_AUDIO)
        Location -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        Bluetooth -> if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else emptyList()
        Notifications -> if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
    }

    fun status(context: Context): String = when {
        this == Location && permissionGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> "Precise"
        this == Location && permissionGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION) -> "Approximate"
        this == Bluetooth && Build.VERSION.SDK_INT < 31 -> when {
            !permissionGranted(context, Manifest.permission.BLUETOOTH) ||
                !permissionGranted(context, Manifest.permission.BLUETOOTH_ADMIN) -> "Not granted"
            !permissionGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) -> "Location needed for scanning"
            else -> "Granted"
        }
        this == Notifications && Build.VERSION.SDK_INT < 33 ->
            if (context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true) "Allowed" else "Disabled"
        permissions.all { permissionGranted(context, it) } -> "Granted"
        else -> "Not granted"
    }

    fun needsRequest(context: Context): Boolean =
        permissions.any { !permissionGranted(context, it) }
}
