package app.sutoor.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.sutoor.admin.BuildConfig
import app.sutoor.admin.ui.glass.AdminThemes
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassListRow
import app.sutoor.admin.ui.glass.GlassSegmented
import app.sutoor.admin.ui.glass.GlassToggle
import kotlinx.coroutines.launch

/** Backend URL + one-time pairing (device binding), paired devices, language, theme, lock. */
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val s = LocalState.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(s.backendUrl) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val devices = rememberLoad { s.backend.call("GET", "/admin/devices") }
    val me = rememberLoad { s.backend.call("GET", "/admin/me") }
    val tRevoke = t("إلغاء ربط جهاز", "Revoke a device")
    val pairedOk = t("تم الربط ✓ هذا الجهاز هو المالك الآن.", "Paired ✓ this device is now the owner.")
    val reachable = t("الخادم متاح ✓", "Backend reachable ✓")
    val unreachable = t("الخادم غير متاح", "Backend unreachable")
    val needHttps = t("الرابط يجب أن يبدأ بـ https://", "URL must start with https://")
    ScreenList {
        item {
            var gEmail by remember(s.adminGoogleEmail) { mutableStateOf(s.adminGoogleEmail) }
            Panel(t("تسجيل الدخول بحساب Google للمشرف", "Admin Google Sign-In"), E3.Crown) {
                Text(t("اربط بريد Google الخاص بالمالك لتوثيق الجلسات والرسائل الرسمية عبر سيرفر سطور المباشر.", "Link the owner's Google account to authenticate admin sessions and official dispatches on the live Sutoor server."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                GlassField(gEmail, { gEmail = it.trim() }, "owner@gmail.com")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    SmallButton(t("حفظ حساب Google ✓", "Link Google ✓"), prominent = true, enabled = gEmail.contains('@')) {
                        s.saveGoogleEmail(gEmail)
                        status = "Google ✓ $gEmail"
                    }
                    if (s.adminGoogleEmail.isNotEmpty()) SmallButton(t("فصل", "Unlink")) {
                        s.saveGoogleEmail(""); gEmail = ""
                    }
                }
                if (s.adminGoogleEmail.isNotEmpty()) KeyValue(t("الحساب المتصل", "Connected account"), s.adminGoogleEmail)
            }
        }
        item {
            Panel(t("الخادم", "Backend"), E3.Cloud) {
                Text(t("اتركه فارغًا للعمل في الوضع التجريبي بدون خادم.", "Leave empty to use the offline demo mode."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                GlassField(url, { url = it.trim() }, "https://sutoor-control.sutoor.workers.dev")
                if (url.isEmpty()) SmallButton(t("استخدم خادم سطور الرسمي", "Use official Sutoor backend")) { url = "https://sutoor-control.sutoor.workers.dev" }
                GlassField(code, { code = it.trim() }, t("رمز الربط لمرة واحدة (من الخادم)", "One-time pairing code (from the backend)"), password = false)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    SmallButton(t("فحص", "Test"), enabled = !busy) {
                        if (!url.startsWith("https://")) { status = needHttps; return@SmallButton }
                        busy = true
                        scope.launch { s.setUrl(url); status = if (s.remote?.health() == true) reachable else unreachable; busy = false }
                    }
                    SmallButton(t("ربط هذا الجهاز", "Pair this device"), prominent = true, enabled = !busy && code.length >= 8) {
                        if (!url.startsWith("https://")) { status = needHttps; return@SmallButton }
                        busy = true
                        scope.launch {
                            s.setUrl(url)
                            status = runCatching { s.remote!!.pair(code, android.os.Build.MODEL ?: "owner"); s.markPaired(); s.bump(); pairedOk }.getOrElse { errText(it) }
                            code = ""; busy = false
                        }
                    }
                    if (s.backendUrl.isNotEmpty()) SmallButton(t("الوضع التجريبي", "Demo mode")) { s.setUrl(""); url = ""; s.bump() }
                }
                status?.let { Text(it, style = Glass.type.footnote, color = Glass.colors.accent2, modifier = Modifier.padding(top = 6.dp)) }
                KeyValue(t("الحالة", "Mode"), if (s.isDemo) t("تجريبي", "Demo") else t("متصل وموثّق", "Live, paired"))
            }
        }
        item {
            Panel(t("هوية هذا الجهاز", "This device's identity"), E3.MobilePhone) {
                if (me is Load.Ok) {
                    val role = me.v.optString("role", "owner")
                    val permsN = me.v.optJSONArray("perms")?.length() ?: 0
                    KeyValue(t("الرتبة", "Role"), if (role == "owner") t("المالك (كامل الصلاحيات)", "Owner (full access)") else "$role ($permsN perms)")
                }
                KeyValue(t("معرّف الجهاز", "Device id"), s.key.deviceId)
                KeyValue(t("بصمة المفتاح", "Key fingerprint"), s.key.fingerprint)
                Text(t("مفتاح Ed25519 محفوظ مشفّرًا بمفتاح Android Keystore ولا يغادر الهاتف. كل طلب تحكم موقّع به.", "Ed25519 key stored encrypted by an Android Keystore key; it never leaves the phone. Every control request is signed with it."), style = Glass.type.caption, color = Glass.colors.textTertiary)
            }
        }
        item {
            LoadView(devices) { j ->
                Panel(t("الأجهزة المربوطة", "Paired devices"), E3.Link) {
                    j.optJSONArray("devices").objects().forEach { d ->
                        val me = d.optString("id") == s.key.deviceId
                        GlassListRow(d.optString("label") + if (me) t(" (هذا الجهاز)", " (this device)") else "", subtitle = d.optString("id") + " · " + fmtTime(d.optLong("createdAt")), emoji = if (d.optBoolean("revoked")) E3.CrossMark else E3.Key,
                            onClick = if (me || d.optBoolean("revoked")) null else ({ s.change(tRevoke, d.optString("id")) { r, at -> s.backend.call("DELETE", "/admin/devices/${d.optString("id")}", null, r, at); null } }))
                    }
                }
            }
        }
        item {
            Panel(t("القفل والأمان", "Lock & security"), E3.Locked) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("فتح بالبصمة (قوية)", "Unlock with strong biometrics"), style = Glass.type.callout, modifier = Modifier.weight(1f))
                    GlassToggle(s.biometric, { s.setBiometricOn(it) })
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("منع لقطات وتسجيل الشاشة (FLAG_SECURE)", "Block screenshots & screen recording"), style = Glass.type.callout, modifier = Modifier.weight(1f))
                    GlassToggle(s.screenShield, { s.saveScreenShield(it) })
                }
                Text(t("يُقفل التطبيق تلقائيًا عند الخروج منه، ولا يسمح بلقطات الشاشة. الإجراءات الحساسة تطلب تأكيدًا كل 5 دقائق.", "Auto-locks when you leave, blocks screenshots; sensitive actions re-confirm every 5 minutes."), style = Glass.type.caption, color = Glass.colors.textTertiary)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { SmallButton(t("اقفل الآن", "Lock now")) { s.lock() } }
            }
        }
        item {
            Panel(t("المظهر والثيمات المتكاملة واللغة", "Themes, look & language"), E3.ArtistPalette) {
                GlassSegmented(listOf(t("تلقائي", "Auto"), "العربية", "English"), listOf("auto", "ar", "en").indexOf(s.lang).coerceAtLeast(0), { s.setLanguage(listOf("auto", "ar", "en")[it]) })
                Spacer(Modifier.height(10.dp))
                Text(t("ثيمات لوحة سطور الجذرية (تُغيّر الخلفية والبطاقات والأشرطة بالكامل)", "Radical panel themes (transforms backgrounds, cards & bars)"), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                val isAr = LocalAr.current
                AdminThemes.all.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { th ->
                            val selected = s.themeId == th.id
                            Row(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (selected) Glass.colors.accent.copy(alpha = 0.18f) else Glass.colors.tintThin)
                                    .border(if (selected) 1.5.dp else 0.8.dp, if (selected) Glass.colors.accent else Glass.colors.separator, RoundedCornerShape(14.dp))
                                    .clickable { s.setTheme(th.id, th.colors.dark) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(22.dp).clip(CircleShape).background(th.swatchBg).border(2.dp, th.swatchAccent, CircleShape))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isAr) th.nameAr else th.nameEn, style = Glass.type.footnote, color = Glass.colors.text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Panel(t("عن التطبيق", "About"), E3.Scroll) {
                KeyValue(t("الإصدار", "Version"), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                KeyValue("appId", BuildConfig.APPLICATION_ID)
                Text(t("للمالك فقط · لا يُنشر على المتجر. مكتبات: Jetpack Compose و AndroidX Biometric (Apache-2.0)، Haze (Apache-2.0)، Tink (Apache-2.0)، رموز Fluent Emoji (MIT)، خط Cairo (OFL).", "Owner only · never published. Libraries: Jetpack Compose & AndroidX Biometric (Apache-2.0), Haze (Apache-2.0), Tink (Apache-2.0), Fluent Emoji (MIT), Cairo font (OFL)."), style = Glass.type.caption, color = Glass.colors.textTertiary)
                Row(Modifier.padding(top = 8.dp)) { SmallButton(t("رجوع", "Back")) { onClose() } }
            }
        }
    }
}
