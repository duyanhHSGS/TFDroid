package chad.tfdroid.tools

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import chad.tfdroid.LogLevel
import chad.tfdroid.auth.CallerAccess
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.Method
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.*

internal class ToolOperationException(message: String, val code: String = "operation_failed") : RuntimeException(message)

internal fun createDeviceMcpServer(
    context: Context,
    registry: CapabilityRegistry,
    log: (LogLevel, String) -> Unit,
    caller: CallerAccess,
    configureSession: (Server, ServerSession) -> Unit,
    status: () -> JsonObject,
): Server {
    val server = Server(
        serverInfo = Implementation(name = "TFDroid", version = "0.1.2-dev"),
        options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
    )
    fun registerTool(
        name: String,
        description: String,
        schema: ToolSchema = ToolSchema(),
        readOnly: Boolean = true,
        destructive: Boolean = false,
        idempotent: Boolean = true,
        openWorld: Boolean = false,
        format: (JsonObject) -> String = JsonObject::toString,
        run: suspend (JsonObject) -> JsonObject,
    ) {
        server.addTool(
            name = name,
            description = description,
            inputSchema = schema,
            toolAnnotations = ToolAnnotations(
                readOnlyHint = readOnly, destructiveHint = destructive,
                idempotentHint = idempotent, openWorldHint = openWorld,
            ),
        ) { request ->
            val started = SystemClock.elapsedRealtime()
            log(LogLevel.Info, "Calling $name")
            fun error(code: String, message: String) = CallToolResult(
                content = listOf(TextContent(message)),
                isError = true,
                structuredContent = buildJsonObject {
                    putJsonObject("error") {
                        put("code", code)
                        put("message", message)
                    }
                },
            )
            val result = try {
                val denied = registry.invocationError(name, caller)
                val args = request.arguments ?: JsonObject(emptyMap())
                when {
                    denied != null -> error(denied.code, denied.message)
                    args.isNotEmpty() && schema.properties.isNullOrEmpty() ->
                        error("invalid_arguments", "This tool takes no arguments.")
                    else -> {
                        val value = run(args)
                        CallToolResult(content = listOf(TextContent(format(value))), structuredContent = value)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                log(LogLevel.Info, "$name cancelled")
                throw e
            } catch (e: DeviceAdminToolException) {
                error(e.code, e.message.orEmpty())
            } catch (e: ToolOperationException) {
                error(e.code, e.message.orEmpty())
            } catch (_: SecurityException) {
                error("permission_required", "Android denied permission for this operation.")
            } catch (e: Exception) {
                error("operation_failed", "Device operation unavailable (${e.javaClass.simpleName}).")
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            val failed = result.isError == true
            log(if (failed) LogLevel.Warning else LogLevel.Info, "$name ${if (failed) "failed" else "completed"} - $elapsed ms")
            result
        }
    }
    fun register(tool: DeviceTool, description: String, read: () -> JsonObject) {
        registerTool(tool.toolName, description) { read() }
    }
    register(DeviceTool.Battery, "Read battery percentage, charging status and temperature in Celsius.") {
        val battery = checkNotNull(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val state = battery.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        buildJsonObject {
            put("percentage", if (level >= 0 && scale > 0) JsonPrimitive(level * 100.0 / scale) else JsonNull)
            put("charging", when (state) {
                BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> JsonPrimitive(true)
                BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> JsonPrimitive(false)
                else -> JsonNull
            })
            put("status", when (state) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
                BatteryManager.BATTERY_STATUS_FULL -> "full"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
                else -> "unknown"
            })
            put("temperature_celsius", if (battery.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) JsonPrimitive(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0) else JsonNull)
        }
    }
    register(DeviceTool.Device, "Read non-unique Android device model and operating system information.") {
        buildJsonObject {
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("android_version", Build.VERSION.RELEASE)
            put("api_level", Build.VERSION.SDK_INT)
        }
    }
    register(DeviceTool.ServerStatus, "Read listener status, uptime and completed HTTP response count.", status)
    register(DeviceTool.Sensors, "List installed Android sensor types, names and vendors without collecting sensor readings.") {
        val manager = checkNotNull(context.getSystemService(SensorManager::class.java))
        val sensors = manager.getSensorList(Sensor.TYPE_ALL)
        buildJsonObject {
            put("count", sensors.size)
            putJsonArray("sensors") {
                sensors.forEach { sensor ->
                    add(buildJsonObject {
                        put("name", sensor.name)
                        put("type", sensor.stringType)
                        put("vendor", sensor.vendor)
                    })
                }
            }
        }
    }
    register(DeviceTool.Memory, "Read total and available device RAM in bytes and low-memory status.") {
        val manager = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        buildJsonObject {
            put("total_bytes", memory.totalMem)
            put("available_bytes", memory.availMem)
            put("low_memory", memory.lowMemory)
        }
    }
    register(DeviceTool.Capabilities, "Read tool-family availability, local enablement, permissions and access requirements.") {
        registry.json(caller)
    }
    register(DeviceTool.Management, "Read whether TFDroid is Device Owner, Profile Owner or active device admin. Does not change policies.") {
        managementStatus(context).json()
    }
    register(DeviceTool.MediaVolume, "Read the Android media volume, its valid range and whether it is fixed.") {
        mediaVolume(context)
    }
    registerTool(DeviceTool.SetMediaVolume.toolName, "Set the media volume within the Android media stream range.",
        integerInput("level", 0), readOnly = false,
    ) { args -> mediaVolume(context, args.requireInteger("level", 0..Int.MAX_VALUE)) }
    registerTool(DeviceTool.Vibration.toolName, "Request a single vibration of up to $MAX_VIBRATION_MS milliseconds.",
        integerInput("duration_ms", 1, MAX_VIBRATION_MS), readOnly = false, idempotent = false,
    ) { args -> vibrate(context, args.requireInteger("duration_ms", 1..MAX_VIBRATION_MS)) }
    registerTool(DeviceTool.Flashlight.toolName, "Pulse the flashlight once for up to $MAX_FLASHLIGHT_MS milliseconds.",
        integerInput("duration_ms", 1, MAX_FLASHLIGHT_MS), readOnly = false, idempotent = false,
    ) { args ->
        val duration = args.requireInteger("duration_ms", 1..MAX_FLASHLIGHT_MS)
        pulseFlashlight(context, duration)
        buildJsonObject { put("duration_ms", duration) }
    }
    val admin = registry.admin
    deviceAdminTools.forEach { tool ->
        registerTool(tool.name, tool.description, tool.schema, tool.readOnly, tool.destructive, tool.idempotent) {
            tool.run(admin, it)
        }
    }
    registerTool(DeviceTool.Shell.toolName,
        "Execute an Android shell command using the configured backend. Return stdout, stderr and exit status. Requires authentication.",
        shellInput, readOnly = false, destructive = true, idempotent = false,
        openWorld = true, format = ::formatShellResult,
    ) { args ->
        val command = (args["command"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val timeoutArg = args["timeout"]
        val timeout = if (timeoutArg == null) DEFAULT_SHELL_TIMEOUT else timeoutArg.integerOrNull()
        if (command.isNullOrBlank() || command.length > MAX_SHELL_COMMAND || '\u0000' in command ||
            args.keys.any { it != "command" && it != "timeout" } || timeout == null || timeout !in 1..MAX_SHELL_TIMEOUT
        ) {
            throw ToolOperationException("Provide a command and optional timeout of 1-$MAX_SHELL_TIMEOUT seconds.", "invalid_arguments")
        }
        registry.shellBackend.execute(context, command, timeout)
    }
    val tools = server.tools
    check(tools.keys == registeredToolNames)
    val inventory = ListToolsResult(tools = tools.values.map { it.tool }.sortedBy { it.name })
    server.onConnect {
        val session = server.sessions.values.single()
        configureSession(server, session)
        session.setRequestHandler<ListToolsRequest>(Method.Defined.ToolsList) { _, _ -> inventory }
    }
    return server
}

private fun integerInput(name: String, minimum: Int, maximum: Int? = null) = ToolSchema(
    properties = buildJsonObject {
        putJsonObject(name) {
            put("type", "integer")
            put("minimum", minimum)
            maximum?.let { put("maximum", it) }
        }
    },
    required = listOf(name),
)

private fun JsonObject.requireInteger(name: String, range: IntRange): Int {
    val value = get(name).integerOrNull()
    if (size == 1 && value != null && value in range) return value
    throw ToolOperationException("Provide $name as an integer from ${range.first} through ${range.last}.", "invalid_arguments")
}

private fun JsonElement?.integerOrNull(): Int? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

private val shellInput = ToolSchema(
    properties = buildJsonObject {
        putJsonObject("command") { put("type", "string"); put("maxLength", MAX_SHELL_COMMAND) }
        putJsonObject("timeout") {
            put("type", "integer")
            put("minimum", 1)
            put("maximum", MAX_SHELL_TIMEOUT)
            put("default", DEFAULT_SHELL_TIMEOUT)
        }
    },
    required = listOf("command"),
)

private fun formatShellResult(result: JsonObject): String {
    val exit = if (result["timed_out"]?.jsonPrimitive?.boolean == true) "TIMEOUT" else result["exit_code"].toString()
    return "ExitCode: $exit\n\nSTDOUT:\n${result["stdout"]?.jsonPrimitive?.content}\n\nSTDERR:\n${result["stderr"]?.jsonPrimitive?.content}"
}
