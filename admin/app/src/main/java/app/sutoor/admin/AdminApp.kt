package app.sutoor.admin

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.sutoor.admin.data.DemoBackend
import app.sutoor.admin.net.Backend
import app.sutoor.admin.net.RemoteBackend
import app.sutoor.admin.security.DeviceKey
import app.sutoor.admin.security.Pin

class AdminApp : Application() {
    lateinit var state: AdminState
    override fun onCreate() {
        super.onCreate()
        AdminCrashGuard.install(this)
        state = AdminState(this)
    }
}

/** A change waiting for its reason + re-auth (every write goes through this, so every write is audited with a why). */
class PendingChange(val title: String, val summary: String, val needsReason: Boolean = true, val run: suspend (reason: String, reauthAt: Long) -> String?)

/** App-wide state: lock, device identity, backend mode (remote or demo), preferences. */
class AdminState(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("admin", Context.MODE_PRIVATE)
    val key = DeviceKey(ctx)
    val pin = Pin(ctx)

    var locked by mutableStateOf(true)
    /** Last successful biometric/PIN check; sensitive actions need one within [REAUTH_MS]. */
    var lastAuthAt by mutableLongStateOf(0L)
    var refresh by mutableIntStateOf(0)
    var pending by mutableStateOf<PendingChange?>(null)
    var reauthRequest by mutableStateOf<(() -> Unit)?>(null)
    var message by mutableStateOf<String?>(null)

    var backendUrl by mutableStateOf(prefs.getString("url", "") ?: "")
        private set
    var paired by mutableStateOf(prefs.getBoolean("paired", false))
        private set
    var lang by mutableStateOf(prefs.getString("lang", "auto") ?: "auto")
        private set
    var dark by mutableStateOf(prefs.getBoolean("dark", true))
        private set
    var themeId by mutableStateOf(prefs.getString("theme_id", if (prefs.getBoolean("dark", true)) "control_teal" else "daylight_paper") ?: "control_teal")
        private set
    var biometric by mutableStateOf(prefs.getBoolean("bio", true))
        private set
    var adminGoogleEmail by mutableStateOf(prefs.getString("google_email", "") ?: "")
        private set
    var screenShield by mutableStateOf(prefs.getBoolean("screen_shield", !BuildConfig.DEBUG))
        private set
    /** Forced demo even when a backend is configured (e.g. it is down). */
    var forceDemo by mutableStateOf(false)

    private val demoBackend by lazy { DemoBackend(key.deviceId, key.publicKeyB64) }
    private var remoteCache: Pair<String, RemoteBackend>? = null

    val remote: RemoteBackend?
        get() = backendUrl.takeIf { it.startsWith("https://") }?.let { u ->
            remoteCache?.takeIf { it.first == u }?.second ?: RemoteBackend(u, key).also { remoteCache = u to it }
        }

    val backend: Backend get() = if (!forceDemo && paired) remote ?: demoBackend else demoBackend
    val isDemo: Boolean get() = backend.demo

    fun setUrl(u: String) { backendUrl = u.trim(); prefs.edit().putString("url", backendUrl).putBoolean("paired", false).apply(); paired = false }
    fun markPaired() { paired = true; forceDemo = false; prefs.edit().putBoolean("paired", true).apply() }
    fun setLanguage(l: String) { lang = l; prefs.edit().putString("lang", l).apply() }
    fun setDarkMode(d: Boolean) {
        dark = d
        themeId = if (d) "control_teal" else "daylight_paper"
        prefs.edit().putBoolean("dark", d).putString("theme_id", themeId).apply()
    }
    fun setTheme(id: String, isDark: Boolean) {
        themeId = id
        dark = isDark
        prefs.edit().putString("theme_id", id).putBoolean("dark", isDark).apply()
    }
    fun setBiometricOn(b: Boolean) { biometric = b; prefs.edit().putBoolean("bio", b).apply() }
    fun saveGoogleEmail(email: String) { adminGoogleEmail = email.trim().lowercase(); prefs.edit().putString("google_email", adminGoogleEmail).apply() }
    fun saveScreenShield(on: Boolean) { screenShield = on; prefs.edit().putBoolean("screen_shield", on).apply() }

    fun unlocked() { locked = false; lastAuthAt = System.currentTimeMillis() }
    fun lock() { locked = true; pending = null; reauthRequest = null }
    val reauthFresh: Boolean get() = System.currentTimeMillis() - lastAuthAt < REAUTH_MS

    /** Run [block] after a fresh biometric/PIN check (5-minute window, same as the backend enforces). */
    fun withReauth(block: () -> Unit) { if (reauthFresh) block() else reauthRequest = block }

    fun bump() { refresh++ }

    companion object { const val REAUTH_MS = 5 * 60_000L }
}
