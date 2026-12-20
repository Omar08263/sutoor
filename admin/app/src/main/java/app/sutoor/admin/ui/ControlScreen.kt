package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassListRow
import app.sutoor.admin.ui.glass.GlassSegmented
import app.sutoor.admin.ui.glass.GlassSheet
import app.sutoor.admin.ui.glass.GlassSlider
import app.sutoor.admin.ui.glass.GlassToggle
import org.json.JSONObject

internal val FLAG_NAMES = listOf(
    "ai" to ("حزمة الذكاء الاصطناعي" to "AI pack"),
    "sync" to ("المزامنة السحابية" to "Cloud sync"),
    "ocr" to ("التعرّف الضوئي OCR" to "OCR"),
    "ttsVoices" to ("أصوات القراءة المتقدمة" to "Advanced TTS voices"),
    "dictionary" to ("القاموس والترجمة" to "Dictionary & translate"),
    "converters" to ("المحوّلات (MOBI/DOCX…)" to "Converters (MOBI/DOCX…)"),
    "allFormats" to ("محرك الـ 38+ صيغة الكوني" to "Universal 38+ formats engine"),
    "bionic" to ("القراءة البيونية السريعة" to "Bionic fast-anchor reading"),
    "rsvp" to ("مسرح القراءة السريعة RSVP" to "RSVP speed theater"),
    "srs" to ("بطاقات الاستذكار SM-2" to "SM-2 SRS flashcards"),
    "timeCapsule" to ("كبسولة الزمن للكتاب" to "Book time capsule"),
    "citations" to ("مولّد الاستشهاد الأكاديمي" to "Academic citation generator"),
    "ambientMixer" to ("مازج الأصوات المحيطية" to "Ambient sound mixer"),
    "googleSync" to ("تسجيل الدخول ومزامنة Google" to "Google sign-in & cloud sync"),
    "messenger" to ("التراسل المشفّر AES-256-GCM" to "E2E encrypted messenger"),
    "securityShield" to ("الدرع الأمني وفحص التلاعب" to "Security shield & anti-tamper"),
    "celebrations" to ("الاحتفالات وحديقة القراءة" to "Celebrations & reading garden"),
    "broadcasts" to ("الرسائل داخل التطبيق" to "In-app messages"),
    "metrics" to ("قياسات الصحة المجهولة" to "Anonymous health metrics"),
)

/** Global stop & kill switches, maintenance mode, and version rules. */
@Composable
fun ControlScreen() {
    val s = LocalState.current
    val cfgL = rememberLoad { s.backend.call("GET", "/admin/config") }
    val rulesL = rememberLoad { s.backend.call("GET", "/admin/versions") }
    var editRule by remember { mutableStateOf<JSONObject?>(null) }
    ScreenList {
        item {
            LoadView(cfgL) { j ->
                val cfg = j.getJSONObject("config")
                ConfigPanels(cfg)
            }
        }
        item { SectionTitle(t("قواعد الإصدارات", "Version rules"), E3.Rocket) }
        item {
            LoadView(rulesL) { j ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    j.optJSONArray("rules").objects().forEach { r ->
                        GlassListRow(
                            title = "${r.optString("id")} · v${r.str("minVc").ifEmpty { "1" }}–${r.str("maxVc").ifEmpty { "∞" }}",
                            subtitle = (if (LocalAr.current) r.str("messageAr") else r.str("messageEn")).ifEmpty { r.str("messageAr") } + " · ${r.optInt("rolloutPct", 100)}%",
                            emoji = when (r.optString("action")) { "block" -> E3.CrossMark; "force" -> E3.Warning; "warn" -> E3.Bell; else -> E3.CheckMark },
                            onClick = { editRule = JSONObject(r.toString()) },
                            trailing = { Pill(r.optString("action") + if (r.optBoolean("enabled", true)) "" else " · off", statusColor(r.optString("action"))) },
                        )
                    }
                    SmallButton(t("+ قاعدة جديدة", "+ New rule"), prominent = true) {
                        editRule = JSONObject().put("id", "rule-" + (System.currentTimeMillis() % 100000)).put("action", "warn").put("minVc", 1).put("rolloutPct", 100).put("enabled", true)
                    }
                }
            }
        }
    }
    editRule?.let { RuleEditor(it, onClose = { editRule = null }) }
}

@Composable
private fun ConfigPanels(cfg: JSONObject) {
    val s = LocalState.current
    val m = cfg.getJSONObject("maintenance")
    var mOn by remember(cfg.toString()) { mutableStateOf(m.optBoolean("on")) }
    var mAr by remember(cfg.toString()) { mutableStateOf(m.str("messageAr")) }
    var mEn by remember(cfg.toString()) { mutableStateOf(m.str("messageEn")) }
    val flags = cfg.getJSONObject("flags")
    var minVc by remember(cfg.toString()) { mutableStateOf(cfg.optInt("minSupportedVc", 1).toString()) }
    var latestVc by remember(cfg.toString()) { mutableStateOf(cfg.optInt("latestVc", 1).toString()) }
    val tMaint = t("تغيير وضع الصيانة", "Change maintenance mode")
    val tEmergency = t("وضع الطوارئ الآمن", "Emergency safe mode")
    val tFlag = t("تغيير مفتاح إيقاف", "Change kill switch")
    val tVer = t("تغيير حدود الإصدارات", "Change version limits")
    val sumMaint = t("أثناء الصيانة تبقى القراءة تعمل دون اتصال، وتتوقف المزايا المتصلة فقط.", "During maintenance reading keeps working offline; only online features pause.")
    val allOnlineOff = mOn && !flags.optBoolean("ai", true) && !flags.optBoolean("sync", true) && !flags.optBoolean("broadcasts", true)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(t("وضع الطوارئ الآمن", "Emergency safe mode"), E3.Warning, trailing = { Pill(if (allOnlineOff) t("مُفعّل", "ACTIVE") else t("عادي", "normal"), statusColor(if (allOnlineOff) "block" else "ok")) }) {
            Text(t("زر واحد يوقف كل المزايا المتصلة (AI، المزامنة، الرسائل) ويفعّل الصيانة، بينما تبقى القراءة المحلية تعمل 100%.", "One tap pauses all online features (AI, sync, broadcasts) and enables maintenance while local reading keeps working 100%."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(if (allOnlineOff) t("إلغاء وضع الطوارئ", "Exit emergency mode") else t("تفعيل وضع الطوارئ", "Activate safe mode"), prominent = !allOnlineOff) {
                    val enableSafe = !allOnlineOff
                    val next = JSONObject(cfg.toString())
                    val nextM = JSONObject(m.toString()).put("on", enableSafe)
                    if (enableSafe && nextM.optString("messageAr").isBlank()) {
                        nextM.put("messageAr", "التطبيق في وضع الطوارئ الآمن — قراءتك وكتبك تعمل بلا إنترنت كالمعتاد.")
                        nextM.put("messageEn", "Emergency safe mode — your books and offline reading keep working normally.")
                    }
                    next.put("maintenance", nextM)
                    val nf = next.getJSONObject("flags")
                    listOf("ai", "sync", "broadcasts", "metrics").forEach { nf.put(it, !enableSafe) }
                    s.change(tEmergency, if (enableSafe) "SAFE MODE ON" else "SAFE MODE OFF") { reason, at ->
                        s.backend.call("PUT", "/admin/config", JSONObject().put("config", next), reason, at); null
                    }
                }
            }
        }
        Panel(t("وضع الصيانة", "Maintenance mode"), E3.Gear, trailing = { GlassToggle(mOn, { mOn = it }) }) {
            Text(sumMaint, style = Glass.type.footnote, color = Glass.colors.textSecondary)
            GlassField(mAr, { mAr = it }, t("الرسالة بالعربية", "Message (Arabic)"), singleLine = false)
            GlassField(mEn, { mEn = it }, t("الرسالة بالإنجليزية", "Message (English)"), singleLine = false)
            Spacer(Modifier.height(6.dp))
            SmallButton(t("حفظ الصيانة", "Save maintenance"), prominent = true) {
                val next = JSONObject(cfg.toString())
                next.put("maintenance", JSONObject(m.toString()).put("on", mOn).put("messageAr", mAr).put("messageEn", mEn))
                s.change(tMaint, sumMaint) { reason, at -> s.backend.call("PUT", "/admin/config", JSONObject().put("config", next), reason, at); null }
            }
        }
        Panel(t("مفاتيح الإيقاف العامة", "Global kill switches"), E3.HighVoltage) {
            FLAG_NAMES.forEach { (k, names) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (LocalAr.current) names.first else names.second, style = Glass.type.callout, modifier = Modifier.weight(1f))
                    val on = flags.optBoolean(k, true)
                    val summary = (if (on) "OFF → " else "ON → ") + k
                    GlassToggle(on, { v ->
                        val next = JSONObject(cfg.toString()); next.getJSONObject("flags").put(k, v)
                        s.change(tFlag, summary) { reason, at -> s.backend.call("PUT", "/admin/config", JSONObject().put("config", next), reason, at); null }
                    })
                }
            }
            Text(t("كل تغيير يحتاج سببًا وبصمة، ويمكن التراجع عنه من السجل.", "Each change needs a reason + biometrics and can be rolled back from the audit log."), style = Glass.type.caption, color = Glass.colors.textTertiary)
        }
        Panel(t("حدود الإصدارات", "Version limits"), E3.MobilePhone) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(minVc, { minVc = it.filter(Char::isDigit) }, t("أقل إصدار مدعوم", "Min supported vc"), Modifier.weight(1f), number = true)
                GlassField(latestVc, { latestVc = it.filter(Char::isDigit) }, t("أحدث إصدار", "Latest vc"), Modifier.weight(1f), number = true)
            }
            SmallButton(t("حفظ", "Save")) {
                val next = JSONObject(cfg.toString()).put("minSupportedVc", minVc.toIntOrNull() ?: 1).put("latestVc", latestVc.toIntOrNull() ?: 1)
                s.change(tVer, "min=$minVc latest=$latestVc") { reason, at -> s.backend.call("PUT", "/admin/config", JSONObject().put("config", next), reason, at); null }
            }
        }
    }
}

@Composable
private fun RuleEditor(rule: JSONObject, onClose: () -> Unit) {
    val s = LocalState.current
    val actions = listOf("allow", "warn", "force", "block")
    var action by remember { mutableStateOf(rule.optString("action", "warn")) }
    var id by remember { mutableStateOf(rule.optString("id")) }
    var minVc by remember { mutableStateOf(rule.str("minVc")) }
    var maxVc by remember { mutableStateOf(rule.str("maxVc")) }
    var msgAr by remember { mutableStateOf(rule.str("messageAr")) }
    var msgEn by remember { mutableStateOf(rule.str("messageEn")) }
    var url by remember { mutableStateOf(rule.str("url")) }
    var logAr by remember { mutableStateOf(rule.str("changelogAr")) }
    var rollout by remember { mutableFloatStateOf(rule.optInt("rolloutPct", 100) / 100f) }
    var enabled by remember { mutableStateOf(rule.optBoolean("enabled", true)) }
    val tSave = t("حفظ قاعدة الإصدار", "Save version rule")
    val tDel = t("حذف قاعدة الإصدار", "Delete version rule")
    GlassSheet(onDismiss = onClose, skipPartiallyExpanded = true) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text(t("قاعدة إصدار", "Version rule"), style = Glass.type.title2)
            GlassField(id, { id = it.filter { c -> c.isLetterOrDigit() || c == '-' || c == '_' }.take(48) }, "id")
            Text(t("الإجراء", "Action"), style = Glass.type.caption, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
            GlassSegmented(listOf(t("سماح", "Allow"), t("تنبيه", "Warn"), t("إجباري", "Force"), t("حظر", "Block")), actions.indexOf(action).coerceAtLeast(0), { action = actions[it] })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(minVc, { minVc = it.filter(Char::isDigit) }, t("من إصدار", "From vc"), Modifier.weight(1f), number = true)
                GlassField(maxVc, { maxVc = it.filter(Char::isDigit) }, t("إلى إصدار (فارغ = الكل)", "To vc (empty = all)"), Modifier.weight(1f), number = true)
            }
            GlassField(msgAr, { msgAr = it }, t("الرسالة بالعربية", "Message (Arabic)"), singleLine = false)
            GlassField(msgEn, { msgEn = it }, t("الرسالة بالإنجليزية", "Message (English)"), singleLine = false)
            GlassField(url, { url = it }, t("رابط التحديث", "Update link"))
            GlassField(logAr, { logAr = it }, t("سجل التغييرات", "Changelog"), singleLine = false, minHeight = 64)
            Text(t("نشر تدريجي: ${(rollout * 100).toInt()}%", "Staged rollout: ${(rollout * 100).toInt()}%"), style = Glass.type.subhead, modifier = Modifier.padding(top = 8.dp))
            GlassSlider(rollout, { rollout = (Math.round(it * 20) / 20f) }, Modifier.fillMaxWidth().padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Text(t("مفعّلة", "Enabled"), style = Glass.type.callout, modifier = Modifier.weight(1f)); GlassToggle(enabled, { enabled = it })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(t("حفظ", "Save"), prominent = true, enabled = id.isNotBlank()) {
                    val r = JSONObject().put("action", action).put("minVc", minVc.toIntOrNull() ?: JSONObject.NULL).put("maxVc", maxVc.toIntOrNull() ?: JSONObject.NULL)
                        .put("messageAr", msgAr).put("messageEn", msgEn).put("url", url.ifBlank { null } ?: JSONObject.NULL).put("rolloutPct", (rollout * 100).toInt())
                        .put("changelogAr", logAr).put("changelogEn", rule.str("changelogEn")).put("enabled", enabled)
                    s.change(tSave, "$id · $action") { reason, at -> s.backend.call("PUT", "/admin/versions/$id", JSONObject().put("rule", r), reason, at); onClose(); null }
                }
                SmallButton(t("حذف", "Delete")) { s.change(tDel, id) { reason, at -> s.backend.call("DELETE", "/admin/versions/$id", null, reason, at); onClose(); null } }
                Spacer(Modifier.width(4.dp))
                SmallButton(t("إغلاق", "Close")) { onClose() }
            }
        }
    }
}
