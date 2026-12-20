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
import app.sutoor.admin.tools.ToolLogic
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassChip
import app.sutoor.admin.ui.glass.GlassSegmented
import app.sutoor.admin.ui.glass.GlassToggle
import org.json.JSONArray
import org.json.JSONObject

@Composable
private fun flagLabel(flag: String): String = FLAG_NAMES.firstOrNull { it.first == flag }?.second?.let { t(it.first, it.second) } ?: flag

@Composable
fun Note(text: String, color: Color = Glass.colors.textSecondary) = Text(text, style = Glass.type.footnote, color = color, modifier = Modifier.padding(vertical = 4.dp))

// ------------------------------------------------------------------ #162 flag overrides per version / tier
@Composable
fun OverridesTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/config") }
    ScreenList {
        item { Note(t("الاستثناء يغيّر قيمة مفتاح لإصدارات أو فئة محددة فقط، والخادم يطبقه بالترتيب بعد المفاتيح العامة.", "An override changes one flag only for some versions or a tier; the server applies them in order after the global flags.")) }
        item {
            LoadView(load) { j ->
                val cfg = j.getJSONObject("config")
                val list = ToolLogic.parseOverrides(cfg.optJSONArray("overrides"))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Panel(t("الاستثناءات الحالية", "Current overrides"), E3.Label) {
                        if (list.isEmpty()) Note(t("لا توجد استثناءات.", "No overrides."))
                        list.forEachIndexed { i, o ->
                            val rm = t("حذف استثناء", "Remove override")
                            val desc = flagLabel(o.flag) + " · " + scopeText(o)
                            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(flagLabel(o.flag) + " → " + if (o.value) t("تشغيل", "on") else t("إيقاف", "off"), style = Glass.type.subhead)
                                    Text(scopeText(o) + (if (o.note.isNotBlank()) " · " + o.note else ""), style = Glass.type.caption, color = Glass.colors.textSecondary)
                                }
                                Pill(if (o.value) "ON" else "OFF", if (o.value) statusColor("ok") else statusColor("block"))
                                Spacer(Modifier.width(8.dp))
                                SmallButton("✕") {
                                    s.change(rm, desc) { r, at ->
                                        val next = JSONArray(list.filterIndexed { k, _ -> k != i }.map { it.toJson() })
                                        s.backend.call("PUT", "/admin/config", JSONObject().put("config", JSONObject().put("overrides", next)), r, at); null
                                    }
                                }
                            }
                        }
                    }
                    AddOverride(list)
                    Preview(cfg, list)
                }
            }
        }
    }
}

@Composable
private fun scopeText(o: ToolLogic.Override): String {
    val v = when {
        o.minVc != null && o.maxVc != null && o.minVc == o.maxVc -> "v${o.minVc}"
        o.minVc != null && o.maxVc != null -> "v${o.minVc}–v${o.maxVc}"
        o.minVc != null -> "≥ v${o.minVc}"
        o.maxVc != null -> "≤ v${o.maxVc}"
        else -> t("كل الإصدارات", "all versions")
    }
    val tier = when (o.tier) { "free" -> t("المجاني", "Free"); "plus" -> "Plus"; else -> t("كل الفئات", "all tiers") }
    return "$v · $tier"
}

@Composable
private fun AddOverride(list: List<ToolLogic.Override>) {
    val s = LocalState.current
    var flag by remember { mutableStateOf("converters") }
    var value by remember { mutableStateOf(false) }
    var minVc by remember { mutableStateOf("") }
    var maxVc by remember { mutableStateOf("") }
    var tier by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val title = t("إضافة استثناء", "Add override")
    val badRange = t("نطاق الإصدارات غير صحيح", "Invalid version range")
    Panel(title, E3.Pencil) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolLogic.FLAGS.forEach { f -> GlassChip(flag == f, { flag = f }, flagLabel(f)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("القيمة: ", "Value: ") + if (value) t("تشغيل", "on") else t("إيقاف", "off"), style = Glass.type.subhead, modifier = Modifier.weight(1f))
            GlassToggle(value, { value = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(minVc, { minVc = it.filter(Char::isDigit) }, t("من إصدار (versionCode)", "From versionCode"), Modifier.weight(1f), number = true)
            GlassField(maxVc, { maxVc = it.filter(Char::isDigit) }, t("إلى إصدار", "To versionCode"), Modifier.weight(1f), number = true)
        }
        GlassSegmented(listOf(t("كل الفئات", "All tiers"), t("المجاني", "Free"), "Plus"), tier, { tier = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp))
        GlassField(note, { note = it.take(120) }, t("ملاحظة (اختياري)", "Note (optional)"))
        error?.let { Note(it, Color(0xFFE5484D)) }
        SmallButton(title, prominent = true) {
            val o = ToolLogic.Override(flag, value, minVc.toIntOrNull(), maxVc.toIntOrNull(), listOf(null, "free", "plus")[tier], note.trim())
            if (ToolLogic.validate(o) != null) { error = badRange; return@SmallButton }
            error = null
            s.change(title, "${o.flag} → ${o.value}") { r, at ->
                val next = JSONArray((list + o).map { it.toJson() })
                s.backend.call("PUT", "/admin/config", JSONObject().put("config", JSONObject().put("overrides", next)), r, at); null
            }
        }
    }
}

/** What a given install would see — the same resolution the server performs. */
@Composable
private fun Preview(cfg: JSONObject, list: List<ToolLogic.Override>) {
    var vc by remember { mutableStateOf("111") }
    var tier by remember { mutableIntStateOf(0) }
    val flagsJ = cfg.optJSONObject("flags") ?: JSONObject()
    val flags = ToolLogic.FLAGS.associateWith { flagsJ.optBoolean(it, true) }
    val eff = ToolLogic.resolve(flags, list, vc.toIntOrNull() ?: 0, if (tier == 0) "free" else "plus")
    Panel(t("معاينة لتثبيت", "Preview for an install"), E3.Eye) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassField(vc, { vc = it.filter(Char::isDigit).take(7) }, "versionCode", Modifier.weight(1f), number = true)
            GlassSegmented(listOf(t("مجاني", "Free"), "Plus"), tier, { tier = it }, Modifier.weight(1f))
        }
        eff.forEach { (f, on) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(flagLabel(f), style = Glass.type.footnote, modifier = Modifier.weight(1f))
                Text(if (on) "✓" else "✕", style = Glass.type.footnote, color = if (on) statusColor("ok") else statusColor("block"))
                if (on != flags[f]) Text("  " + t("(استثناء)", "(override)"), style = Glass.type.caption, color = Glass.colors.accent2)
            }
        }
    }
}

// ------------------------------------------------------------------ #180 crash analysis
@Composable
fun CrashesTool() {
    val s = LocalState.current
    var range by remember { mutableIntStateOf(1) }
    val days = listOf(1, 7, 30)[range]
    val load = rememberLoad(days) { s.backend.call("GET", "/admin/crashes?days=$days") }
    ScreenList {
        item { GlassSegmented(listOf(t("اليوم", "Today"), t("7 أيام", "7 days"), t("30 يومًا", "30 days")), range, { range = it }, Modifier.fillMaxWidth()) }
        item {
            LoadView(load) { j ->
                val rows = j.optJSONArray("rows").objects()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (rows.isEmpty()) Panel(t("لا أعطال", "No crashes"), E3.CheckMark) { Note(t("لم تصل أعطال في هذه الفترة.", "No crash reports in this period.")) }
                    val top = rows.firstOrNull()
                    if (top != null) Panel(t("المشتبه الأول", "Prime suspect"), E3.Magnifier) {
                        Text("${top.optString("format").uppercase()} · v${top.optInt("vc")} · Android API ${top.optInt("sdk")} · ${top.optString("model")}", style = Glass.type.headline)
                        Note(t("${top.optInt("n")} بلاغ (${kindLabelAr(top.optString("kind"))}). جرّب استثناء «المحوّلات» لهذا الإصدار من «استثناءات المفاتيح».", "${top.optInt("n")} reports (${top.optString("kind")}). Consider a converters override for this version in Flag overrides."))
                    }
                    Dimension(t("حسب الصيغة", "By format"), j.optJSONArray("byFormat").objects()) { it.uppercase() }
                    Dimension(t("حسب الإصدار", "By version"), j.optJSONArray("byVersion").objects()) { "v$it" }
                    Dimension(t("حسب أندرويد", "By Android"), j.optJSONArray("bySdk").objects()) { "API $it" }
                    Dimension(t("حسب الطراز", "By model"), j.optJSONArray("byModel").objects()) { it }
                    Panel(t("التفاصيل", "Details"), E3.Ledger) {
                        rows.take(12).forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text("${r.optString("format").uppercase()} · v${r.optInt("vc")} · API ${r.optInt("sdk")} · ${r.optString("model")} · ${r.optString("kind")}", style = Glass.type.caption, modifier = Modifier.weight(1f))
                                Text(r.optInt("n").toString(), style = Glass.type.caption, color = Glass.colors.accent2)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun kindLabelAr(k: String) = when (k) { "open_fail" -> "فشل فتح"; "oom" -> "نفاد ذاكرة"; "anr" -> "تجمّد"; else -> "انهيار" }

@Composable
private fun Dimension(title: String, items: List<JSONObject>, label: (String) -> String) {
    if (items.isEmpty()) return
    val max = items.maxOf { it.optInt("n") }
    Panel(title, E3.BarChart) { items.take(6).forEach { Bar(label(it.optString("key")), it.optInt("n"), max, color = Color(0xFFF76B15)) } }
}

// ------------------------------------------------------------------ #183 A/B experiments
@Composable
fun ExperimentsTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/experiments") }
    ScreenList {
        item { Note(t("كل تثبيت يقع في مجموعة ثابتة (sha256 لمعرّفه المجهول). يتوقف الاختبار تلقائيًا إن تجاوزت نسبة أخطاء أي مجموعة الحد.", "Each install lands in a stable bucket (sha256 of its anonymous id). An experiment stops itself when any variant's error rate passes the limit.")) }
        item {
            LoadView(load) { j ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    j.optJSONArray("experiments").objects().forEach { e -> ExperimentCard(e) }
                    NewExperiment()
                }
            }
        }
    }
}

@Composable
private fun ExperimentCard(e: JSONObject) {
    val s = LocalState.current
    val id = e.optString("id")
    val status = e.optString("status")
    val stats = e.optJSONObject("stats") ?: JSONObject()
    val maxErr = e.optJSONObject("autoStop")?.optDouble("maxErrRate", 0.05) ?: 0.05
    val ar = LocalAr.current
    Panel(e.optString("name").ifEmpty { id }, E3.Bullseye, trailing = { Pill(statusLabel(status), statusColor(if (status == "running") "live" else if (status == "stopped") "ended" else "draft")) }) {
        Text(if (ar) e.optString("descriptionAr") else e.optString("descriptionEn"), style = Glass.type.footnote, color = Glass.colors.textSecondary)
        e.optJSONArray("variants").objects().forEach { v ->
            val st = stats.optJSONObject(v.optString("name"))
            val rate = st?.optDouble("rate") ?: 0.0
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${v.optString("name")} · ${v.optInt("pct")}%", style = Glass.type.subhead, modifier = Modifier.weight(1f))
                Text(t("أخطاء ", "errors ") + f1(rate * 100) + "%" + if (st != null) " / ${st.optInt("ok") + st.optInt("err")}" else "", style = Glass.type.caption, color = if (rate > maxErr) statusColor("block") else Glass.colors.textSecondary)
            }
        }
        Note(t("الحد: ", "Limit: ") + f1(maxErr * 100) + "%" + " · " + t("أدنى عينة ", "min samples ") + (e.optJSONObject("autoStop")?.optInt("minSamples") ?: 200))
        if (status == "stopped" && !e.isNull("stoppedReason")) Note(t("أوقف: ", "Stopped: ") + e.optString("stoppedReason"), statusColor("block"))
        val tStart = t("تشغيل التجربة", "Start experiment"); val tStop = t("إيقاف التجربة", "Stop experiment"); val tDel = t("حذف التجربة", "Delete experiment")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status != "running") SmallButton(t("تشغيل", "Start"), prominent = true) { s.change(tStart, id) { r, at -> s.backend.call("PUT", "/admin/experiments/$id", JSONObject().put("experiment", JSONObject(e.toString()).put("status", "running").apply { remove("stats") }), r, at); null } }
            else SmallButton(t("إيقاف", "Stop")) { s.change(tStop, id) { r, at -> s.backend.call("PUT", "/admin/experiments/$id", JSONObject().put("experiment", JSONObject(e.toString()).put("status", "stopped").put("stoppedReason", "manual").apply { remove("stats") }), r, at); null } }
            SmallButton(t("حذف", "Delete")) { s.change(tDel, id) { r, at -> s.backend.call("DELETE", "/admin/experiments/$id", null, r, at); null } }
        }
    }
}

@Composable
private fun statusLabel(st: String) = when (st) { "running" -> t("يعمل", "running"); "stopped" -> t("متوقف", "stopped"); else -> t("مسودة", "draft") }

@Composable
private fun NewExperiment() {
    val s = LocalState.current
    var id by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var variants by remember { mutableStateOf("a:50, b:50") }
    var maxErr by remember { mutableStateOf("5") }
    var minSamples by remember { mutableStateOf("200") }
    var error by remember { mutableStateOf<String?>(null) }
    val title = t("تجربة جديدة", "New experiment")
    val bad = t("المعرّف: حروف صغيرة وأرقام و_؛ المجموعات مثل a:50, b:50 (2–6، المجموع ≤ 100)", "Id: a-z, 0-9, _; variants like a:50, b:50 (2–6, total ≤ 100)")
    Panel(title, E3.Pencil) {
        GlassField(id, { id = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' }.take(32) }, t("المعرّف", "Id"))
        GlassField(name, { name = it.take(80) }, t("الاسم", "Name"))
        GlassField(variants, { variants = it }, t("المجموعات والنِّسب", "Variants and splits"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassField(maxErr, { maxErr = it.filter { c -> c.isDigit() || c == '.' } }, t("حد الأخطاء %", "Max error %"), Modifier.weight(1f), number = true)
            GlassField(minSamples, { minSamples = it.filter(Char::isDigit) }, t("أدنى عينة", "Min samples"), Modifier.weight(1f), number = true)
        }
        error?.let { Note(it, Color(0xFFE5484D)) }
        SmallButton(t("حفظ كمسودة", "Save as draft"), prominent = true) {
            val v = ToolLogic.parseVariants(variants)
            if (v == null || id.length < 2) { error = bad; return@SmallButton }
            error = null
            val body = JSONObject().put("name", name).put("status", "draft").put("variants", JSONArray(v.map { JSONObject().put("name", it.name).put("pct", it.pct) }))
                .put("autoStop", JSONObject().put("maxErrRate", (maxErr.toDoubleOrNull() ?: 5.0) / 100).put("minSamples", minSamples.toIntOrNull() ?: 200))
            s.change(title, id) { r, at -> s.backend.call("PUT", "/admin/experiments/$id", JSONObject().put("experiment", body), r, at); null }
        }
    }
}

// ------------------------------------------------------------------ #170 prices per region + trial (display only)
@Composable
fun PricesTool() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/config") }
    ScreenList {
        item {
            Panel(t("الدفع متوقف", "Payments are off"), E3.Locked) {
                Note(t("هذه الأسعار للعرض فقط داخل التطبيق ولن يُحصَّل أي مبلغ حتى يوافق عمر على Google Play Billing. الخادم يُبقي billingLive = false دائمًا.", "These prices are display-only; nothing is charged until Omar approves Google Play Billing. The server always keeps billingLive = false."))
            }
        }
        item { LoadView(load) { j -> PricesEditor(j.optJSONObject("plus") ?: JSONObject()) } }
    }
}

@Composable
private fun PricesEditor(plus: JSONObject) {
    val s = LocalState.current
    val prices = plus.optJSONObject("prices") ?: JSONObject()
    var trial by remember(plus) { mutableStateOf(plus.optInt("trialDays", 7).toString()) }
    val regions = remember(plus) { mutableStateOf(prices.keys().asSequence().toList().sorted().ifEmpty { listOf("EG") }) }
    val fields = remember(plus) {
        mutableStateOf(regions.value.associateWith { r -> prices.optJSONObject(r)?.let { listOf(it.optString("monthly"), it.optString("yearly"), it.optString("lifetime"), it.optString("currency")) } ?: listOf("", "", "", "") })
    }
    var newRegion by remember { mutableStateOf("") }
    val title = t("حفظ الأسعار", "Save prices")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(t("التجربة المجانية", "Free trial"), E3.Gift) {
            GlassField(trial, { trial = it.filter(Char::isDigit).take(3) }, t("أيام التجربة", "Trial days"), number = true)
        }
        regions.value.forEach { r ->
            val f = fields.value[r] ?: listOf("", "", "", "")
            Panel(regionName(r), E3.Globe) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(t("شهري", "Monthly"), t("سنوي", "Yearly"), t("مدى الحياة", "Lifetime"), t("العملة", "Currency")).forEachIndexed { i, label ->
                        GlassField(f[i], { v -> fields.value = fields.value + (r to f.toMutableList().also { it[i] = if (i == 3) v.uppercase().take(3) else v.filter { c -> c.isDigit() || c == '.' } }) }, label, Modifier.weight(1f), number = i < 3)
                    }
                }
            }
        }
        Panel(t("منطقة جديدة", "New region"), E3.Pushpin) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassField(newRegion, { newRegion = it.uppercase().filter(Char::isLetter).take(2) }, t("رمز الدولة (SA, AE…)", "Country code (SA, AE…)"), Modifier.weight(1f))
                SmallButton(t("إضافة", "Add")) { if (newRegion.length == 2 && newRegion !in regions.value) { regions.value = regions.value + newRegion; fields.value = fields.value + (newRegion to listOf("", "", "", "")); newRegion = "" } }
            }
        }
        SmallButton(title, prominent = true) {
            val pj = JSONObject()
            fields.value.forEach { (r, f) -> if (f[0].isNotBlank()) pj.put(r, JSONObject().put("monthly", f[0].toDoubleOrNull() ?: 0.0).put("yearly", f[1].toDoubleOrNull() ?: 0.0).put("lifetime", f[2].toDoubleOrNull() ?: 0.0).put("currency", f[3].ifBlank { "USD" })) }
            s.change(title, "${pj.length()} regions · trial ${trial}d") { reason, at -> s.backend.call("PUT", "/admin/plus", JSONObject().put("plus", JSONObject().put("trialDays", trial.toIntOrNull() ?: 7).put("prices", pj)), reason, at); null }
        }
    }
}

@Composable
private fun regionName(code: String): String = when (code) {
    "EG" -> t("مصر (EG)", "Egypt (EG)"); "US" -> t("الولايات المتحدة (US)", "United States (US)"); "SA" -> t("السعودية (SA)", "Saudi Arabia (SA)")
    "AE" -> t("الإمارات (AE)", "UAE (AE)"); else -> code
}
