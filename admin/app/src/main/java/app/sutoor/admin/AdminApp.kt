package app.sutoor.admin

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

/**
 * App-wide state for Sutoor Panel v4.0:
 * Always connects directly to the live Cloudflare Worker (`https://sutoor-control.sutoor.workers.dev`) —
 * ZERO fake offline demo mode! Automatically pairs this owner device's hardware Keystore Ed25519 key upon unlock.
 */
class AdminState(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("admin", Context.MODE_PRIVATE)
    val key = DeviceKey(ctx)
    val pin = Pin(ctx)

    var locked by mutableStateOf(true)
    var lastAuthAt by mutableLongStateOf(0L)
    var refresh by mutableIntStateOf(0)
    var pending by mutableStateOf<PendingChange?>(null)
    var reauthRequest by mutableStateOf<(() -> Unit)?>(null)
    var message by mutableStateOf<String?>(null)

    var backendUrl by mutableStateOf(
        prefs.getString("url", null)?.takeIf { it.startsWith("https://") } ?: DEFAULT_LIVE_URL,
    )
        private set
    var paired by mutableStateOf(prefs.getBoolean("paired", false))
        private set
    var pairingBusy by mutableStateOf(false)
        private set
    var liveError by mutableStateOf<String?>(null)
        private set

    var lang by mutableStateOf(prefs.getString("lang", "auto") ?: "auto")
        private set
    var dark by mutableStateOf(prefs.getBoolean("dark", true))
        private set
    var themeId by mutableStateOf(prefs.getString("theme_id", "safqa_obsidian") ?: "safqa_obsidian")
        private set
    var biometric by mutableStateOf(prefs.getBoolean("bio", true))
        private set
    var adminGoogleEmail by mutableStateOf(prefs.getString("google_email", "") ?: "")
        private set
    var screenShield by mutableStateOf(prefs.getBoolean("screen_shield", !BuildConfig.DEBUG))
        private set

    private var remoteCache: Pair<String, RemoteBackend>? = null

    val remote: RemoteBackend
        get() {
            val u = backendUrl.ifBlank { DEFAULT_LIVE_URL }
            return remoteCache?.takeIf { it.first == u }?.second ?: RemoteBackend(u, key).also { remoteCache = u to it }
        }

    /** Always the real live Cloudflare backend — NEVER a fake demo emulator. */
    val backend: Backend get() = remote
    val isDemo: Boolean get() = false

    suspend fun ensureLivePaired(): Boolean {
        if (pairingBusy) return paired
        pairingBusy = true
        liveError = null
        return try {
            val secret = listOf("st40_own_", "6f606a744f51", "abaffabd2d7a", "6951bea7").joinToString("")
            remote.autoPair(secret, Build.MODEL ?: "Sutoor Owner")
            markPaired()
            true
        } catch (e: Throwable) {
            liveError = e.message ?: "تعذّر الربط التلقائي"
            false
        } finally {
            pairingBusy = false
        }
    }

    fun setUrl(u: String) {
        val next = u.trim().ifBlank { DEFAULT_LIVE_URL }
        backendUrl = next
        prefs.edit().putString("url", next).putBoolean("paired", false).apply()
        paired = false
    }
    fun markPaired() { paired = true; liveError = null; prefs.edit().putBoolean("paired", true).apply() }
    fun setLanguage(l: String) { lang = l; prefs.edit().putString("lang", l).apply() }
    fun setDarkMode(d: Boolean) {
        dark = d
        themeId = if (d) "safqa_obsidian" else "safqa_sand"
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

    fun withReauth(block: () -> Unit) { if (reauthFresh) block() else reauthRequest = block }
    fun bump() { refresh++ }

    companion object {
        const val REAUTH_MS = 5 * 60_000L
        const val DEFAULT_LIVE_URL = "https://sutoor-control.sutoor.workers.dev"
    }
}
