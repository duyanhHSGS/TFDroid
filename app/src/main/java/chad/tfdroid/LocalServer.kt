package chad.tfdroid

import android.content.Context
import android.os.SystemClock
import io.ktor.http.ContentType
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.routing.route
import java.net.URI
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Owns the HTTP listener and its lifetime. */
internal class LocalServer(
    private val context: Context,
    private val host: String,
    private val port: Int,
    private val authMode: AuthMode,
    private val oauthOrigin: String?,
    private val bearer: String?,
    private val publicOrigin: String?,
    private val onReady: () -> Unit,
    private val onRequest: (Int) -> Unit,
    private val onToolLog: (LogLevel, String) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private val stopSignal = CountDownLatch(1)
    private val completed = AtomicLong(0)
    private val started = AtomicLong(0)

    fun start() {
        Thread(::serve, "tfdroid-mcp").start()
    }

    fun stop() {
        stopSignal.countDown()
    }

    private fun allowedHosts(): List<String> {
        val addresses = mutableSetOf("localhost", "127.0.0.1", "[::1]", urlHost(host))
        if (host == "0.0.0.0" || host == "::") {
            NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { network ->
                network.inetAddresses.toList().forEach { address ->
                    address.hostAddress?.substringBefore('%')?.let { addresses.add(urlHost(it)) }
                }
            }
        }
        return addresses.toList()
    }

    private fun serve() {
        var failure: String? = null
        try {
            val localHosts = allowedHosts()
            val hosts = (localHosts + listOfNotNull((publicOrigin ?: oauthOrigin)?.let { URI(it).host })).distinct()
            val origins = if (publicOrigin != null) listOf(publicOrigin) else {
                (hosts.flatMap { listOf("http://$it", "http://$it:$port") } + listOfNotNull(oauthOrigin)).distinct()
            }
            val mcpPath = if (authMode == AuthMode.Both) "/mcp/{access?}" else "/mcp"
            val protectedPath = authMode.protectedPath
            val auth = protectedPath?.let {
                BearerOAuth(requireNotNull(bearer), requireNotNull(oauthOrigin), it, hosts, origins)
            }
            val engine = embeddedServer(CIO, host = host, port = port) {
                install(createApplicationPlugin("ResponseMetrics") {
                    on(ResponseSent) { call ->
                        val code = call.response.status()?.value ?: 200
                        completed.incrementAndGet()
                        onRequest(code)
                    }
                })
                routing {
                    get("/health") {
                        val mode = if (publicOrigin == null) "local-test" else "ngrok"
                        call.respondText("""{"status":"ok","mode":"$mode"}""", ContentType.Application.Json)
                    }
                }
                if (auth != null) {
                    routing {
                        auth.routes(this)
                        route(mcpPath) { with(auth) { protectMcp(authMode == AuthMode.Both) } }
                    }
                }
                mcpStreamableHttp(
                        path = mcpPath,
                        enableDnsRebindingProtection = true,
                        allowedHosts = hosts,
                        allowedOrigins = origins,
                    ) {
                        createDeviceMcpServer(context, onToolLog, authMode) {
                            buildJsonObject {
                                put("status", if (stopSignal.count == 0L) "stopping" else "running")
                                put("uptime_seconds", (SystemClock.elapsedRealtime() - started.get()).coerceAtLeast(0) / 1000)
                                put("completed_requests", completed.get())
                                put("host", host)
                                put("port", port)
                            }
                        }
                    }
            }
            try {
                engine.start(wait = false)
                started.set(SystemClock.elapsedRealtime())
                onReady()
                stopSignal.await()
            } finally {
                engine.stop(500, 2000)
            }
        } catch (e: Throwable) {
            if (stopSignal.count != 0L) {
                failure = if (generateSequence(e) { it.cause }.any { it is java.net.BindException }) {
                    "Cannot bind to ${urlHost(host)}:$port. Check the host and port."
                } else {
                    android.util.Log.e("TFDroid", "MCP listener failed", e)
                    "Local server failed (${e.javaClass.simpleName})."
                }
            }
        } finally {
            onClosed(failure)
        }
    }
}
