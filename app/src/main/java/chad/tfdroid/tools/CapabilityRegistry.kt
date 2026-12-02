package chad.tfdroid.tools

import android.Manifest
import chad.tfdroid.auth.CallerAccess
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import androidx.core.content.edit
import kotlinx.serialization.json.*

internal enum class Capability(
    val label: String,
    val implemented: Boolean = false,
    val permission: String? = null,
    val feature: String? = null,
    val access: String = "Standard",
    val enabledByDefault: Boolean = true,
) {
    Battery("Battery", true),
    Device("Device information", true),
    Sensors("Sensors", true),
    Environment("Environment snapshot"),
    Camera("Camera", permission = Manifest.permission.CAMERA, feature = PackageManager.FEATURE_CAMERA_ANY, access = "Local capture session"),
    Microphone("Microphone", permission = Manifest.permission.RECORD_AUDIO, feature = PackageManager.FEATURE_MICROPHONE, access = "Local capture session"),
    Speaker("Media volume", true, permission = Manifest.permission.MODIFY_AUDIO_SETTINGS, enabledByDefault = false),
    Flashlight("Flashlight", true, permission = Manifest.permission.CAMERA, feature = PackageManager.FEATURE_CAMERA_FLASH, enabledByDefault = false),
    Vibration("Vibration", true, permission = Manifest.permission.VIBRATE, enabledByDefault = false),
    Network("Network diagnostics", permission = Manifest.permission.ACCESS_NETWORK_STATE),
    Location("Location", permission = Manifest.permission.ACCESS_COARSE_LOCATION, feature = PackageManager.FEATURE_LOCATION, access = "Local permission"),
    Files("Files", access = "Selected files and directories"),
    Applications("Applications", access = "Android package visibility / owner policies"),
    Screen("Screen sharing", access = "System capture approval"),
    Notifications("Notifications"),
    Policy("Device policy", true, access = "Additional policy tools require authentication and applicable Android grants"),
    Shell("Shell", true, access = "Authenticated clients only"),
    Diagnostics("MCP diagnostics", true),
}

internal enum class DeviceTool(val toolName: String, val capability: Capability, val requiresAuth: Boolean = false) {
    Battery("get_battery", Capability.Battery),
    Device("get_device_info", Capability.Device),
    Memory("get_memory_info", Capability.Device),
    Sensors("get_available_sensors", Capability.Sensors),
    Management("get_device_management_status", Capability.Policy),
    ServerStatus("get_server_status", Capability.Diagnostics),
    Capabilities("get_capabilities", Capability.Diagnostics),
    MediaVolume("get_media_volume", Capability.Speaker),
    SetMediaVolume("set_media_volume", Capability.Speaker),
    Flashlight("pulse_flashlight", Capability.Flashlight),
    Vibration("vibrate", Capability.Vibration),
    Shell("run_terminal", Capability.Shell, requiresAuth = true),
}

private val adminToolsByName = deviceAdminTools.associateBy { it.name }
private val protectedTools = DeviceTool.entries.filter { it.requiresAuth }.map { it.toolName }.toSet() + adminToolsByName.keys
private val toolNamesByCapability = Capability.entries.associateWith { capability ->
    DeviceTool.entries.filter { it.capability == capability }.map { it.toolName } +
        if (capability == Capability.Policy) adminToolsByName.keys else emptySet()
}
private val capabilityByTool = buildMap {
    toolNamesByCapability.forEach { (capability, names) -> names.forEach { put(it, capability) } }
}
internal val registeredToolNames: Set<String> = capabilityByTool.keys

internal data class ToolError(val code: String, val message: String)

internal data class CapabilityState(
    val capability: Capability,
    val hardwareAvailable: Boolean?,
    val enabled: Boolean,
    val permissionStatus: String,
    val unavailableReason: String?,
    val toolNames: List<String>,
    val executableTools: List<String>,
) {
    val available: Boolean get() = executableTools.isNotEmpty()
    val status: String get() = when {
        !capability.implemented -> "Not implemented"
        !enabled -> "Disabled"
        available -> "Available"
        else -> unavailableReason ?: "Unavailable"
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
        putJsonArray("tools") { executableTools.forEach { add(it) } }
        putJsonArray("registered_tools") { toolNames.forEach { add(it) } }
    }
}

internal class CapabilityRegistry(private val context: Context) {
    private val prefs = context.getSharedPreferences("capabilities", Context.MODE_PRIVATE)
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val admin = DeviceAdminControls(context)

    val shellBackend: ShellBackend
        get() {
            val name = settings.getString("shellBackend", null)
            return ShellBackend.entries.firstOrNull { it.name == name } ?: ShellBackend.Mtn
        }

    fun setShellBackend(backend: ShellBackend) {
        if (backend.available) settings.edit { putString("shellBackend", backend.name) }
    }

    fun setEnabled(capability: Capability, enabled: Boolean) {
        if (capability.implemented) prefs.edit { putBoolean(capability.name, enabled) }
    }

    private fun permission(capability: Capability, granted: Boolean): String {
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
        if (capability == Capability.Notifications) {
            val manager = context.getSystemService(NotificationManager::class.java)
            return if (manager?.areNotificationsEnabled() == true) "Allowed" else "Not allowed"
        }
        return when {
            capability.permission == null -> "Not required"
            granted -> "Granted"
            else -> "Not granted"
        }
    }

    private data class Requirements(
        val hardware: Boolean?,
        val granted: Boolean,
        val blocked: ToolError?,
        val fixedVolume: Boolean,
    )

    private fun requirements(capability: Capability): Requirements {
        val hardware = when (capability) {
            Capability.Sensors -> context.getSystemService(SensorManager::class.java)
                ?.getSensorList(Sensor.TYPE_ALL)?.isNotEmpty() == true
            Capability.Vibration -> deviceVibrator(context)?.hasVibrator() == true
            else -> capability.feature?.let(context.packageManager::hasSystemFeature)
        }
        val granted = capability.permission?.let { permissionGranted(context, it) } != false
        val audio = if (capability == Capability.Speaker) context.getSystemService(AudioManager::class.java) else null
        val backend = if (capability == Capability.Shell) shellBackend else null
        val blocked = when {
            hardware == false -> ToolError("hardware_unavailable", "Required hardware is unavailable.")
            !granted -> ToolError("permission_required", "Required Android permission is missing.")
            backend?.available == false -> ToolError("backend_unavailable", backend.status)
            capability == Capability.Speaker && audio == null -> ToolError("unavailable", "Android audio service is unavailable.")
            else -> null
        }
        return Requirements(hardware, granted, blocked, audio?.isVolumeFixed == true)
    }

    private fun enabled(capability: Capability): Boolean =
        capability.implemented && prefs.getBoolean(capability.name, capability.enabledByDefault)

    private fun authorizationError(name: String, caller: CallerAccess): ToolError? =
        if (caller == CallerAccess.Anonymous && name in protectedTools) {
            ToolError("authentication_required", "This tool requires an authenticated MCP endpoint.")
        } else null

    private fun runtimeError(name: String, requirements: Requirements): ToolError? {
        requirements.blocked?.let { return it }
        if (name == DeviceTool.SetMediaVolume.toolName && requirements.fixedVolume) {
            return ToolError("unavailable", "Android reports fixed media volume.")
        }
        val adminTool = adminToolsByName[name] ?: return null
        if (context.getSystemService(DevicePolicyManager::class.java) == null) {
            return ToolError("unavailable", "Android device policy service is unavailable.")
        }
        return if (adminTool.available(admin)) null else
            ToolError("admin_access_required", "The required Android management role or policy grant is missing.")
    }

    fun invocationError(name: String, caller: CallerAccess): ToolError? {
        authorizationError(name, caller)?.let { return it }
        val capability = capabilityByTool.getValue(name)
        if (!enabled(capability)) return ToolError("capability_disabled", "This tool family is disabled.")
        return runtimeError(name, requirements(capability))
    }

    private fun state(capability: Capability, caller: CallerAccess): CapabilityState {
        val requirements = requirements(capability)
        val enabled = enabled(capability)
        val names = toolNamesByCapability.getValue(capability)
        val executable = if (enabled) names.filter { name ->
            authorizationError(name, caller) == null && runtimeError(name, requirements) == null
        } else emptyList()
        val blocked = when {
            capability == Capability.Shell && caller == CallerAccess.Anonymous -> "Requires an OAuth endpoint"
            requirements.hardware == false -> "Hardware unavailable"
            !requirements.granted -> "Permission required"
            else -> requirements.blocked?.message
        }
        return CapabilityState(capability, requirements.hardware, enabled, permission(capability, requirements.granted), blocked, names, executable)
    }

    fun snapshot(caller: CallerAccess): List<CapabilityState> =
        Capability.entries.map { state(it, caller) }

    fun json(caller: CallerAccess) = buildJsonObject {
        put("management", managementStatus(context).json())
        val backend = shellBackend
        putJsonObject("shell_backend") {
            put("id", backend.name.lowercase(java.util.Locale.ROOT))
            put("available", backend.available)
            put("uid", backend.uid?.let(::JsonPrimitive) ?: JsonNull)
            put("status", backend.status)
        }
        putJsonArray("capabilities") { snapshot(caller).forEach { add(it.json()) } }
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
