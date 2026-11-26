package chad.tfdroid

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.serialization.json.*

internal fun createDeviceMcpServer(context: Context, status: () -> JsonObject): Server {
    val server = Server(
        serverInfo = Implementation(name = "TFDroid", version = "0.1.0-dev"),
        options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
    )
    fun register(name: String, description: String, read: () -> JsonObject) {
        server.addTool(
            name = name,
            description = description,
            toolAnnotations = ToolAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
        ) { request ->
            if (!request.arguments.isNullOrEmpty()) {
                CallToolResult(content = listOf(TextContent("This tool takes no arguments.")), isError = true)
            } else {
                try {
                    val value = read()
                    CallToolResult(content = listOf(TextContent(value.toString())), structuredContent = value)
                } catch (e: Exception) {
                    CallToolResult(content = listOf(TextContent("Device information unavailable (${e.javaClass.simpleName}).")), isError = true)
                }
            }
        }
    }
    register("get_battery", "Read battery percentage, charging status and temperature in Celsius.") {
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
    register("get_device_info", "Read non-unique Android device model and operating system information.") {
        buildJsonObject {
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("android_version", Build.VERSION.RELEASE)
            put("api_level", Build.VERSION.SDK_INT)
        }
    }
    register("get_server_status", "Read listener status, uptime and completed HTTP response count.", status)
    register("get_available_sensors", "List installed Android sensor types, names and vendors without collecting sensor readings.") {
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
    register("get_memory_info", "Read total and available device RAM in bytes and low-memory status.") {
        val manager = checkNotNull(context.getSystemService(ActivityManager::class.java))
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        buildJsonObject {
            put("total_bytes", memory.totalMem)
            put("available_bytes", memory.availMem)
            put("low_memory", memory.lowMemory)
        }
    }
    return server
}
