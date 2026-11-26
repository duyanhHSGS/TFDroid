package chad.tfdroid

import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Serves HTTP health requests on the loopback interface. */
internal class LocalServer(
    private val port: Int,
    private val onReady: () -> Unit,
    private val onRequest: (String) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private val stopping = AtomicBoolean(false)
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var client: Socket? = null

    fun start() {
        Thread(::serve, "tfdroid-health").start()
    }

    fun stop() {
        stopping.set(true)
        runCatching { listener?.close() }
        runCatching { client?.close() }
    }

    private fun serve() {
        var failure: String? = null
        try {
            ServerSocket().use { server ->
                listener = server
                server.reuseAddress = true
                server.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
                server.soTimeout = 500
                if (!stopping.get()) onReady()
                while (!stopping.get()) {
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    client = socket
                    try {
                        socket.use {
                            if (!stopping.get()) respond(it)
                        }
                    } catch (_: java.io.IOException) {
                        // A failed client must not terminate the server.
                    } finally {
                        client = null
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopping.get()) failure = if (e is java.net.BindException) {
                "Port is unavailable. Choose a different port."
            } else {
                "Local server failed (${e.javaClass.simpleName})."
            }
        } finally {
            listener = null
            onClosed(failure)
        }
    }

    private fun respond(socket: Socket) {
        socket.soTimeout = 1200
        val input = BufferedInputStream(socket.getInputStream())
        // Bounded HTTP request line and headers; no request bodies or persistent connections.
        val header = StringBuilder()
        val deadline = System.nanoTime() + 1_500_000_000L
        while (header.length < 4096 && System.nanoTime() < deadline) {
            val byte = input.read()
            if (byte == -1) return
            header.append(byte.toChar())
            if (header.endsWith("\r\n\r\n")) break
        }
        if (!header.endsWith("\r\n\r\n")) return
        val first = header.toString().substringBefore("\r\n").split(' ')
        val isHealth = first.size == 3 && first[0] == "GET" && first[1] == "/health"
        val status = if (isHealth) "200 OK" else "404 Not Found"
        val body = if (isHealth) """{"status":"ok","mode":"local-test"}""" else """{"error":"not_found"}"""
        val bytes = body.toByteArray(Charsets.UTF_8)
        val response = "HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        socket.getOutputStream().apply {
            write(response.toByteArray(Charsets.US_ASCII))
            write(bytes)
            flush()
        }
        onRequest(if (isHealth) "Health request: 200" else "Unknown endpoint: 404")
    }
}
