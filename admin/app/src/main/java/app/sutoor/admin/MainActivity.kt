package app.sutoor.admin

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import app.sutoor.admin.ui.AdminRoot
import app.sutoor.admin.ui.LocalAr
import app.sutoor.admin.ui.LocalState
import app.sutoor.admin.ui.glass.AdminThemes
import app.sutoor.admin.ui.glass.GlassTheme
import java.util.Locale

/**
 * Owner-only control app. FragmentActivity for BiometricPrompt. FLAG_SECURE blocks screenshots and the recents
 * thumbnail; the app locks itself every time it goes to the background.
 */
class MainActivity : FragmentActivity() {
    private val state get() = (application as AdminApp).state
    private val cairo = FontFamily(Font(R.font.cairo))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (state.screenShield) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            val s = state
            val activeTheme = AdminThemes.byId(s.themeId)
            val isDark = activeTheme.colors.dark
            val ar = when (s.lang) { "ar" -> true; "en" -> false; else -> Locale.getDefault().language != "en" }
            val view = LocalView.current
            SideEffect {
                @Suppress("DEPRECATION")
                runCatching {
                    if (s.screenShield) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !isDark
                        isAppearanceLightNavigationBars = !isDark
                    }
                }
            }
            GlassTheme(dark = isDark, family = cairo, colors = activeTheme.colors) {
                CompositionLocalProvider(LocalAr provides ar, LocalState provides s, LocalLayoutDirection provides if (ar) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    LaunchedEffect(s.message) { s.message?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show(); s.message = null } }
                    AdminRoot(onBiometric = { title, ok -> biometric(title, ok) }, biometricAvailable = biometricAvailable())
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) state.lock() // auto-lock on background
    }

    fun biometricAvailable(): Boolean = state.biometric && BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** Strong biometric prompt; the PIN keypad on screen is the fallback. */
    fun biometric(title: String, onOk: () -> Unit) {
        if (!biometricAvailable()) return
        val ar = state.lang != "en" && Locale.getDefault().language != "en" || state.lang == "ar"
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(if (ar) "لوحة سطور — للمالك فقط" else "Sutoor Admin — owner only")
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .setNegativeButtonText(if (ar) "استخدم الرمز" else "Use PIN")
                .setConfirmationRequired(true)
                .build(),
        )
    }
}
