package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Emoji3D
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassCard
import app.sutoor.admin.ui.glass.GlassChip
import app.sutoor.admin.ui.glass.GlassListRow
import app.sutoor.admin.ui.glass.GlassSegmented
import app.sutoor.admin.ui.glass.GlassSheet
import org.json.JSONArray
import org.json.JSONObject

/** In-app messages: targeted by version, tier, language and country; scheduled; preview; delivery/read counts. */
@Composable
fun BroadcastsScreen() {
    val s = LocalState.current
    val l = rememberLoad { s.backend.call("GET", "/admin/broadcasts") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    var pushTarget by remember { mutableStateOf("all") }
    var pushTitle by remember { mutableStateOf("") }
    var pushBody by remember { mutableStateOf("") }
    val tPush = t("إرسال إشعار مباشر لمستخدمي سطور", "Send live push notification")
    ScreenList {
        item {
            Panel(t("إرسال إشعار فوري لمستخدمي سطور", "Send instant live notification"), E3.Bell) {
                Text(t("يصل فوراً إلى مركز الإشعارات في مجتمع سطور (للجميع بـ all أو لمعرّف قارئ محدد STR-XXXXXX).", "Arrives immediately in Sutoor's notification center ('all' or a specific STR-XXXXXX ID)."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                GlassField(pushTarget, { pushTarget = it.trim().take(48) }, t("المستهدف (all للجميع أو STR-XXXXXX)", "Target ('all' or STR-XXXXXX)"))
                GlassField(pushTitle, { pushTitle = it.take(120) }, t("عنوان الإشعار", "Notification title"))
                GlassField(pushBody, { pushBody = it.take(320) }, t("نص الإشعار", "Notification body"), singleLine = false, minHeight = 64)
                SmallButton(t("إرسال الإشعار الآن", "Push live now"), prominent = true, enabled = pushTitle.isNotBlank() && pushBody.isNotBlank()) {
                    val tg = pushTarget.ifBlank { "all" }; val ti = pushTitle.trim(); val bd = pushBody.trim()
                    s.change(tPush, "$tg · $ti") { r, at ->
                        s.backend.call("POST", "/admin/community/notify", JSONObject().put("target", tg).put("title", ti).put("body", bd), r, at)
                        pushTitle = ""; pushBody = ""
                        t2(s, "تم إرسال الإشعار المباشر ✓", "Notification pushed live ✓")
                    }
                }
            }
        }
        item { SectionTitle(t("لافتات البث داخل تطبيق سطور", "In-app broadcast banners"), E3.SpeechBalloon) }
        item {
            LoadView(l) { j ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    j.optJSONArray("broadcasts").objects().forEach { b ->
                        val st = b.optJSONObject("stats") ?: JSONObject()
                        GlassListRow(
                            title = if (LocalAr.current) b.str("titleAr").ifEmpty { b.str("titleEn") } else b.str("titleEn").ifEmpty { b.str("titleAr") },
                            subtitle = t("وصل ", "delivered ") + st.optInt("delivered") + " · " + t("شوهد ", "seen ") + st.optInt("seen") + " · " + t("نقر ", "clicked ") + st.optInt("clicked"),
                            emoji = when (b.optString("style")) { "card" -> E3.Memo; "dialog" -> E3.SpeechBalloon; else -> E3.Bell },
                            onClick = { edit = JSONObject(b.toString()) },
                            trailing = { Pill(b.optString("status"), statusColor(b.optString("status"))) },
                        )
                    }
                    SmallButton(t("+ رسالة جديدة", "+ New message"), prominent = true) {
                        edit = JSONObject().put("id", "b-" + (System.currentTimeMillis() % 1_000_000)).put("status", "draft").put("style", "banner").put("target", JSONObject())
                    }
                }
            }
        }
    }
    edit?.let { BroadcastEditor(it) { edit = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BroadcastEditor(b: JSONObject, onClose: () -> Unit) {
    val s = LocalState.current
    val styles = listOf("banner", "card", "dialog")
    val statuses = listOf("draft", "scheduled", "live", "ended")
    val tg = b.optJSONObject("target") ?: JSONObject()
    var id by remember { mutableStateOf(b.optString("id")) }
    var style by remember { mutableStateOf(b.optString("style", "banner")) }
    var status by remember { mutableStateOf(b.optString("status", "draft")) }
    var tAr by remember { mutableStateOf(b.str("titleAr")) }
    var tEn by remember { mutableStateOf(b.str("titleEn")) }
    var bAr by remember { mutableStateOf(b.str("bodyAr")) }
    var bEn by remember { mutableStateOf(b.str("bodyEn")) }
    var cta by remember { mutableStateOf(b.str("ctaLabel")) }
    var ctaUrl by remember { mutableStateOf(b.str("ctaUrl")) }
    var langs by remember { mutableStateOf(tg.optJSONArray("langs").strings().toSet()) }
    var tiers by remember { mutableStateOf(tg.optJSONArray("tiers").strings().toSet()) }
    var countries by remember { mutableStateOf(tg.optJSONArray("countries").strings().joinToString(",")) }
    var minVc by remember { mutableStateOf(tg.str("minVc")) }
    var maxVc by remember { mutableStateOf(tg.str("maxVc")) }
    var endDays by remember { mutableStateOf(b.longOrNull("endAt")?.let { ((it - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0).toString() } ?: "") }
    val tSave = t("حفظ الرسالة", "Save message")
    val tDel = t("حذف الرسالة", "Delete message")
    val liveWarn = t("الحالة «مباشر» تعني أنها ستظهر للمستخدمين الحقيقيين فورًا.", "Status \"live\" shows it to real users right away.")
    GlassSheet(onDismiss = onClose, skipPartiallyExpanded = true) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text(t("رسالة داخل التطبيق", "In-app message"), style = Glass.type.title2)
            GlassField(id, { id = it.filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' }.take(48) }, "id")
            Text(t("الشكل", "Style"), style = Glass.type.caption, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            GlassSegmented(listOf(t("شريط", "Banner"), t("بطاقة", "Card"), t("نافذة", "Dialog")), styles.indexOf(style).coerceAtLeast(0), { style = styles[it] })
            Text(t("الحالة", "Status"), style = Glass.type.caption, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            GlassSegmented(listOf(t("مسودة", "Draft"), t("مجدولة", "Scheduled"), t("مباشر", "Live"), t("منتهية", "Ended")), statuses.indexOf(status).coerceAtLeast(0), { status = statuses[it] })
            GlassField(tAr, { tAr = it }, t("العنوان بالعربية", "Title (Arabic)"))
            GlassField(bAr, { bAr = it }, t("النص بالعربية", "Body (Arabic)"), singleLine = false, minHeight = 64)
            GlassField(tEn, { tEn = it }, t("العنوان بالإنجليزية", "Title (English)"))
            GlassField(bEn, { bEn = it }, t("النص بالإنجليزية", "Body (English)"), singleLine = false, minHeight = 64)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(cta, { cta = it }, t("زر (اختياري)", "Button (optional)"), Modifier.weight(1f))
                GlassField(ctaUrl, { ctaUrl = it }, t("رابط الزر", "Button link"), Modifier.weight(1f))
            }
            SectionTitle(t("الاستهداف", "Targeting"), E3.Bullseye)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (lg in listOf("ar", "en")) GlassChip(lg in langs, { langs = if (lg in langs) langs - lg else langs + lg }, if (lg == "ar") "العربية" else "English")
                for (tr in listOf("free", "plus")) GlassChip(tr in tiers, { tiers = if (tr in tiers) tiers - tr else tiers + tr }, if (tr == "free") t("مجاني", "Free") else t("بلس", "Plus"))
            }
            Text(t("بدون اختيار = الكل", "None selected = everyone"), style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(top = 4.dp))
            GlassField(countries, { countries = it.uppercase() }, t("الدول (EG,SA… فارغ = الكل)", "Countries (EG,SA… empty = all)"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(minVc, { minVc = it.filter(Char::isDigit) }, t("من إصدار", "From vc"), Modifier.weight(1f), number = true)
                GlassField(maxVc, { maxVc = it.filter(Char::isDigit) }, t("إلى إصدار", "To vc"), Modifier.weight(1f), number = true)
                GlassField(endDays, { endDays = it.filter(Char::isDigit) }, t("تنتهي بعد (يوم)", "Ends in (days)"), Modifier.weight(1f), number = true)
            }
            SectionTitle(t("معاينة", "Preview"), E3.Eye)
            GlassCard(Modifier.fillMaxWidth(), tint = if (style == "banner") Glass.colors.accent.copy(alpha = 0.25f) else null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Emoji3D(if (style == "dialog") E3.SpeechBalloon else E3.Bell, 26.dp); Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (LocalAr.current) tAr.ifEmpty { tEn } else tEn.ifEmpty { tAr }, style = Glass.type.headline)
                        Text(if (LocalAr.current) bAr.ifEmpty { bEn } else bEn.ifEmpty { bAr }, style = Glass.type.footnote, color = Glass.colors.textSecondary)
                    }
                }
                if (cta.isNotBlank()) { Spacer(Modifier.height(6.dp)); SmallButton(cta, prominent = true) {} }
            }
            if (status == "live") Text(liveWarn, style = Glass.type.caption, color = Glass.colors.accent2, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                SmallButton(t("حفظ", "Save"), prominent = true, enabled = id.isNotBlank() && (tAr.isNotBlank() || tEn.isNotBlank())) {
                    val target = JSONObject().put("langs", JSONArray(langs.toList())).put("tiers", JSONArray(tiers.toList()))
                        .put("countries", JSONArray(countries.split(',').map { it.trim() }.filter { it.length == 2 }))
                        .put("minVc", minVc.toIntOrNull() ?: JSONObject.NULL).put("maxVc", maxVc.toIntOrNull() ?: JSONObject.NULL)
                    val nb = JSONObject().put("status", status).put("style", style).put("titleAr", tAr).put("titleEn", tEn).put("bodyAr", bAr).put("bodyEn", bEn)
                        .put("ctaLabel", cta.ifBlank { null } ?: JSONObject.NULL).put("ctaUrl", ctaUrl.ifBlank { null } ?: JSONObject.NULL)
                        .put("startAt", b.opt("startAt") ?: JSONObject.NULL)
                        .put("endAt", endDays.toLongOrNull()?.let { System.currentTimeMillis() + it * 86_400_000L } ?: JSONObject.NULL).put("target", target)
                    s.change(tSave, "$id · $status", run = { r, at -> s.backend.call("PUT", "/admin/broadcasts/$id", JSONObject().put("broadcast", nb), r, at); onClose(); null })
                }
                SmallButton(t("حذف", "Delete")) { s.change(tDel, id) { r, at -> s.backend.call("DELETE", "/admin/broadcasts/$id", null, r, at); onClose(); null } }
                SmallButton(t("إغلاق", "Close")) { onClose() }
            }
        }
    }
}
