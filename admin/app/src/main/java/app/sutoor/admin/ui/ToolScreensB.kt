package app.sutoor.admin.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.sutoor.admin.tools.ToolLogic
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassChip
import app.sutoor.admin.ui.glass.GlassSegmented
import org.json.JSONObject

// ------------------------------------------------------------------ #182 pack publisher (signed manifest)
@Composable
fun PacksTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/packs") }
    ScreenList {
        item { Note(t("الحزم تُستضاف خارج الـAPK (قواميس، خطوط OFL، بيانات OCR). القارئ يتحقق من sha256 لكل ملف ومن توقيع الـmanifest بمفتاح هذا الجهاز.", "Packs live outside the APK (dictionaries, OFL fonts, OCR data). The reader checks every file's sha256 and the manifest signature made with this device's key.")) }
        item {
            LoadView(load) { j ->
                val doc = j.optJSONObject("doc")
                val mf = doc?.optJSONObject("manifest")
                val version = mf?.optInt("version") ?: 0
                var packs by remember(doc) { mutableStateOf(ToolLogic.parsePacks(mf)) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Panel(t("الإصدار المنشور", "Published version") + " · v$version", E3.Package) {
                        if (doc != null) Note(t("وُقّع ", "Signed ") + fmtTime(doc.optLong("signedAt")) + " · " + doc.optString("deviceId").take(12))
                        if (packs.isEmpty()) Note(t("لا حزم بعد.", "No packs yet."))
                        packs.forEach { p ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name.ifEmpty { p.id }, style = Glass.type.subhead)
                                    Text("${p.id} · ${p.lang} · ${fmtBytes(p.size)} · ${p.license} · ${p.sha256.take(10)}…", style = Glass.type.caption, color = Glass.colors.textSecondary)
                                }
                                Pill(kindLabel(p.kind), Glass.colors.accent)
                                SmallButton("✕") { packs = packs.filter { it.id != p.id } }
                            }
                        }
                    }
                    AddPack { p -> packs = packs.filter { it.id != p.id } + p }
                    val title = t("توقيع ونشر الـmanifest", "Sign & publish manifest")
                    SmallButton(title + " v${version + 1}", prominent = true, enabled = packs.isNotEmpty()) {
                        val manifest = ToolLogic.manifest(version + 1, packs)
                        s.change(title, "v${version + 1} · ${packs.size} packs") { r, at ->
                            val sig = s.key.sign(ToolLogic.manifestSigningMessage(manifest))
                            s.backend.call("PUT", "/admin/packs", JSONObject().put("manifest", manifest).put("sig", sig), r, at); null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun kindLabel(k: String) = when (k) { "dict" -> t("قاموس", "Dictionary"); "font" -> t("خط", "Font"); else -> "OCR" }

@Composable
private fun AddPack(onAdd: (ToolLogic.Pack) -> Unit) {
    var id by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var sha by remember { mutableStateOf("") }
    var size by remember { mutableStateOf("") }
    var license by remember { mutableStateOf("OFL-1.1") }
    var error by remember { mutableStateOf<String?>(null) }
    val errText = mapOf(
        "id" to t("المعرّف: a-z 0-9 . _ -", "Id: a-z 0-9 . _ -"), "url" to t("الرابط يجب أن يبدأ بـ https://", "URL must start with https://"),
        "sha256" to t("sha256 = 64 حرفًا ست عشريًا", "sha256 = 64 hex characters"), "size" to t("الحجم بالبايت", "Size in bytes"), "license" to t("الترخيص مطلوب", "Licence required"), "kind" to "kind",
    )
    Panel(t("إضافة/تحديث حزمة", "Add / update pack"), E3.Pencil) {
        GlassSegmented(listOf(t("قاموس", "Dictionary"), t("خط", "Font"), "OCR"), kind, { kind = it }, Modifier.fillMaxWidth())
        GlassField(id, { id = it.lowercase().take(48) }, t("المعرّف (font.vazirmatn)", "Id (font.vazirmatn)"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(name, { name = it.take(80) }, t("الاسم", "Name"), Modifier.weight(2f))
            GlassField(lang, { lang = it.take(12) }, t("اللغة", "Lang"), Modifier.weight(1f))
        }
        GlassField(url, { url = it.trim().take(400) }, "URL (https)")
        GlassField(sha, { sha = it.trim().lowercase().take(64) }, "sha256")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(size, { size = it.filter(Char::isDigit).take(10) }, t("الحجم (بايت)", "Size (bytes)"), Modifier.weight(1f), number = true)
            GlassField(license, { license = it.take(40) }, t("الترخيص", "Licence"), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("OFL-1.1", "Apache-2.0", "CC-BY-SA-4.0", "CC0-1.0").forEach { l -> GlassChip(license == l, { license = l }, l) } }
        error?.let { Note(it, Color(0xFFE5484D)) }
        SmallButton(t("أضف للقائمة", "Add to list")) {
            val p = ToolLogic.Pack(id, listOf("dict", "font", "ocr")[kind], name.trim(), lang.trim(), url, sha, size.toLongOrNull() ?: 0, license.trim())
            val e = ToolLogic.validatePack(p)
            if (e != null) error = errText[e] else { error = null; onAdd(p); id = ""; name = ""; sha = ""; size = ""; url = "https://" }
        }
    }
}

// ------------------------------------------------------------------ #197 what's new (localized changelog)
@Composable
fun WhatsNewTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/releases") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }
    ScreenList {
        item { Note(t("القارئ يطلب /v1/whatsnew بلغة الجهاز، ويرجع للإنجليزية ثم العربية. الترجمات الأخرى من «وكيل التعريب».", "The reader asks /v1/whatsnew in the device language, falling back to English then Arabic. Other languages come from the localisation agent.")) }
        item {
            LoadView(load) { j ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    j.optJSONArray("releases").objects().forEach { r ->
                        val langs = (r.optJSONObject("i18n")?.length() ?: 0) + listOf(r.optString("notesAr"), r.optString("notesEn")).count { it.isNotBlank() }
                        Panel("v${r.optInt("vc")} · ${r.optString("name")}", E3.Sparkles, trailing = { Pill("$langs/17", if (langs >= 17) statusColor("ok") else statusColor("warn")) }) {
                            Text(if (LocalAr.current) r.optString("notesAr").ifEmpty { r.optString("notesEn") } else r.optString("notesEn").ifEmpty { r.optString("notesAr") }, style = Glass.type.callout)
                            SmallButton(t("تعديل", "Edit")) { edit = r }
                        }
                    }
                    ReleaseEditor(edit, onDone = { edit = null })
                }
            }
        }
    }
}

@Composable
private fun ReleaseEditor(initial: JSONObject?, onDone: () -> Unit) {
    val s = LocalState.current
    var vc by remember(initial) { mutableStateOf(initial?.optInt("vc")?.toString() ?: "") }
    var name by remember(initial) { mutableStateOf(initial?.optString("name") ?: "") }
    var ar by remember(initial) { mutableStateOf(initial?.optString("notesAr") ?: "") }
    var en by remember(initial) { mutableStateOf(initial?.optString("notesEn") ?: "") }
    val title = if (initial == null) t("إصدار جديد", "New release") else t("تعديل الإصدار", "Edit release")
    Panel(title, E3.Pencil) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(vc, { vc = it.filter(Char::isDigit).take(7) }, "versionCode", Modifier.weight(1f), number = true)
            GlassField(name, { name = it.take(40) }, t("اسم الإصدار", "Version name"), Modifier.weight(1f))
        }
        GlassField(ar, { ar = it.take(2000) }, t("ما الجديد (عربي)", "What's new (Arabic)"), singleLine = false, minHeight = 70)
        GlassField(en, { en = it.take(2000) }, t("ما الجديد (إنجليزي)", "What's new (English)"), singleLine = false, minHeight = 70)
        SmallButton(t("حفظ", "Save"), prominent = true, enabled = vc.isNotEmpty() && (ar.isNotBlank() || en.isNotBlank())) {
            val body = JSONObject().put("name", name).put("date", System.currentTimeMillis()).put("notesAr", ar).put("notesEn", en)
            initial?.optJSONObject("i18n")?.let { body.put("i18n", it) }
            s.change(title, "v$vc") { r, at -> s.backend.call("PUT", "/admin/releases/$vc", JSONObject().put("release", body), r, at); onDone(); null }
        }
    }
}

// ------------------------------------------------------------------ #185 localisation agent
@Composable
fun TranslateTool() {
    val s = LocalState.current
    val bl = rememberLoad { s.backend.call("GET", "/admin/broadcasts") }
    val rl = rememberLoad { s.backend.call("GET", "/admin/releases") }
    val gl = rememberLoad { s.backend.call("GET", "/admin/grants") }
    ScreenList {
        item {
            Panel(t("كيف يعمل", "How it works"), E3.Globe) {
                Note(t("الوكيل يكتب مسودة ترجمة إلى 17 لغة؛ لا يُنشر شيء قبل أن تراجع وتوافق ببصمتك من صندوق المسودات. بدون مزوّد ذكاء اصطناعي على الخادم تُعبأ اللغات الناقصة بالإنجليزية ومعلَّمة «للمراجعة».", "The agent writes a translation draft for 17 languages; nothing goes live until you review and approve it with biometrics in the drafts inbox. Without an AI provider on the server, missing languages are pre-filled with English and marked 'review'."))
                LoadView(gl) { g ->
                    val active = g.optJSONArray("grants").objects().any { it.optString("agent") == "l10n" && !it.optBoolean("revoked") && it.optLong("exp") > System.currentTimeMillis() }
                    Text(if (active) t("✓ للوكيل تفويض نشط", "✓ The agent has an active grant") else t("لا تفويض بعد — امنحه من تبويب «الوكلاء».", "No grant yet — grant it in the Agents tab."), style = Glass.type.footnote, color = if (active) statusColor("ok") else statusColor("warn"))
                }
            }
        }
        item { SectionTitle(t("الرسائل", "Messages"), E3.Bell) }
        item { LoadView(bl) { j -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { j.optJSONArray("broadcasts").objects().forEach { b -> TranslateRow(b.optString("titleAr").ifEmpty { b.optString("titleEn") }, b.optJSONObject("i18n")?.length() ?: 0, "broadcasts", b.optString("id")) } } } }
        item { SectionTitle(t("سجل التغييرات", "Changelogs"), E3.Sparkles) }
        item { LoadView(rl) { j -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { j.optJSONArray("releases").objects().forEach { r -> TranslateRow("v${r.optInt("vc")} · ${r.optString("name")}", r.optJSONObject("i18n")?.length() ?: 0, "releases", r.optString("id")) } } } }
    }
}

@Composable
private fun TranslateRow(title: String, have: Int, coll: String, id: String) {
    val s = LocalState.current
    val tRun = t("تشغيل وكيل التعريب", "Run localisation agent")
    Panel(title, if (coll == "broadcasts") E3.Bell else E3.Sparkles, trailing = { Pill("${have + 2}/17", if (have >= 15) statusColor("ok") else statusColor("warn")) }) {
        SmallButton(t("ترجم إلى اللغات الناقصة", "Translate missing languages"), enabled = have < 15) {
            s.change(tRun, title, needsReason = false) { _, at ->
                val r = s.backend.call("POST", "/admin/agents/l10n/run", JSONObject().put("target", JSONObject().put("coll", coll).put("id", id)), "run", at)
                "${r.optJSONArray("drafts")?.length() ?: 0} draft(s) → Agents"
            }
        }
    }
}

// ------------------------------------------------------------------ #184 translation coverage
@Composable
fun CoverageTool() {
    val s = LocalState.current
    val ctx = LocalContext.current
    val load = rememberLoad { s.backend.call("GET", "/admin/i18n-coverage") }
    val tImport = t("استيراد تقرير التغطية", "Import coverage report")
    val badFile = t("ملف غير صالح", "Invalid file")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val rep = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) } }.getOrNull()
        if (rep == null || !rep.has("locales")) { s.message = badFile; return@rememberLauncherForActivityResult }
        s.change(tImport, rep.optString("generatedAt")) { r, at -> s.backend.call("PUT", "/admin/i18n-coverage", JSONObject().put("report", rep), r, at); null }
    }
    ScreenList {
        item { Note(t("الـCI يولّد i18n-coverage.json في كل دفع (backend/scripts/i18n-coverage.mjs). نزّله من GitHub Actions واستورده هنا.", "CI generates i18n-coverage.json on every push (backend/scripts/i18n-coverage.mjs). Download it from GitHub Actions and import it here.")) }
        item { SmallButton(tImport, prominent = true) { picker.launch(arrayOf("application/json", "text/plain", "*/*")) } }
        item {
            LoadView(load) { j ->
                val rep = j.optJSONObject("report")
                if (rep == null) Panel(t("لا تقرير بعد", "No report yet"), E3.SpeechBalloon) { Note(t("استورد أول تقرير.", "Import the first report.")) }
                else Panel(t("الاكتمال لكل لغة", "Completeness per language") + " · ${rep.optInt("total")}", E3.SpeechBalloon) {
                    Note(t("المصدر: ", "Generated: ") + rep.optString("generatedAt"))
                    rep.optJSONArray("locales").objects().sortedBy { it.optDouble("pct") }.forEach { l ->
                        val pct = l.optDouble("pct")
                        Bar(l.optString("locale") + " · " + f1(pct) + "%", l.optInt("translated"), rep.optInt("total"), color = if (pct >= 100) statusColor("ok") else if (pct >= 95) statusColor("warn") else statusColor("block"))
                        val missing = l.optJSONArray("missing").strings()
                        if (missing.isNotEmpty()) Text(t("ناقص: ", "Missing: ") + missing.take(4).joinToString(", ") + if (missing.size > 4) " …" else "", style = Glass.type.caption, color = Glass.colors.textSecondary)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ #195 support inbox
@Composable
fun SupportTool() {
    val s = LocalState.current
    var filter by remember { mutableIntStateOf(0) }
    val load = rememberLoad { s.backend.call("GET", "/admin/feedback") }
    ScreenList {
        item { Note(t("ملاحظات من داخل القارئ: الجهاز والإصدار والصيغة والنص فقط — لا محتوى كتب ولا معرّفات تثبيت.", "Feedback from inside the reader: device, version, format and text only — never book content or install ids.")) }
        item { GlassSegmented(listOf(t("جديدة", "New"), t("بلاغات AI", "AI reports"), t("الكل", "All")), filter, { filter = it }, Modifier.fillMaxWidth()) }
        item {
            LoadView(load) { j ->
                val all = j.optJSONArray("feedback").objects()
                val list = when (filter) {
                    0 -> all.filter { it.optString("status") == "new" }
                    1 -> all.filter { it.optString("category") == "ai_report" }
                    else -> all
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (list.isEmpty()) Panel(t("الصندوق فارغ", "Inbox is empty"), E3.CheckMark) { Note(t("لا ملاحظات جديدة.", "No new feedback.")) }
                    list.forEach { f -> FeedbackCard(f) }
                }
            }
        }
    }
}

@Composable
private fun FeedbackCard(f: JSONObject) {
    val s = LocalState.current
    val id = f.optString("id")
    val cat = f.optString("category")
    val catLabel = when (cat) { "ai_report" -> t("بلاغ ذكاء اصطناعي", "AI report"); "bug" -> t("خلل", "Bug"); "idea" -> t("فكرة", "Idea"); "format" -> t("صيغة", "Format"); "question" -> t("سؤال", "Question"); else -> t("أخرى", "Other") }
    val tMark = t("تحديث حالة الملاحظة", "Update feedback status")
    val tDraft = t("مسودة رد من وكيل الدعم", "Draft a reply with the support agent")
    Panel(catLabel, when (cat) { "ai_report" -> E3.CrystalBall; "bug" -> E3.Warning; "idea" -> E3.LightBulb; "format" -> E3.PageFacingUp; else -> E3.SpeechBalloon }, trailing = { Pill(when (f.optString("status")) { "new" -> t("جديدة", "new"); "read" -> t("مقروءة", "read"); "answered" -> t("تم الرد", "answered"); else -> t("مغلقة", "closed") }, statusColor(if (f.optString("status") == "new") "pending" else "ok")) }) {
        Text(f.optString("message"), style = Glass.type.callout)
        Text(listOfNotNull("v" + f.optString("vc"), "API " + f.optString("sdk"), f.optString("model").takeIf { it.isNotBlank() }, f.optString("format").takeIf { it.isNotBlank() }?.uppercase(), fmtTime(f.optLong("ts"))).joinToString(" · "), style = Glass.type.caption, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(t("مسودة رد", "Draft reply"), prominent = true) {
                s.change(tDraft, f.optString("message").take(80), needsReason = false) { _, at ->
                    s.backend.call("POST", "/admin/agents/support/run", JSONObject().put("question", f.optString("message")), "run", at)
                    t2(s, "المسودة في صندوق الوكلاء", "Draft is in the Agents inbox")
                }
            }
            if (f.optString("status") == "new") SmallButton(t("تمت القراءة", "Mark read")) { s.change(tMark, id) { r, at -> s.backend.call("POST", "/admin/feedback/$id", JSONObject().put("status", "read"), r, at); null } }
            SmallButton(t("إغلاق", "Close")) { s.change(tMark, id) { r, at -> s.backend.call("POST", "/admin/feedback/$id", JSONObject().put("status", "closed"), r, at); null } }
        }
    }
}

/** Non-composable bilingual text (for messages produced inside coroutines). */
fun t2(s: app.sutoor.admin.AdminState, ar: String, en: String): String = when (s.lang) { "en" -> en; "ar" -> ar; else -> if (java.util.Locale.getDefault().language == "en") en else ar }
