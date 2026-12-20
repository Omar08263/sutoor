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
