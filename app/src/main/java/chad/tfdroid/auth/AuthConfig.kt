package chad.tfdroid.auth

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chad.tfdroid.CredentialStore
import java.security.SecureRandom

enum class AuthMode(val label: String) {
    None("No auth"), OAuth("Bearer OAuth"), Both("Both");

    val protectedPath: String? get() = when (this) {
        None -> null
        OAuth -> "/mcp"
        Both -> "/mcp/oauth"
    }
}

internal class AuthConfig(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val credentials = CredentialStore(context)
    private val initial = runCatching { credentials.read("bearer") }
    private var saved by mutableStateOf(initial.getOrDefault(""))
    var mode by mutableStateOf(AuthMode.entries.firstOrNull {
        it.name == prefs.getString("authMode", null)
    } ?: if (prefs.getBoolean("oauth", false)) AuthMode.OAuth else AuthMode.None)
        private set
    var bearer by mutableStateOf(saved)
        private set
    var error by mutableStateOf(if (initial.isFailure) "Could not load bearer." else null)
        private set
    var activeMode by mutableStateOf<AuthMode?>(null)
        private set
    private var appliedBearer by mutableStateOf<String?>(null)
    @Volatile
    private var applied: AuthPolicy? = null
    val policy: AuthPolicy? get() = applied

    val bearerSaved get() = bearer == saved && error == null
    val bearerValid get() = bearer.length in 32..256 && bearerPattern.matches(bearer)
    val validationError: String? get() = when {
        mode == AuthMode.None -> null
        !bearerValid -> "Enter a valid bearer of 32 to 256 characters."
        !bearerSaved -> "Save the bearer before applying authentication."
        else -> null
    }
    val pendingChanges: Boolean get() = activeMode != mode || (mode != AuthMode.None && appliedBearer != bearer)

    fun changeMode(value: AuthMode) {
        mode = value
        prefs.edit().putString("authMode", value.name).remove("oauth").apply()
    }

    fun changeBearer(value: String) {
        if (value.length <= 256 && value.none(Char::isISOControl)) bearer = value
    }

    fun saveBearer() {
        if (!bearerValid) return
        try {
            credentials.write("bearer", bearer)
            saved = bearer
            error = null
        } catch (_: Exception) {
            error = "Could not save bearer."
        }
    }

    fun generateBearer() {
        val bytes = ByteArray(64).also(random::nextBytes)
        bearer = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        saveBearer()
    }

    fun apply(): Boolean {
        if (validationError != null) return false
        if (!pendingChanges) return true
        val token = saved.takeUnless { mode == AuthMode.None }
        replacePolicy(AuthPolicy(mode, token))
        activeMode = mode
        appliedBearer = token
        return true
    }

    fun endListenerRun() {
        val mode = activeMode ?: return
        replacePolicy(AuthPolicy(mode, appliedBearer))
    }

    private fun replacePolicy(value: AuthPolicy) {
        val previous = applied
        applied = value
        previous?.retire()
    }

    private companion object {
        val bearerPattern = Regex("[A-Za-z0-9._~+/-]+=*")
        val random = SecureRandom()
    }
}
