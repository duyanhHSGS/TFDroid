// Keep the JVM name for the existing Rust JNI entry point.
package chad.tfdroid

import java.util.concurrent.atomic.AtomicBoolean

internal class GroxTunnel(
    private val onProgress: (String) -> Unit,
    private val onReady: (String) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private val stopping = AtomicBoolean()

    fun start(origin: String, authtoken: String, port: Int) {
        Thread({
            val failure = try {
                runNative(origin, authtoken, port)
            } catch (_: LinkageError) {
                "Could not load Grox."
            } catch (_: Exception) {
                "Grox failed."
            }
            onClosed(failure)
        }, "tfdroid-grox").start()
    }

    fun stop() {
        stopping.set(true)
    }

    @Suppress("unused") // Called by JNI on the Grox worker.
    private fun event(stage: String, detail: String): Boolean {
        if (stopping.get()) return true
        when (stage) {
            "progress" -> onProgress(detail)
            "ready" -> onReady(detail)
        }
        return stopping.get()
    }

    private external fun runNative(origin: String, authtoken: String, port: Int): String?

    companion object {
        val available: Boolean by lazy {
            try {
                System.loadLibrary("tfdroid_grox")
                true
            } catch (_: LinkageError) {
                false
            }
        }
    }
}
