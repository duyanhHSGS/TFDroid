package chad.tfdroid

import android.os.SystemClock
import android.util.Base64
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class AuthMode(val label: String) {
    None("No auth"), OAuth("Bearer OAuth"), Both("Both");
    val protectedPath: String? get() = when (this) {
        None -> null
        OAuth -> "/mcp"
        Both -> "/mcp/oauth"
    }
}

internal fun httpsOrigin(value: String): String? = try {
    val uri = URI(value.trim())
    if (uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
        uri.port == -1 && uri.rawPath in listOf("", "/") &&
        uri.rawQuery == null && uri.rawFragment == null
    ) "https://${uri.host.lowercase(java.util.Locale.ROOT)}" else null
} catch (_: java.net.URISyntaxException) { null }

private const val TEN_YEARS = 315_360_000
private const val MAX_BODY = 8192
private const val MAX_PENDING = 256
private const val SCOPE = "mcp:access"
private val supportedScopes = setOf(SCOPE, "openid", "email", "offline_access")
private val verifierPattern = Regex("[A-Za-z0-9._~-]{43,128}")
private val challengePattern = Regex("[A-Za-z0-9_-]{43}")
private val random = SecureRandom()
private fun encode(bytes: ByteArray): String =
    Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
private fun opaque(): String = encode(ByteArray(32).also(random::nextBytes))
private fun equal(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
private fun quote(value: String): String = URLEncoder.encode(value, "UTF-8")
private fun html(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
private fun now(): Long = SystemClock.elapsedRealtime()

/** Single-owner authorization code flow backed by one persistent bearer. */
internal class BearerOAuth(
    private val bearer: String,
    private val origin: String,
    private val protectedPath: String,
    private val hosts: List<String>,
) {
    private val resource = "$origin$protectedPath"
    private val metadataUrl = "$origin/.well-known/oauth-protected-resource$protectedPath"
    private data class Client(val id: String, val redirects: List<String>, val scope: String)
    private data class Request(
        val client: String, val redirect: String, val challenge: String,
        val state: String?, val scope: String, val expires: Long,
    )
    private val pending = mutableMapOf<String, Request>()
    private val codes = mutableMapOf<String, Request>()
    private val lock = Any()

    private fun sign(payload: String): String = encode(Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(bearer.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        doFinal(payload.toByteArray(Charsets.UTF_8))
    })

    private fun validRedirect(value: String): Boolean = try {
        val u = URI(value)
        u.host != null && u.rawUserInfo == null && u.rawFragment == null &&
            (u.scheme == "https" || (u.scheme == "http" && u.host in listOf("127.0.0.1", "[::1]", "localhost"))) &&
            value.length <= 1024 && parseQueryString(u.rawQuery.orEmpty())["code"] == null &&
            parseQueryString(u.rawQuery.orEmpty())["state"] == null
    } catch (_: java.net.URISyntaxException) { false }

    private fun scope(value: String?): String? {
        val values = (value ?: "mcp:access openid email offline_access").split(' ').filter { it.isNotBlank() }.distinct()
        return values.takeIf { it.isNotEmpty() && it.all(supportedScopes::contains) }?.joinToString(" ")
    }

    private fun makeClient(redirects: List<String>, scope: String): Client {
        val payload = encode(buildJsonArray {
            add(buildJsonArray { redirects.forEach { add(it) } })
            add(scope)
        }.toString().toByteArray(Charsets.UTF_8))
        return Client("tfd_$payload.${sign(payload)}", redirects, scope)
    }

    private fun client(id: String?): Client? {
        if (id == null || !id.startsWith("tfd_") || id.length > 8192) return null
        return try {
            val parts = id.removePrefix("tfd_").split('.')
            if (parts.size != 2 || !equal(parts[1], sign(parts[0]))) return null
            val data = Json.parseToJsonElement(Base64.decode(parts[0], Base64.URL_SAFE or Base64.NO_WRAP).toString(Charsets.UTF_8)).jsonArray
            val redirects = data[0].jsonArray.map { it.jsonPrimitive.content }
            val scope = scope(data[1].jsonPrimitive.content) ?: return null
            if (redirects.size !in 1..4 || !redirects.all(::validRedirect)) return null
            makeClient(redirects, scope).takeIf { it.id == id }
        } catch (_: Exception) { null }
    }

    private fun clientJson(client: Client) = buildJsonObject {
        put("client_id", client.id)
        put("redirect_uris", buildJsonArray { client.redirects.forEach { add(it) } })
        put("scope", client.scope)
        put("grant_types", buildJsonArray { add("authorization_code") })
        put("response_types", buildJsonArray { add("code") })
        put("token_endpoint_auth_method", "none")
    }

    private fun prune() {
        val time = now()
        pending.entries.removeAll { it.value.expires <= time }
        codes.entries.removeAll { it.value.expires <= time }
    }

    private suspend fun ApplicationCall.body(): String = withTimeout(5000) {
        val channel = receiveChannel()
        val buffer = ByteArray(MAX_BODY + 1)
        var offset = 0
        while (offset < buffer.size) {
            val count = channel.readAvailable(buffer, offset, buffer.size - offset)
            if (count < 0) break
            offset += count
        }
        require(offset <= MAX_BODY)
        buffer.decodeToString(0, offset)
    }

    private fun Parameters.unique(key: String): String? {
        val values = getAll(key) ?: return null
        require(values.size == 1)
        return values.single()
    }

    private suspend fun ApplicationCall.form(): Parameters {
        require(request.contentType().withoutParameters() == ContentType.Application.FormUrlEncoded)
        return parseQueryString(body(), limit = 32)
    }

    private suspend fun ApplicationCall.json(value: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) {
        response.header(HttpHeaders.CacheControl, "no-store")
        respondText(value.toString(), ContentType.Application.Json, status)
    }

    private suspend fun ApplicationCall.error(value: String, status: HttpStatusCode = HttpStatusCode.BadRequest) =
        json(buildJsonObject { put("error", value) }, status)

    private fun ApplicationCall.pageHeaders(redirect: String? = null) {
        response.header(HttpHeaders.CacheControl, "no-store")
        // Keep the same-origin form's Origin header while omitting ticket URLs from referrers.
        response.header("Referrer-Policy", "strict-origin")
        val destination = redirect?.let { URI(it) }?.let { u ->
            "${u.scheme}://${u.rawAuthority}"
        }.orEmpty()
        response.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self' $destination; frame-ancestors 'none'; base-uri 'none'")
        response.header("X-Content-Type-Options", "nosniff")
    }

    private fun ApplicationCall.validOrigin(): Boolean {
        val supplied = request.headers.getAll(HttpHeaders.Origin)?.let { it.singleOrNull() ?: return false } ?: return true
        return supplied == origin || supplied in hosts.map { "http://$it" } ||
            hosts.any { supplied == "http://$it:${request.local.localPort}" }
    }

    fun Route.protectMcp(allowAnonymous: Boolean) {
        (this as RoutingNode).intercept(ApplicationCallPipeline.Plugins) {
            val requestedPath = call.request.path()
            if (allowAnonymous && requestedPath == "/mcp") return@intercept
            if (requestedPath != protectedPath) {
                call.respondText("", status = HttpStatusCode.NotFound)
                finish()
                return@intercept
            }
            val header = call.request.headers.getAll(HttpHeaders.Authorization)
            if (header?.size != 1 || !header.single().startsWith("Bearer ", ignoreCase = true) ||
                !equal(header.single().substring(7), bearer)) {
                call.response.header(HttpHeaders.WWWAuthenticate,
                    "Bearer resource_metadata=\"$metadataUrl\", scope=\"$SCOPE\"")
                call.error("invalid_token", HttpStatusCode.Unauthorized)
                finish()
            }
        }
    }

    private fun Route.oauthRoute(endpoint: String, block: Route.() -> Unit) {
        route(endpoint) {
            (this as RoutingNode).intercept(ApplicationCallPipeline.Plugins) {
                val authority = call.request.headers.getAll(HttpHeaders.Host)?.singleOrNull()
                val name = try {
                    authority?.let { URI("http://$it") }?.takeIf {
                        it.rawUserInfo == null && it.rawPath.isEmpty() && it.rawQuery == null && it.rawFragment == null
                    }?.host
                } catch (_: Exception) { null }
                if (name == null || name.lowercase(java.util.Locale.ROOT) !in
                    (hosts + URI(origin).host).map { it.lowercase(java.util.Locale.ROOT) } ||
                    !call.validOrigin()) {
                    call.error("invalid_request", HttpStatusCode.Forbidden)
                    finish()
                }
            }
            block()
        }
    }

    fun routes(root: Route) = with(root) {
        val protectedMetadata = buildJsonObject {
            put("resource", resource)
            put("authorization_servers", buildJsonArray { add(origin) })
            put("scopes_supported", buildJsonArray { add(SCOPE) })
            put("bearer_methods_supported", buildJsonArray { add("header") })
        }
        oauthRoute("/.well-known/oauth-protected-resource$protectedPath") {
            get { call.json(protectedMetadata) }
        }
        oauthRoute("/.well-known/oauth-protected-resource") {
            get { call.json(protectedMetadata) }
        }
        oauthRoute("/.well-known/oauth-authorization-server") {
            get {
                call.json(buildJsonObject {
                    put("issuer", origin)
                    put("authorization_endpoint", "$origin/authorize")
                    put("token_endpoint", "$origin/token")
                    put("registration_endpoint", "$origin/register")
                    put("response_types_supported", buildJsonArray { add("code") })
                    put("grant_types_supported", buildJsonArray { add("authorization_code") })
                    put("token_endpoint_auth_methods_supported", buildJsonArray { add("none") })
                    put("code_challenge_methods_supported", buildJsonArray { add("S256") })
                    put("scopes_supported", buildJsonArray { add(SCOPE) })
                })
            }
        }
        oauthRoute("/register") {
            post {
                val registered = try {
                    require(call.request.contentType().withoutParameters() == ContentType.Application.Json)
                    val data = Json.parseToJsonElement(call.body()).jsonObject
                    val redirects = data.getValue("redirect_uris").jsonArray.map { it.jsonPrimitive.content }
                    require(redirects.size in 1..4 && redirects.all(::validRedirect))
                    require(data["token_endpoint_auth_method"]?.jsonPrimitive?.content in listOf(null, "none"))
                    require(data["grant_types"]?.jsonArray?.any { it.jsonPrimitive.content == "authorization_code" } != false)
                    require(data["response_types"]?.jsonArray?.any { it.jsonPrimitive.content == "code" } != false)
                    makeClient(redirects, scope(data["scope"]?.jsonPrimitive?.content) ?: error("scope"))
                } catch (_: Exception) { null }
                if (registered == null) call.error("invalid_client_metadata")
                else call.json(clientJson(registered), HttpStatusCode.Created)
            }
        }
        oauthRoute("/authorize") {
            get {
                val request = try {
                    val q = call.request.queryParameters
                    val client = client(q.unique("client_id")) ?: error("client")
                    val redirect = q.unique("redirect_uri") ?: error("redirect")
                    val challenge = q.unique("code_challenge") ?: error("challenge")
                    val scope = scope(q.unique("scope") ?: client.scope) ?: error("scope")
                    require(redirect in client.redirects && q.unique("response_type") == "code" &&
                        q.unique("code_challenge_method") == "S256" && challengePattern.matches(challenge))
                    require(q.unique("resource") in listOf(null, resource))
                    require(scope.split(' ').all { it in client.scope.split(' ') })
                    val state = q.unique("state")
                    require(state == null || state.length <= 1024)
                    Request(client.id, redirect, challenge, state, scope, now() + 300_000)
                } catch (_: Exception) { null }
                if (request == null) {
                    call.error("invalid_request")
                } else {
                    val ticket = synchronized(lock) {
                        prune()
                        if (pending.size >= MAX_PENDING) null else opaque().also { pending[it] = request }
                    }
                    if (ticket == null) call.error("temporarily_unavailable", HttpStatusCode.ServiceUnavailable)
                    else {
                        call.pageHeaders()
                        call.respondRedirect("$origin/approve?ticket=$ticket")
                    }
                }
            }
        }
        oauthRoute("/approve") {
            get {
                val ticket = call.request.queryParameters["ticket"].orEmpty()
                val request = synchronized(lock) { prune(); pending[ticket] }
                call.pageHeaders(request?.redirect)
                if (request == null) call.respondText("Authorization request expired.", status = HttpStatusCode.BadRequest)
                else call.respondText(
                    """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><title>TFDroid</title>
                    <style>body{font:18px system-ui;background:#101f29;color:#ddeff4;margin:0;padding:24px}main{max-width:480px;margin:8vh auto;background:#192f3b;padding:24px;border-radius:20px}p{overflow-wrap:anywhere}input,button{box-sizing:border-box;width:100%;font:inherit;padding:14px;margin:8px 0;border-radius:10px}button{background:#83d5e5;color:#101f29;border:0}</style></head>
                    <body><main><h1>Authorize TFDroid</h1><p>${html(request.redirect)}</p><form method="post" action="/approve"><input type="hidden" name="ticket" value="${html(ticket)}"><label for="token">Bearer token</label><input id="token" name="token" type="password" autocomplete="off" required><button>Authorize</button></form></main></body></html>""",
                    ContentType.Text.Html,
                )
            }
            post {
                val form = try { call.form() } catch (_: Exception) { null }
                val ticket = form?.getAll("ticket")?.singleOrNull()
                val supplied = form?.getAll("token")?.singleOrNull()
                val redirect = synchronized(lock) { prune(); pending[ticket]?.redirect }
                call.pageHeaders(redirect)
                if (ticket == null || supplied == null || !equal(supplied, bearer)) {
                    call.respondText("Invalid bearer token.", status = HttpStatusCode.Forbidden)
                } else {
                    val result = synchronized(lock) {
                        prune()
                        if (codes.size >= MAX_PENDING) null else pending.remove(ticket)?.let {
                            val code = opaque()
                            codes[code] = it.copy(expires = now() + 120_000)
                            code to it
                        }
                    }
                    if (result == null) call.respondText("Authorization request expired.", status = HttpStatusCode.BadRequest)
                    else {
                        val (code, request) = result
                        val separator = if ('?' in request.redirect) "&" else "?"
                        val location = request.redirect + separator + "code=" + quote(code) +
                            (request.state?.let { "&state=" + quote(it) } ?: "")
                        call.response.header(HttpHeaders.Location, location)
                        call.respondText("", status = HttpStatusCode.SeeOther)
                    }
                }
            }
        }
        oauthRoute("/token") {
            post {
                val form = try { call.form() } catch (_: Exception) { null }
                if (form == null) call.error("invalid_request")
                else if (form.getAll("grant_type") != listOf("authorization_code")) call.error("unsupported_grant_type")
                else {
                    val grant = try {
                        val id = form.unique("client_id") ?: error("client")
                        val code = form.unique("code") ?: error("code")
                        val redirect = form.unique("redirect_uri") ?: error("redirect")
                        val verifier = form.unique("code_verifier") ?: error("verifier")
                        require(client(id) != null && verifierPattern.matches(verifier))
                        require(form.unique("resource") in listOf(null, resource))
                        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
                        synchronized(lock) {
                            prune()
                            codes[code]?.takeIf { it.client == id && it.redirect == redirect && equal(it.challenge, challenge) }?.also { codes.remove(code) }
                        }
                    } catch (_: Exception) { null }
                    if (grant == null) call.error("invalid_grant")
                    else call.json(buildJsonObject {
                        put("access_token", bearer)
                        put("token_type", "Bearer")
                        put("expires_in", TEN_YEARS)
                        put("scope", grant.scope)
                    })
                }
            }
        }
    }
}
