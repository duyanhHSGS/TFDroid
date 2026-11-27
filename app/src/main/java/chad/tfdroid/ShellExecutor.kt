package chad.tfdroid

import android.content.Context
import android.os.Process
import android.os.SystemClock
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.*

private const val MAX_OUTPUT = 65_536
private val shellSlot = Semaphore(1)

private class OutputCapture(input: InputStream) {
    private val buffer = ByteArrayOutputStream()
    @Volatile private var truncated = false
    private val reader = thread(isDaemon = true, name = "shell-output") {
        try {
            input.use { stream ->
                val chunk = ByteArray(4096)
                while (true) {
                    val count = stream.read(chunk)
                    if (count < 0) break
                    synchronized(buffer) {
                        val keep = minOf(count, MAX_OUTPUT - buffer.size())
                        buffer.write(chunk, 0, keep)
                        if (keep < count) truncated = true
                    }
                }
            }
        } catch (_: java.io.IOException) {
            truncated = true
        }
    }
    fun finish(): String {
        reader.join(500)
        return synchronized(buffer) {
            buffer.toString(Charsets.UTF_8.name()) +
                if (truncated || reader.isAlive) "\n[output truncated]" else ""
        }
    }
}

internal fun registerAppShell(
    server: Server,
    context: Context,
    registry: CapabilityRegistry,
    log: (LogLevel, String) -> Unit,
) {
    server.addTool(
        name = "run_terminal",
        description = "Execute an Android shell command with TFDroid application permissions (not ADB or root). Return stdout, stderr and exit code.",
        inputSchema = ToolSchema(
            properties = buildJsonObject {
                putJsonObject("command") { put("type", "string"); put("maxLength", 8192) }
                putJsonObject("timeout") { put("type", "integer"); put("minimum", 1); put("maximum", 60); put("default", 30) }
            },
            required = listOf("command"),
        ),
        toolAnnotations = ToolAnnotations(readOnlyHint = false, destructiveHint = true, idempotentHint = false, openWorldHint = true),
    ) { request ->
        fun error(message: String) = CallToolResult(content = listOf(TextContent(message)), isError = true)
        val args = request.arguments ?: emptyMap()
        val command = (args["command"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val timeoutArg = args["timeout"]
        val timeout = if (timeoutArg == null) 30 else (timeoutArg as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        when {
            !registry.state(Capability.Shell).available -> error("Application shell is disabled.")
            command.isNullOrBlank() || command.length > 8192 || '\u0000' in command ||
                args.keys.any { it != "command" && it != "timeout" } || timeout == null || timeout !in 1..60 ->
                error("Provide a command and optional timeout of 1–60 seconds.")
            !shellSlot.tryAcquire() -> error("Another command is running.")
            else -> {
                val started = SystemClock.elapsedRealtime()
                log(LogLevel.Info, "Calling run_terminal")
                try {
                    val result = runInterruptible(Dispatchers.IO) {
                        val child = ProcessBuilder("/system/bin/sh", "-c", command)
                            .directory(context.filesDir).start()
                        try {
                            child.outputStream.close()
                            val stdout = OutputCapture(child.inputStream)
                            val stderr = OutputCapture(child.errorStream)
                            val finished = child.waitFor(timeout.toLong(), TimeUnit.SECONDS)
                            if (!finished) child.destroyForcibly()
                            buildJsonObject {
                                put("uid", Process.myUid())
                                put("exit_code", if (finished) JsonPrimitive(child.exitValue()) else JsonNull)
                                put("timed_out", !finished)
                                put("stdout", stdout.finish())
                                put("stderr", stderr.finish())
                            }
                        } finally {
                            if (child.isAlive) child.destroyForcibly()
                        }
                    }
                    val exit = if (result["timed_out"]?.jsonPrimitive?.boolean == true) "TIMEOUT" else result["exit_code"].toString()
                    val output = "ExitCode: $exit\n\nSTDOUT:\n${result["stdout"]?.jsonPrimitive?.content}\n\nSTDERR:\n${result["stderr"]?.jsonPrimitive?.content}"
                    CallToolResult(content = listOf(TextContent(output)), structuredContent = result)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error("Shell execution failed (${e.javaClass.simpleName}).")
                } finally {
                    shellSlot.release()
                    log(LogLevel.Info, "run_terminal finished · ${SystemClock.elapsedRealtime() - started} ms")
                }
            }
        }
    }
}
