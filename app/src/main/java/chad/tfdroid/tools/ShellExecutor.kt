package chad.tfdroid.tools

import android.content.Context
import android.os.Process
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.*

internal const val MAX_SHELL_OUTPUT = 65_536
internal const val DEFAULT_SHELL_TIMEOUT = 30
internal const val MAX_SHELL_TIMEOUT = 60
internal const val MAX_SHELL_COMMAND = 8192
private const val APP_SHELL = "/system/bin/sh"
private val shellSlot = Semaphore(1)

internal enum class ShellBackend(val label: String) {
    Mtn("MTN - Application shell"), Htn("HTN - Android shell"), Chad("CHAD - Root");

    val uid: Int? get() = if (this == Mtn) Process.myUid() else null
    val interpreter: String? get() = if (this == Mtn) APP_SHELL else null
    val available: Boolean get() = interpreter?.let { File(it).canExecute() } == true
    val status: String get() = when (this) {
        Mtn -> if (available) "App sandbox, UID $uid" else "Application interpreter unavailable"
        Htn -> "No authorized Android shell backend"
        Chad -> "No authorized root backend"
    }

    suspend fun execute(context: Context, command: String, timeout: Int): JsonObject {
        val executable = interpreter ?: throw ToolOperationException(status)
        if (!shellSlot.tryAcquire()) throw ToolOperationException("Another command is running.")
        try {
            return runInterruptible(Dispatchers.IO) {
                val child = ProcessBuilder(executable, "-c", command).directory(context.filesDir).start()
                try {
                    child.outputStream.close()
                    val stdout = OutputCapture(child.inputStream)
                    val stderr = OutputCapture(child.errorStream)
                    val finished = child.waitFor(timeout.toLong(), TimeUnit.SECONDS)
                    if (!finished) child.destroyForcibly()
                    buildJsonObject {
                        put("uid", checkNotNull(uid))
                        put("exit_code", if (finished) JsonPrimitive(child.exitValue()) else JsonNull)
                        put("timed_out", !finished)
                        put("stdout", stdout.finish())
                        put("stderr", stderr.finish())
                    }
                } finally {
                    if (child.isAlive) child.destroyForcibly()
                }
            }
        } finally {
            shellSlot.release()
        }
    }
}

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
                        val keep = minOf(count, MAX_SHELL_OUTPUT - buffer.size())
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
