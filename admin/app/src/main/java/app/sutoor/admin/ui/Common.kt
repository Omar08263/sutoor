package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sutoor.admin.AdminState
import app.sutoor.admin.net.BackendException
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Emoji3D
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassCard
import app.sutoor.admin.ui.glass.glass
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val LocalAr = staticCompositionLocalOf { true }
val LocalState = staticCompositionLocalOf<AdminState> { error("no state") }

/** Arabic-first bilingual text. */
@Composable fun t(ar: String, en: String): String = if (LocalAr.current) ar else en

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)
fun JSONObject.longOrNull(k: String): Long? = if (isNull(k) || !has(k)) null else optLong(k)
fun fmtTime(ms: Long): String = if (ms <= 0) "—" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
fun fmtBytes(b: Long): String = when { b > 1_000_000 -> String.format(Locale.US, "%.1f MB", b / 1e6); b > 1000 -> String.format(Locale.US, "%.0f KB", b / 1e3); else -> "$b B" }
/** One decimal with Latin digits (numbers stay consistent next to Latin ids and versions). */
fun f1(d: Double): String = String.format(Locale.US, "%.1f", d)

sealed interface Load<out T> { data object Loading : Load<Nothing>; data class Ok<T>(val v: T) : Load<T>; data class Err(val msg: String) : Load<Nothing> }

/** Load from the backend; reloads whenever any change bumps [AdminState.refresh] or the mode switches. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Load<T> {
    val s = LocalState.current
    var st by remember { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(s.refresh, s.paired, s.backendUrl, *keys) {
        st = Load.Loading
        if (!s.paired) s.ensureLivePaired()
        st = runCatching { Load.Ok(block()) }.getOrElse { e ->
            // Auto-recover if server lost device registration (re-pair once transparently)
            if (e is BackendException && (e.status == 403 || e.status == 401) && s.ensureLivePaired()) {
                runCatching { Load.Ok(block()) }.getOrElse { e2 -> Load.Err(errText(e2)) }
            } else {
                Load.Err(errText(e))
            }
        }
    }
    return st
}

fun errText(e: Throwable): String = when (e) {
    is BackendException -> "${e.code} (${e.status}): ${e.message}"
    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "offline: ${e.message ?: e.javaClass.simpleName}"
    else -> e.message ?: e.javaClass.simpleName
}

@Composable
fun <T> LoadView(l: Load<T>, content: @Composable (T) -> Unit) {
    when (l) {
        is Load.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text(t("جارٍ التحميل…", "Loading…"), color = Glass.colors.textSecondary, style = Glass.type.callout) }
        is Load.Err -> ErrorCard(l.msg)
        is Load.Ok -> content(l.v)
    }
}

@Composable
fun ErrorCard(msg: String) {
    val s = LocalState.current
    GlassCard(Modifier.fillMaxWidth(), tint = Color(0xFFB3261E).copy(alpha = 0.18f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji3D(E3.Warning, 28.dp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t("تعذّر الوصول للخادم", "Couldn't reach the backend"), style = Glass.type.headline)
                Text(msg, style = Glass.type.footnote, color = Glass.colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(t("إعادة الاتصال بالخادم الحي", "Reconnect live server"), prominent = true) { s.bump() }
        }
    }
}

@Composable
fun SectionTitle(text: String, emoji: E3? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        emoji?.let { Emoji3D(it, 22.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, style = Glass.type.title3, color = Glass.colors.text)
    }
}

@Composable
fun StatTile(label: String, value: String, emoji: E3, modifier: Modifier = Modifier, sub: String? = null) {
    GlassCard(modifier, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Emoji3D(emoji, 30.dp)
        Spacer(Modifier.height(6.dp))
        Text(value, style = Glass.type.title1, color = Glass.colors.text, maxLines = 1)
        Text(label, style = Glass.type.footnote, color = Glass.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        sub?.let { Text(it, style = Glass.type.caption, color = Glass.colors.accent2, maxLines = 1) }
    }
}

@Composable
fun SmallButton(label: String, prominent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    app.sutoor.admin.ui.glass.GlassButton(onClick, prominent = prominent, enabled = enabled, height = 38.dp, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
        Text(label, style = Glass.type.subhead, maxLines = 1)
    }
}

/** Text field in glass. */
@Composable
fun GlassField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, singleLine: Boolean = true, number: Boolean = false, password: Boolean = false, minHeight: Int = 44) {
    val c = Glass.colors
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = Glass.type.caption, color = c.textSecondary, modifier = Modifier.padding(start = 8.dp, bottom = 3.dp))
        Box(Modifier.fillMaxWidth().heightIn(min = minHeight.dp).glass(RoundedCornerShape(14.dp), tint = c.text.copy(alpha = if (c.dark) 0.10f else 0.05f), rim = false).padding(horizontal = 12.dp, vertical = 11.dp)) {
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth(), singleLine = singleLine,
                textStyle = Glass.type.callout.copy(color = c.text), cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(keyboardType = when { password -> KeyboardType.NumberPassword; number -> KeyboardType.Number; else -> KeyboardType.Text }),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
    }
}

@Composable
fun Pill(text: String, color: Color) {
    Box(Modifier.glass(RoundedCornerShape(50), tint = color.copy(alpha = 0.22f), rim = false).padding(horizontal = 10.dp, vertical = 3.dp)) {
        Text(text, style = Glass.type.caption, color = Glass.colors.text, maxLines = 1)
    }
}

/** Colour for version actions / statuses. */
fun statusColor(s: String): Color = when (s) {
    "block", "rejected", "ended", "suspended", "broken" -> Color(0xFFE5484D)
    "force" -> Color(0xFFF76B15)
    "warn", "pending", "scheduled", "draft" -> Color(0xFFFFC107)
    "live", "approved", "allow", "ok", "active" -> Color(0xFF30A46C)
    else -> Color(0xFF8ED0DE)
}

/** Queue a change: the root shows the reason dialog, then biometric/PIN re-auth, then runs it and refreshes. */
fun AdminState.change(title: String, summary: String = "", needsReason: Boolean = true, run: suspend (reason: String, reauthAt: Long) -> String?) {
    pending = app.sutoor.admin.PendingChange(title, summary, needsReason, run)
}
