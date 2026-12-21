package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Emoji3D
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassBackdrop
import app.sutoor.admin.ui.glass.GlassBarIcon
import app.sutoor.admin.ui.glass.GlassButton
import app.sutoor.admin.ui.glass.GlassCard
import app.sutoor.admin.ui.glass.GlassDialog
import app.sutoor.admin.ui.glass.GlassTabBar
import app.sutoor.admin.ui.glass.GlassTabItem
import app.sutoor.admin.ui.glass.GlassTextAction
import app.sutoor.admin.ui.glass.GlassTopBar
import app.sutoor.admin.ui.glass.glass
import app.sutoor.admin.ui.glass.glassSource
import kotlinx.coroutines.launch

@Composable
fun AdminRoot(onBiometric: (String, () -> Unit) -> Unit, biometricAvailable: Boolean, startTab: Int = 0, startPage: String? = null) {
    val s = LocalState.current
    GlassBackdrop {
        if (s.locked) LockScreen(onBiometric, biometricAvailable)
        else {
            Shell(startTab, startPage)
            PendingChangeDialog()
            s.reauthRequest?.let { req -> ReauthDialog(onBiometric, biometricAvailable, onOk = { s.reauthRequest = null; s.lastAuthAt = System.currentTimeMillis(); req() }, onCancel = { s.reauthRequest = null }) }
        }
    }
}

/** Shared list scaffold: floating glass top bar + tab bar over scrolling content. */
@Composable
fun ScreenList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().glassSource(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 118.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun Shell(startTab: Int, startPage: String?) {
    val s = LocalState.current
    var tab by remember { mutableIntStateOf(startTab.coerceIn(0, 4)) }
    // null = a tab; "settings"
    var page by remember { mutableStateOf(startPage) }
    val settings = page != null
    val titles = listOf(t("الرئيسية", "Home"), t("التحكم", "Control"), t("المجتمع", "Community"), t("الإشعارات", "Alerts"), t("السجل", "Audit"))
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            val pg = page
            if (pg == "settings") SettingsScreen(onClose = { page = null })
            else when (tab) {
                0 -> DashboardScreen(onOpenTab = { tab = it.coerceIn(0, 4) })
                1 -> ControlScreen()
                2 -> CommunityLiveScreen()
                3 -> BroadcastsScreen()
                else -> AuditScreen()
            }
        }
        GlassTopBar(
            title = {
                Column {
                    Text(if (page == "settings") t("الإعدادات والثيمات والأمان", "Settings, themes & security") else titles[tab], style = Glass.type.title3, maxLines = 1)
                    Text(
                        when {
                            s.pairingBusy -> t("جارٍ التوثيق مع الخادم الحي…", "Connecting to live server…")
                            s.paired -> t("متصل مباشر · ", "Live · ") + s.backendUrl.removePrefix("https://")
                            else -> t("خادم سطور الحي · ", "Sutoor Live · ") + s.backendUrl.removePrefix("https://")
                        },
                        style = Glass.type.caption, color = if (s.paired) Color(0xFF2ECC71) else Glass.colors.accent, maxLines = 1,
                    )
                }
            },
            navigation = {
                Box(Modifier.padding(start = 6.dp)) { Emoji3D(E3.HighVoltage, 30.dp) }
            },
            actions = {
                GlassBarIcon(onClick = { s.bump() }, contentDescription = t("تحديث", "Refresh")) { Text("↻", style = Glass.type.title2) }
                GlassBarIcon(onClick = { s.lock() }, contentDescription = t("قفل", "Lock")) { Emoji3D(E3.Locked, 24.dp) }
                GlassBarIcon(onClick = { page = if (page == "settings") null else "settings" }, contentDescription = t("الإعدادات", "Settings")) { Emoji3D(if (page == "settings") E3.CrossMark else E3.Gear, 24.dp) }
            },
        )
        GlassTabBar(
            items = listOf(
                GlassTabItem(titles[0], E3.BarChart),
                GlassTabItem(titles[1], E3.HighVoltage),
                GlassTabItem(titles[2], E3.SmilingFace),
                GlassTabItem(titles[3], E3.Bell),
                GlassTabItem(titles[4], E3.Ledger),
            ),
            selected = if (settings) -1 else tab,
            onSelect = { tab = it; page = null },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

// ------------------------------------------------------------------ change → reason → re-auth → run

@Composable
private fun PendingChangeDialog() {
    val s = LocalState.current
    val p = s.pending ?: return
    val scope = rememberCoroutineScope()
    var reason by remember(p) { mutableStateOf("") }
    var busy by remember(p) { mutableStateOf(false) }
    var error by remember(p) { mutableStateOf<String?>(null) }
    val okLabel = t("تأكيد بالبصمة", "Confirm with biometrics")
    GlassDialog(
        onDismiss = { if (!busy) s.pending = null },
        title = p.title,
        emoji = E3.Key,
        confirm = {
            GlassTextAction(if (busy) t("جارٍ التنفيذ…", "Working…") else okLabel, onClick = {
                if (busy || (p.needsReason && reason.trim().length < 3)) return@GlassTextAction
                s.withReauth {
                    busy = true
                    scope.launch {
                        val r = runCatching { p.run(reason.trim(), s.lastAuthAt) }
                        busy = false
                        r.onSuccess { msg -> s.pending = null; s.message = msg ?: "✓"; s.bump() }.onFailure { e -> error = errText(e) }
                    }
                }
            })
        },
        dismiss = { GlassTextAction(t("إلغاء", "Cancel"), onClick = { if (!busy) s.pending = null }, color = Glass.colors.textSecondary) },
    ) {
        Column {
            if (p.summary.isNotBlank()) Text(p.summary, style = Glass.type.callout, color = Glass.colors.textSecondary)
            if (p.needsReason) GlassField(reason, { reason = it }, t("السبب (يُحفظ في السجل، إلزامي)", "Reason (saved in the audit log, required)"), singleLine = false, minHeight = 64)
            Text(
                t("سيُطبَّق فوراً على خادم سطور الحي ويُسجَّل ويمكن التراجع عنه من السجل.", "Applies live to the real Sutoor Cloudflare server, audited & rollbackable."),
                style = Glass.type.caption, color = Glass.colors.accent2, modifier = Modifier.padding(top = 6.dp),
            )
            error?.let { Text(it, style = Glass.type.footnote, color = Color(0xFFE5484D), modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}

// ------------------------------------------------------------------ lock

@Composable
private fun LockScreen(onBiometric: (String, () -> Unit) -> Unit, biometricAvailable: Boolean) {
    val s = LocalState.current
    var setup by remember { mutableStateOf(!s.pin.isSet) }
    var first by remember { mutableStateOf<String?>(null) }
    var entry by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val title = t("افتح لوحة سطور", "Unlock Sutoor Admin")
    LaunchedEffect(Unit) { if (!setup && biometricAvailable) onBiometric(title) { s.unlocked() } }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Emoji3D(E3.Locked, 84.dp)
        Spacer(Modifier.height(14.dp))
        Text(t("لوحة سطور", "Sutoor Admin"), style = Glass.type.largeTitle)
        Text(
            when {
                setup && first == null -> t("اختر رمزًا سريًا من 6 أرقام (بديل البصمة)", "Choose a 6-digit PIN (biometric fallback)")
                setup -> t("أعد إدخال الرمز للتأكيد", "Re-enter the PIN to confirm")
                else -> t("للمالك فقط · أدخل الرمز أو استخدم البصمة", "Owner only · enter PIN or use biometrics")
            },
            style = Glass.type.callout, color = Glass.colors.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        PinDots(entry.length)
        error?.let { Text(it, style = Glass.type.footnote, color = Color(0xFFE5484D), modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(16.dp))
        val wrong = t("رمز غير صحيح", "Wrong PIN")
        val mismatch = t("الرمزان غير متطابقين", "PINs don't match")
        val lockedMsg = t("محاولات كثيرة، انتظر قليلًا", "Too many attempts, wait a moment")
        PinPad(
            onDigit = { d ->
                if (entry.length >= 6) return@PinPad
                entry += d
                if (entry.length == 6) {
                    val e = entry; entry = ""
                    when {
                        setup && first == null -> { first = e; error = null }
                        setup -> if (e == first) { s.pin.set(e); setup = false; first = null; s.unlocked() } else { first = null; error = mismatch }
                        s.pin.lockedFor() > 0 -> error = lockedMsg
                        s.pin.check(e) -> { error = null; s.unlocked() }
                        else -> error = if (s.pin.lockedFor() > 0) lockedMsg else wrong
                    }
                }
            },
            onDelete = { entry = entry.dropLast(1) },
            onBiometric = if (!setup && biometricAvailable) ({ onBiometric(title) { s.unlocked() } }) else null,
        )
    }
}

@Composable
private fun ReauthDialog(onBiometric: (String, () -> Unit) -> Unit, biometricAvailable: Boolean, onOk: () -> Unit, onCancel: () -> Unit) {
    val s = LocalState.current
    var entry by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val title = t("تأكيد هويتك", "Confirm it's you")
    LaunchedEffect(Unit) { if (biometricAvailable) onBiometric(title, onOk) }
    GlassDialog(onDismiss = onCancel, title = title, emoji = E3.Key, confirm = { GlassTextAction(t("إلغاء", "Cancel"), onCancel, color = Glass.colors.textSecondary) }) {
        val wrong = t("رمز غير صحيح", "Wrong PIN")
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(t("إجراء حساس: البصمة أو الرمز مطلوبان (صالح 5 دقائق).", "Sensitive action: biometrics or PIN required (valid 5 minutes)."), style = Glass.type.footnote, color = Glass.colors.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            PinDots(entry.length)
            error?.let { Text(it, style = Glass.type.footnote, color = Color(0xFFE5484D)) }
            Spacer(Modifier.height(8.dp))
            PinPad(onDigit = { d ->
                if (entry.length < 6) entry += d
                if (entry.length == 6) { val e = entry; entry = ""; if (s.pin.check(e)) onOk() else error = wrong }
            }, onDelete = { entry = entry.dropLast(1) }, onBiometric = if (biometricAvailable) ({ onBiometric(title, onOk) }) else null, compact = true)
        }
    }
}

@Composable
private fun PinDots(n: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(6) { i ->
            Box(Modifier.size(14.dp).glass(CircleShape, tint = if (i < n) Glass.colors.accent else Glass.colors.text.copy(alpha = 0.12f)))
        }
    }
}

@Composable
private fun PinPad(onDigit: (String) -> Unit, onDelete: () -> Unit, onBiometric: (() -> Unit)?, compact: Boolean = false) {
    val sz = if (compact) 56.dp else 74.dp
    // keypad stays LTR (1-2-3 order) even in Arabic, like the system keypad
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("bio", "0", "del")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp)) {
                    row.forEach { k ->
                        when (k) {
                            "bio" -> if (onBiometric != null) GlassButton(onBiometric, Modifier.size(sz), height = sz, contentPadding = PaddingValues(0.dp)) { Emoji3D(E3.Key, 28.dp) } else Spacer(Modifier.size(sz))
                            "del" -> GlassButton(onDelete, Modifier.size(sz), height = sz, contentPadding = PaddingValues(0.dp)) { Text("⌫", style = Glass.type.title2) }
                            else -> GlassButton({ onDigit(k) }, Modifier.size(sz), height = sz, contentPadding = PaddingValues(0.dp)) { Text(k, style = Glass.type.title1, color = Glass.colors.text) }
                        }
                    }
                }
            }
        }
    }
}

/** Glass card with a title row, used by every screen. */
@Composable
fun Panel(title: String, emoji: E3? = null, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    GlassCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            emoji?.let { Emoji3D(it, 26.dp); Spacer(Modifier.width(8.dp)) }
            Text(title, style = Glass.type.headline, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, style = Glass.type.subhead, color = Glass.colors.textSecondary, modifier = Modifier.weight(1f))
        Text(v, style = Glass.type.subhead, color = Glass.colors.text)
    }
}

@Composable
fun Bar(label: String, value: Int, max: Int, color: Color = Glass.colors.accent) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row { Text(label, style = Glass.type.footnote, modifier = Modifier.weight(1f)); Text(value.toString(), style = Glass.type.footnote, color = Glass.colors.textSecondary) }
        Box(Modifier.fillMaxWidth().height(8.dp).glass(RoundedCornerShape(50), tint = Glass.colors.text.copy(alpha = 0.08f), rim = false)) {
            Box(Modifier.fillMaxWidth((value.toFloat() / max.coerceAtLeast(1)).coerceIn(0.02f, 1f)).height(8.dp).glass(RoundedCornerShape(50), tint = color.copy(alpha = 0.85f), rim = false))
        }
    }
}
