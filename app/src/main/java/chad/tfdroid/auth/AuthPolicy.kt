package chad.tfdroid.auth

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.path
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingNode
import io.ktor.server.routing.route
import io.ktor.util.AttributeKey
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import io.modelcontextprotocol.kotlin.sdk.server.StreamableHttpServerTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.UUID

internal const val MCP_ROUTE = "/mcp/{access?}"
private const val SESSION_HEADER = "Mcp-Session-Id"
internal const val MCP_SCOPE = "mcp:access"

internal fun interface EndpointIdentity {
    fun origin(call: ApplicationCall): String?
}

internal enum class CallerAccess { Anonymous, Authenticated }

internal class AuthPolicy(private val mode: AuthMode, private val bearer: String?) {
    val oauth = mode.protectedPath?.let { BearerOAuth(requireNotNull(bearer), it) }
    private val sessionGeneration = UUID.randomUUID()
    private val sessions = mutableSetOf<Server>()
    private var retired = false

    fun audience(path: String): CallerAccess? = when {
        path == mode.protectedPath -> CallerAccess.Authenticated
        path == "/mcp" -> CallerAccess.Anonymous
        else -> null
    }

    fun acceptsBearer(call: ApplicationCall): Boolean {
        val token = bearer ?: return false
        val header = call.request.headers.getAll(HttpHeaders.Authorization)?.singleOrNull() ?: return false
        return header.startsWith("Bearer ", ignoreCase = true) && MessageDigest.isEqual(
            header.substring(7).toByteArray(Charsets.UTF_8),
            token.toByteArray(Charsets.UTF_8),
        )
    }

    fun sessionPrefix(access: CallerAccess, origin: String): String {
        val audience = if (access == CallerAccess.Authenticated) "protected" else "public"
        // The origin is already canonical and validated by the listener.
        val endpoint = UUID.nameUUIDFromBytes(origin.toByteArray(Charsets.UTF_8))
        return "$audience-$sessionGeneration-$endpoint-"
    }

    fun track(server: Server, session: ServerSession) {
        session.onClose { synchronized(sessions) { sessions.remove(server) } }
        val accepted = synchronized(sessions) {
            if (retired) false else sessions.add(server)
        }
        if (!accepted) closeSessions(listOf(server))
    }

    fun retire() {
        val previous = synchronized(sessions) {
            retired = true
            sessions.toList().also { sessions.clear() }
        }
        closeSessions(previous)
    }

    private fun closeSessions(previous: List<Server>) {
        if (previous.isEmpty()) return
        CoroutineScope(Dispatchers.IO).launch {
            for (server in previous) {
                try {
                    // The SDK removes the HTTP transport when its server closes.
                    server.close()
                } catch (e: Exception) {
                    android.util.Log.w("TFDroid", "Could not close an expired MCP session.", e)
                }
            }
        }
    }
}

internal class McpAuthorization(
    val access: CallerAccess,
    private val prefix: String,
    private val policy: AuthPolicy,
) {
    fun configureSession(server: Server, session: ServerSession) {
        val transport = session.transport as StreamableHttpServerTransport
        transport.setSessionIdGenerator { "$prefix${UUID.randomUUID()}" }
        policy.track(server, session)
    }
}

internal val McpAuthorizationKey = AttributeKey<McpAuthorization>("TFDroidMcpAuthorization")

internal fun Route.installAuth(config: AuthConfig, identity: EndpointIdentity) {
    route(MCP_ROUTE) {
        (this as RoutingNode).intercept(ApplicationCallPipeline.Plugins) {
            val policy = config.policy
            val access = policy?.audience(call.request.path())
            if (policy == null || access == null) {
                call.respondText("", status = HttpStatusCode.NotFound)
                finish()
                return@intercept
            }
            val origin = identity.origin(call)
            if (origin == null) {
                call.respondText("", status = HttpStatusCode.Forbidden)
                finish()
                return@intercept
            }
            if (access == CallerAccess.Authenticated && !policy.acceptsBearer(call)) {
                val metadata = requireNotNull(policy.oauth).metadataUrl(origin)
                call.response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer resource_metadata=\"$metadata\", scope=\"$MCP_SCOPE\"")
                call.respondText("""{"error":"invalid_token"}""", io.ktor.http.ContentType.Application.Json, HttpStatusCode.Unauthorized)
                finish()
                return@intercept
            }
            val prefix = policy.sessionPrefix(access, origin)
            val ids = call.request.headers.getAll(SESSION_HEADER)
            if (ids != null && ids.singleOrNull()?.startsWith(prefix) != true) {
                call.respondText("", status = HttpStatusCode.NotFound)
                finish()
                return@intercept
            }
            call.attributes.put(McpAuthorizationKey, McpAuthorization(access, prefix, policy))
        }
    }
    BearerOAuth.routes(this, config, identity)
}
