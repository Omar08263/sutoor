package app.sutoor.admin.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassChip
import app.sutoor.admin.ui.glass.GlassListRow
import app.sutoor.admin.ui.glass.GlassSegmented
import app.sutoor.admin.ui.glass.GlassToggle
import org.json.JSONArray
import org.json.JSONObject

private val RBAC_ROLES = listOf(
    "gm" to ("المدير العام" to "General manager"),
    "sales" to ("العضويات والمبيعات" to "Sales & memberships"),
    "content" to ("المحتوى والحزم" to "Content & packs"),
    "support" to ("الدعم الفني" to "Technical support"),
    "analyst" to ("محلل (قراءة فقط)" to "Analyst (read-only)"),
)

@Composable
private fun roleLabel(role: String): String = when (role) {
    "owner" -> t("المالك", "Owner")
    else -> RBAC_ROLES.firstOrNull { it.first == role }?.second?.let { t(it.first, it.second) } ?: role
}

// ------------------------------------------------------------------ #201 RBAC Team, Invites & Staff Grants (V2-1)
@Composable
fun TeamRolesTool() {
    val s = LocalState.current
    val membersL = rememberLoad { s.backend.call("GET", "/admin/members") }
    val invitesL = rememberLoad { s.backend.call("GET", "/admin/invites") }
    val grantsL = rememberLoad { s.backend.call("GET", "/admin/staff-grants") }
    var lastCode by remember { mutableStateOf<String?>(null) }

    ScreenList {
        item {
            Note(t(
                "نظام الصلاحيات V2-1: المالك + 5 رتب محددة. كل عضو يدخل بدعوة لمرة واحدة مرتبطة بجهازه وتوقيع Ed25519.",
                "V2-1 RBAC: Owner + 5 scoped roles. Every member joins via a one-time device-bound invite with Ed25519 signing.",
            ))
        }
        lastCode?.let { code ->
            item {
                Panel(t("رمز الدعوة (يظهر مرة واحدة)", "Invite code (shown once)"), E3.Key) {
                    Text(code, style = Glass.type.title2, color = Glass.colors.accent)
                    Note(t("أرسله للعضو ليربط جهازه من الإعدادات. ينتهي تلقائيًا.", "Send this to the member to pair from Settings. Expires automatically."))
                    SmallButton(t("إخفاء", "Dismiss")) { lastCode = null }
                }
            }
        }
        item { SectionTitle(t("أعضاء الفريق", "Team members"), E3.Crown) }
        item {
            LoadView(membersL) { j ->
                val list = j.optJSONArray("members").objects()
                val tRemove = t("إزالة عضو من الفريق", "Remove team member")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list.isEmpty()) Panel(t("المالك فقط حاليًا", "Owner only so far"), E3.SmilingFace) {
                        Note(t("أنشئ دعوة أدناه لإضافة مدير عام أو دعم أو محتوى أو محلل.", "Create an invite below to add a GM, support, content or analyst member."))
                    }
                    list.forEach { m ->
                        val id = m.optString("id")
                        val role = m.optString("role")
                        GlassListRow(
                            title = m.str("name").ifEmpty { id },
                            subtitle = roleLabel(role) + " · " + id + " · " + fmtTime(m.optLong("createdAt")),
                            emoji = if (m.optBoolean("revoked")) E3.CrossMark else E3.Crown,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Pill(role, if (m.optBoolean("revoked")) statusColor("ended") else Glass.colors.accent)
                                    if (!m.optBoolean("revoked")) SmallButton("✕") {
                                        s.change(tRemove, "${m.str("name")} ($role)") { r, at ->
                                            s.backend.call("DELETE", "/admin/members/$id", null, r, at); null
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        item { CreateInvitePanel { code -> lastCode = code } }
        item { SectionTitle(t("الدعوات المعلّقة", "Pending invites"), E3.Link) }
        item {
            LoadView(invitesL) { j ->
                val list = j.optJSONArray("invites").objects()
                val tRevoke = t("إلغاء دعوة", "Revoke invite")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list.isEmpty()) Note(t("لا توجد دعوات معلّقة.", "No pending invites."))
                    list.forEach { inv ->
                        val id = inv.optString("id")
                        val used = inv.optBoolean("used") || inv.optBoolean("revoked")
                        GlassListRow(
                            title = inv.str("name").ifEmpty { id } + " · " + roleLabel(inv.optString("role")),
                            subtitle = t("تنتهي ", "expires ") + fmtTime(inv.optLong("expiresAt")),
                            emoji = if (used) E3.CheckMark else E3.Key,
                            trailing = {
                                if (!used) SmallButton(t("إلغاء", "Revoke")) {
                                    s.change(tRevoke, id) { r, at -> s.backend.call("DELETE", "/admin/invites/$id", null, r, at); null }
                                } else Pill(if (inv.optBoolean("revoked")) t("ملغاة", "revoked") else t("مستخدمة", "used"), statusColor("ended"))
                            },
                        )
                    }
                }
            }
        }
        item { SectionTitle(t("منح الصلاحيات المؤقتة", "Temporary staff grants"), E3.Hourglass) }
        item {
            LoadView(grantsL) { j ->
                val list = j.optJSONArray("grants").objects()
                val tRevoke = t("سحب منحة صلاحية", "Revoke staff grant")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list.isEmpty()) Note(t("لا توجد منح إضافية مؤقتة حاليًا.", "No temporary staff grants right now."))
                    list.forEach { g ->
                        val id = g.optString("id")
                        val perms = g.optJSONArray("perms").strings().joinToString(", ")
                        GlassListRow(
                            title = g.optString("memberId") + " · " + perms.ifEmpty { "—" },
                            subtitle = t("تنتهي ", "expires ") + fmtTime(g.optLong("exp")),
                            emoji = E3.Key,
                            trailing = {
                                if (!g.optBoolean("revoked")) SmallButton("✕") {
                                    s.change(tRevoke, id) { r, at -> s.backend.call("DELETE", "/admin/staff-grants/$id", null, r, at); null }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateInvitePanel(onCode: (String) -> Unit) {
    val s = LocalState.current
    var name by remember { mutableStateOf("") }
    var roleIdx by remember { mutableIntStateOf(0) }
    var hours by remember { mutableStateOf("24") }
    val title = t("إنشاء دعوة عضو جديد", "Create new member invite")
    Panel(title, E3.Pencil) {
        GlassField(name, { name = it.take(60) }, t("اسم العضو", "Member name"))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RBAC_ROLES.forEachIndexed { idx, (_, labels) ->
                GlassChip(roleIdx == idx, { roleIdx = idx }, t(labels.first, labels.second))
            }
        }
        GlassField(hours, { hours = it.filter(Char::isDigit).take(3) }, t("صلاحية الدعوة (ساعات)", "Invite valid for (hours)"), number = true)
        SmallButton(t("إنشاء الدعوة", "Create invite"), prominent = true, enabled = name.trim().length >= 2) {
            val role = RBAC_ROLES[roleIdx].first
            val ttl = (hours.toIntOrNull() ?: 24).coerceIn(1, 168)
            s.change(title, "${name.trim()} · $role (${ttl}h)") { r, at ->
                val res = s.backend.call("POST", "/admin/invites", JSONObject().put("name", name.trim()).put("role", role).put("ttlHours", ttl), r, at)
                val code = res.optString("code")
                if (code.isNotEmpty()) onCode(code)
                name = ""
                t2(s, "تم إنشاء الدعوة ✓", "Invite created ✓")
            }
        }
    }
}

// ------------------------------------------------------------------ #202 Two-person approvals (V2-1)
@Composable
fun ApprovalsTool() {
    val s = LocalState.current
    var filter by remember { mutableIntStateOf(0) }
    val load = rememberLoad { s.backend.call("GET", "/admin/approvals") }
    ScreenList {
        item {
            Note(t(
                "مبدأ الشخصين: أي إجراء حساس (تعديل سعر، إيقاف ميزة عامة، استرجاع كبير) يتطلب موافقة المالك أو المدير العام من جهاز آخر.",
                "Two-person rule: sensitive actions (price change, global kill switch, large refund) require Owner or GM approval from a second device.",
            ))
        }
        item { GlassSegmented(listOf(t("بانتظار الموافقة", "Pending"), t("الكل", "All")), filter, { filter = it }, Modifier.fillMaxWidth()) }
        item {
            LoadView(load) { j ->
                val all = j.optJSONArray("approvals").objects()
                val list = if (filter == 0) all.filter { it.optString("status") == "pending" } else all
                val tApprove = t("اعتماد الإجراء", "Approve action")
                val tReject = t("رفض الإجراء", "Reject action")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (list.isEmpty()) Panel(t("لا توجد موافقات معلّقة", "No pending approvals"), E3.CheckMark) {
                        Note(t("كل الإجراءات الحساسة مُعالجة.", "All sensitive actions are resolved."))
                    }
                    list.forEach { ap ->
                        val id = ap.optString("id")
                        val st = ap.optString("status")
                        Panel(
                            title = ap.optString("action").ifEmpty { id },
                            emoji = if (st == "pending") E3.Key else if (st == "approved") E3.CheckMark else E3.CrossMark,
                            trailing = { Pill(st, statusColor(if (st == "pending") "pending" else if (st == "approved") "ok" else "rejected")) },
                        ) {
                            KeyValue(t("مقدّم الطلب", "Requested by"), ap.optString("requestedBy"))
                            KeyValue(t("السبب", "Reason"), ap.str("reason").ifEmpty { "—" })
                            KeyValue(t("ينتهي", "Expires"), fmtTime(ap.optLong("expiresAt")))
                            ap.optJSONObject("payload")?.let { pl ->
                                Text(pl.toString(2).take(400), style = Glass.type.caption, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 4.dp))
                            }
                            if (st == "pending") {
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SmallButton(t("اعتماد بالبصمة", "Approve"), prominent = true) {
                                        s.change(tApprove, id) { r, at -> s.backend.call("POST", "/admin/approvals/$id/approve", JSONObject(), r, at); null }
                                    }
                                    SmallButton(t("رفض", "Reject")) {
                                        s.change(tReject, id) { r, at -> s.backend.call("POST", "/admin/approvals/$id/reject", JSONObject(), r, at); null }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #203 Daily Content & Quote of the Day (v1.1.1)
@Composable
fun DailyContentTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/content/quote") }
    ScreenList {
        item {
            Note(t(
                "إدارة اقتباس اليوم والمحتوى اليومي المتزامن مع تطبيق سطور v1.1.1 (يعمل محليًا كاحتياطي عند انقطاع الشبكة).",
                "Manage Quote of the Day & daily content synced to Sutoor v1.1.1 (falls back to built-in quotes when offline).",
            ))
        }
        item {
            LoadView(load) { j ->
                val c = j.optJSONObject("content") ?: JSONObject()
                var textAr by remember(c.toString()) { mutableStateOf(c.str("textAr")) }
                var textEn by remember(c.toString()) { mutableStateOf(c.str("textEn")) }
                var author by remember(c.toString()) { mutableStateOf(c.str("author")) }
                var book by remember(c.toString()) { mutableStateOf(c.str("book")) }
                val tSave = t("تحديث اقتباس اليوم", "Update quote of the day")
                Panel(t("اقتباس اليوم", "Quote of the day"), E3.Scroll) {
                    GlassField(textAr, { textAr = it.take(400) }, t("النص بالعربية", "Quote (Arabic)"), singleLine = false, minHeight = 70)
                    GlassField(textEn, { textEn = it.take(400) }, t("النص بالإنجليزية", "Quote (English)"), singleLine = false, minHeight = 70)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassField(author, { author = it.take(80) }, t("المؤلف", "Author"), Modifier.weight(1f))
                        GlassField(book, { book = it.take(80) }, t("الكتاب", "Book"), Modifier.weight(1f))
                    }
                    SmallButton(t("حفظ ونشر", "Save & publish"), prominent = true, enabled = textAr.isNotBlank() || textEn.isNotBlank()) {
                        val content = JSONObject().put("textAr", textAr.trim()).put("textEn", textEn.trim()).put("author", author.trim()).put("book", book.trim()).put("updatedAt", System.currentTimeMillis())
                        s.change(tSave, author.trim().ifEmpty { "quote" }) { r, at ->
                            s.backend.call("PUT", "/admin/content/quote", JSONObject().put("content", content), r, at); null
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #204 v2.0 Illustrated Showcase Publisher
@Composable
fun ShowcaseTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/v2/overview") }
    ScreenList {
        item {
            Note(t(
                "تحكّم بشاشة البداية وجولة الجديد المصوّرة في سطور v2.0 Ultra. رفع رقم النسخة يعيد عرض الجولة تلقائياً للمستخدمين.",
                "Control Sutoor v2.0 Ultra's animated What's New showcase. Bumping the showcase version re-displays it to readers.",
            ))
        }
        item {
            LoadView(load) { j ->
                val pol = j.optJSONObject("policy") ?: JSONObject()
                var headline by remember(pol.toString()) { mutableStateOf(pol.str("showcaseHeadlineAr").ifEmpty { "سطور v2.0 Ultra — 38+ صيغة و20 ميزة عبقرية" }) }
                var ver by remember(pol.toString()) { mutableStateOf(pol.optInt("showcaseVersion", 200).toString()) }
                val tSave = t("تحديث جولة الجديد v2.0", "Update v2.0 showcase")
                Panel(t("إعدادات شاشة البداية المصوّرة", "Illustrated showcase settings"), E3.Sparkles) {
                    GlassField(headline, { headline = it.take(180) }, t("العنوان الرئيسي بالعربية", "Main headline (Arabic)"), singleLine = false)
                    GlassField(ver, { ver = it.filter(Char::isDigit).take(4) }, t("رقم نسخة العرض (مثلاً 200)", "Showcase version (e.g. 200)"), number = true)
                    SmallButton(t("نشر التحديث فوراً ✨", "Publish showcase ✨"), prominent = true) {
                        val next = JSONObject(pol.toString()).put("showcaseHeadlineAr", headline.trim()).put("showcaseVersion", ver.toIntOrNull() ?: 200)
                        s.change(tSave, "v${ver.ifEmpty { "200" }}") { r, at ->
                            s.backend.call("PUT", "/admin/v2/policy", JSONObject().put("policy", next), r, at); null
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #205 Security Fortress Policy Monitor
@Composable
fun SecurityFortressTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/v2/overview") }
    ScreenList {
        item {
            Note(t(
                "حصن أمان سطور v2.0: تحكّم بسياسة التشفير التام AES-256-GCM ودرع منع تصوير الشاشة ومراقبة سلامة التطبيق.",
                "Sutoor v2.0 Security Fortress: control AES-256-GCM E2E enforcement, screen-capture shield, and anti-tamper policy.",
            ))
        }
        item {
            LoadView(load) { j ->
                val pol = j.optJSONObject("policy") ?: JSONObject()
                var enforceE2e by remember(pol.toString()) { mutableStateOf(pol.optBoolean("enforceE2e", true)) }
                var screenShield by remember(pol.toString()) { mutableStateOf(pol.optBoolean("forceScreenShield", false)) }
                val tSave = t("تحديث سياسة الأمان", "Update security policy")
                Panel(t("السياسة الأمنية الشاملة", "Global security policy"), E3.Locked) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("فرض التشفير التام AES-256-GCM للرسائل", "Enforce AES-256-GCM E2E for all messages"), style = Glass.type.callout, modifier = Modifier.weight(1f))
                        GlassToggle(enforceE2e, { enforceE2e = it })
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("فرض درع منع التصوير FLAG_SECURE", "Force FLAG_SECURE screenshot shield"), style = Glass.type.callout, modifier = Modifier.weight(1f))
                        GlassToggle(screenShield, { screenShield = it })
                    }
                    KeyValue(t("توقيع الطلبات", "Request signing"), "Ed25519 + SHA-256 Chain ✓")
                    KeyValue(t("الرسائل المشفّرة", "Encrypted messages"), j.optInt("encryptedMessagesCount").toString())
                    SmallButton(t("حفظ سياسة الحصن 🛡️", "Save fortress policy 🛡️"), prominent = true) {
                        val next = JSONObject(pol.toString()).put("enforceE2e", enforceE2e).put("forceScreenShield", screenShield)
                        s.change(tSave, "e2e=$enforceE2e shield=$screenShield") { r, at ->
                            s.backend.call("PUT", "/admin/v2/policy", JSONObject().put("policy", next), r, at); null
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #206 Google Accounts & E2E Messenger Relay
@Composable
fun MessengerRelayTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/v2/overview") }
    var toEmail by remember { mutableStateOf("") }
    var msgText by remember { mutableStateOf("") }
    val tSend = t("إرسال رسالة رسمية لمستخدم Google", "Send official message to Google user")
    ScreenList {
        item {
            Note(t(
                "مراقبة حسابات Google المسجلة في سطور v2.0 ورسائل AES-256-GCM المشفّرة (لا يمكن للخادم قراءة محتوى المستخدمين أبداً).",
                "Monitor Sutoor v2.0 Google accounts & E2E relay (server never sees plaintext user messages).",
            ))
        }
        item {
            LoadView(load) { j ->
                val users = j.optJSONArray("googleUsers").objects()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Panel(t("ملخص شبكة جوجل المشفّرة", "Google E2E network summary"), E3.Cloud) {
                        KeyValue(t("حسابات Google المتصلة", "Connected Google accounts"), j.optInt("googleUsersCount").toString())
                        KeyValue(t("الرسائل المشفّرة المنقولة", "Encrypted messages relayed"), j.optInt("encryptedMessagesCount").toString())
                        users.take(10).forEach { u ->
                            GlassListRow(u.str("displayName").ifEmpty { u.str("email") }, subtitle = u.str("email") + " · v" + u.optInt("vc", 200), emoji = E3.Cloud)
                        }
                    }
                    Panel(t("إرسال إشعار رسمي لحساب Google", "Send official dispatch to Google user"), E3.InboxTray) {
                        GlassField(toEmail, { toEmail = it.trim() }, t("بريد Google للمستلم", "Recipient Google email"))
                        GlassField(msgText, { msgText = it.take(400) }, t("نص الرسالة الرسمية", "Official message text"), singleLine = false, minHeight = 70)
                        SmallButton(t("إرسال فوري 🔐", "Send now 🔐"), prominent = true, enabled = toEmail.contains('@') && msgText.isNotBlank()) {
                            val payload = "STV2:OFFICIAL:${msgText.trim()}"
                            s.change(tSend, toEmail) { r, at ->
                                s.backend.call("POST", "/admin/v2/message", JSONObject().put("to", toEmail).put("ciphertext", payload), r, at)
                                msgText = ""
                                t2(s, "تم الإرسال بنجاح ✓", "Dispatched ✓")
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #207 Celebrations & Literary Milestones Studio
@Composable
fun CelebrationsStudioTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/v2/overview") }
    ScreenList {
        item {
            Note(t(
                "استوديو الاحتفالات: ادفع رسالة احتفالية أو تحدّي قراءة موسمي ليظهر مع المؤثرات البصرية في سطور v2.0.",
                "Celebrations Studio: push a live celebration banner or seasonal reading milestone directly to Sutoor v2.0.",
            ))
        }
        item {
            LoadView(load) { j ->
                val pol = j.optJSONObject("policy") ?: JSONObject()
                var banner by remember(pol.toString()) { mutableStateOf(pol.str("celebrationBannerAr").ifEmpty { "🎉 احتفل بكل كتاب تُنهيه مع حديقة القراءة وكبسولة الزمن!" }) }
                val tSave = t("نشر احتفال حي لسطور", "Publish live celebration")
                Panel(t("شريط الاحتفالات والمناسبات", "Live celebration campaign"), E3.PartyPopper) {
                    GlassField(banner, { banner = it.take(240) }, t("رسالة الاحتفال / التحدي", "Celebration / milestone message"), singleLine = false, minHeight = 72)
                    SmallButton(t("نشر الاحتفال", "Publish celebration"), prominent = true, enabled = banner.isNotBlank()) {
                        val next = JSONObject(pol.toString()).put("celebrationBannerAr", banner.trim())
                        s.change(tSave, banner.take(40)) { r, at ->
                            s.backend.call("PUT", "/admin/v2/policy", JSONObject().put("policy", next), r, at); null
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #208 Community & Automated Moderation Queue
@Composable
fun CommunityModerationTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/community/overview") }
    val tMod = t("إجراء رقابة فوري", "Moderation action")
    ScreenList {
        item {
            Note(t(
                "لوحة الرقابة التلقائية: تعرض المخالفات المرصودة تلقائياً من نموذج فحص الصور والفيديوهات والنصوص على أجهزة المستخدمين، مع صلاحية الحظر أو الكتم أو رفع الحظر فوراً.",
                "Automated Safety Moderation: displays strikes detected on-device for explicit media or abusive text, with instant ban, mute, or unban controls.",
            ))
        }
        item {
            LoadView(load) { j ->
                val members = j.optJSONArray("members").objects()
                val reports = j.optJSONArray("reports").objects()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Panel(t("ملخص مجتمع سطور", "Sutoor Community summary"), E3.Cloud) {
                        KeyValue(t("الأعضاء المسجلون (STR-ID)", "Registered readers (STR-ID)"), j.optInt("membersCount").toString())
                        KeyValue(t("مخالفات مفتوحة للمراجعة", "Open moderation reports"), j.optInt("openReportsCount").toString())
                        KeyValue(t("الكتب المتبادلة عبر السيرفر", "Books shared via server"), j.optInt("sharedBooksCount").toString())
                    }
                    SectionTitle(t("سجل المخالفات التلقائية", "Automated safety strikes"), E3.Warning)
                    if (reports.isEmpty()) {
                        Panel(t("لا توجد مخالفات مفتوحة", "No open violations"), E3.CheckMark) {
                            Note(t("جميع الوسائط والنصوص سليمة.", "All media and text pass safety checks."))
                        }
                    }
                    reports.forEach { rep ->
                        val rid = rep.optString("id")
                        val uid = rep.optString("userId")
                        val st = rep.optString("status", "open")
                        Panel(
                            title = "$uid · ${rep.optString("category")}",
                            emoji = if (st == "open") E3.Warning else E3.CheckMark,
                            trailing = { Pill(st, statusColor(if (st == "open") "block" else "ok")) },
                        ) {
                            KeyValue(t("السبب", "Reason"), rep.str("reason"))
                            KeyValue(t("عدد المخالفات", "Strike count"), rep.optInt("strikeCount", 1).toString())
                            if (rep.str("dHash").isNotBlank()) KeyValue("dHash", rep.str("dHash"))
                            if (st == "open") {
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SmallButton(t("حظر دائم", "Ban"), prominent = true) {
                                        s.change(tMod, "ban $uid") { r, at ->
                                            s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("reportId", rid).put("op", "ban"), r, at); null
                                        }
                                    }
                                    SmallButton(t("كتم 24 ساعة", "Mute 24h")) {
                                        s.change(tMod, "mute $uid") { r, at ->
                                            s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("reportId", rid).put("op", "mute"), r, at); null
                                        }
                                    }
                                    SmallButton(t("رفع الحظر", "Unban")) {
                                        s.change(tMod, "unban $uid") { r, at ->
                                            s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("reportId", rid).put("op", "unban"), r, at); null
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (members.isNotEmpty()) {
                        SectionTitle(t("أعضاء المجتمع", "Community members"), E3.Crown)
                        members.take(15).forEach { m ->
                            val uid = m.optString("userId")
                            val banned = m.optBoolean("banned")
                            GlassListRow(
                                title = m.str("displayName").ifEmpty { uid } + " ($uid)",
                                subtitle = m.str("email") + if (banned) t(" · محظور", " · banned") else t(" · نشط", " · active"),
                                emoji = if (banned) E3.CrossMark else E3.CheckMark,
                                trailing = {
                                    SmallButton(if (banned) t("فك الحظر", "Unban") else t("حظر", "Ban")) {
                                        val op = if (banned) "unban" else "ban"
                                        s.change(tMod, "$op $uid") { r, at ->
                                            s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("op", op), r, at); null
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #209 Smart Notifications Dispatcher
@Composable
fun SmartNotificationsTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/community/overview") }
    var target by remember { mutableStateOf("all") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val tSend = t("إرسال إشعار ذكي", "Send smart notification")
    ScreenList {
        item {
            Note(t(
                "أرسل إشعاراً ذكياً فورياً لجميع مستخدمي سطور أو لمستخدم محدد عبر معرّفه (STR-XXXXXX).",
                "Send an instant smart notification to all Sutoor readers or a specific user by STR-ID.",
            ))
        }
        item {
            Panel(t("إنشاء إشعار جديد", "Compose notification"), E3.Bell) {
                GlassField(target, { target = it.trim().take(64) }, t("المستهدف (all للجميع أو STR-100201)", "Target (all or STR-100201)"))
                GlassField(title, { title = it.take(100) }, t("عنوان الإشعار", "Notification title"))
                GlassField(body, { body = it.take(280) }, t("محتوى الإشعار", "Notification message"), singleLine = false, minHeight = 72)
                SmallButton(t("إرسال الإشعار الآن", "Dispatch notification"), prominent = true, enabled = title.isNotBlank() && body.isNotBlank()) {
                    s.change(tSend, "$target: ${title.take(30)}") { r, at ->
                        s.backend.call("POST", "/admin/community/notify", JSONObject().put("target", target.ifEmpty { "all" }).put("title", title.trim()).put("body", body.trim()), r, at)
                        title = ""; body = ""
                        t2(s, "تم إرسال الإشعار بنجاح ✓", "Notification sent ✓")
                    }
                }
            }
        }
        item {
            LoadView(load) { j ->
                val notifs = j.optJSONArray("notifications").objects()
                if (notifs.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(t("آخر الإشعارات المرسلة", "Recent dispatched notifications"), E3.InboxTray)
                        notifs.forEach { n ->
                            GlassListRow(n.str("title"), subtitle = "${n.str("target")} · ${n.str("body")}", emoji = E3.Bell)
                        }
                    }
                }
            }
        }
    }
}
