package chad.tfdroid.listener

import android.content.Context
import android.os.SystemClock
import chad.tfdroid.LogLevel
import chad.tfdroid.auth.AuthConfig
import chad.tfdroid.auth.EndpointIdentity
import chad.tfdroid.auth.MCP_ROUTE
import chad.tfdroid.auth.McpAuthorizationKey
import chad.tfdroid.auth.installAuth
import chad.tfdroid.tools.CapabilityRegistry
import chad.tfdroid.tools.createDeviceMcpServer
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import java.net.NetworkInterface
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Owns the HTTP listener and its lifetime. */
internal class LocalServer(
    private val context: Context,
    private val registry: CapabilityRegistry,
    private val address: ListenerAddress,
    private val auth: AuthConfig,
    private val publicOrigin: () -> URI?,
    private val onReady: () -> Unit,
    private val onRequest: (Int) -> Unit,
    private val onToolLog: (LogLevel, String) -> Unit,
    private val onClosed: (String?) -> Unit,
) {
    private val host = address.host
    private val port = address.port
    private val stopSignal = CountDownLatch(1)
    private val stopping = AtomicBoolean(false)
    private val completed = AtomicLong(0)
    private val started = AtomicLong(0)

    fun start() {
        Thread(::serve, "tfdroid-mcp").start()
    }

    fun stop() {
        stopping.set(true)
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

    private fun requestIdentity(): EndpointIdentity {
        val hosts = allowedHosts().map { it.lowercase(Locale.ROOT) }.toSet()
        val localOrigins = hosts.flatMap { listOf("http://$it", "http://$it:$port") }.toSet()
        val localOrigin = address.endpointBase
        return EndpointIdentity { call ->
            val authority = call.hostAuthority() ?: return@EndpointIdentity null
            val origins = call.request.headers.getAll(HttpHeaders.Origin)
            val origin = if (origins == null) null else origins.singleOrNull() ?: return@EndpointIdentity null
            val name = authority.host.lowercase(Locale.ROOT)
            val public = publicOrigin()
            when {
                public != null && name == public.host && (authority.port == -1 || authority.port == 443) ->
                    public.toString().takeIf { origin == null || origin == it }
                name in hosts && (origin == null || origin in localOrigins) -> localOrigin
                else -> null
            }
        }
    }

    private fun ApplicationCall.hostAuthority(): URI? {
        val value = request.headers.getAll(HttpHeaders.Host)?.singleOrNull() ?: return null
        return try {
            URI("http://$value").takeIf {
                it.host != null && it.rawAuthority == value && it.rawUserInfo == null &&
                    it.rawPath.isEmpty() && it.rawQuery == null && it.rawFragment == null && it.port <= 65535
            }
        } catch (_: URISyntaxException) {
            null
        }
    }

    private fun serve() {
        var failure: String? = null
        val engineFailure = AtomicReference<Throwable?>()
        // CIO also reports connector failures from its root coroutine on Android.
        val engineScope = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, cause ->
            engineFailure.compareAndSet(null, cause)
            stopSignal.countDown()
        })
        try {
            val identity = requestIdentity()
            val engine = engineScope.embeddedServer(CIO, host = host, port = port) {
                install(createApplicationPlugin("ResponseMetrics") {
                    on(ResponseSent) { call ->
                        val code = call.response.status()?.value ?: 200
                        completed.incrementAndGet()
                        onRequest(code)
                    }
                })
                routing {
                    get("/health") {
                        val mode = if (identity.origin(call)?.startsWith("https://") == true) "ngrok" else "local-test"
                        call.respondText("""{"status":"ok","mode":"$mode"}""", ContentType.Application.Json)
                    }
                }
                routing { installAuth(auth, identity) }
                // The route checks the current Host and Origin before the SDK looks up any session.
                // The authorization attribute identifies the endpoint session; it is not consulted
                // by the tool layer, which is identity-agnostic.
                mcpStreamableHttp(path = MCP_ROUTE, enableDnsRebindingProtection = false) {
                    val authorization = call.attributes[McpAuthorizationKey]
                    createDeviceMcpServer(
                        context, registry, onToolLog, authorization::configureSession,
                    ) {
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
                if (stopSignal.count != 0L) {
                    started.set(SystemClock.elapsedRealtime())
                    onReady()
                }
                stopSignal.await()
                engineFailure.get()?.let { throw it }
            } finally {
                engine.stop(500, 2000)
            }
        } catch (e: Throwable) {
            if (!stopping.get()) {
                failure = if (generateSequence(e) { it.cause }.any { it is java.net.BindException }) {
                    "Cannot bind to ${urlHost(host)}:$port. Check the host and port."
                } else {
                    android.util.Log.e("TFDroid", "MCP listener failed", e)
                    "Local server failed (${e.javaClass.simpleName})."
                }
            }
        } finally {
            engineScope.cancel()
            onClosed(failure)
        }
    }
}