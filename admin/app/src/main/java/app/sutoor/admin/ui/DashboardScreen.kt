package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Emoji3D
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassCard
import app.sutoor.admin.ui.glass.GlassProgress
import org.json.JSONObject

/** Health board: DAU/WAU, Plus, quota, alerts, installs by version, formats opened / failing, AI use. */
@Composable
fun DashboardScreen(onOpenTab: (Int) -> Unit) {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/dashboard") }
    ScreenList {
        item {
            if (s.isDemo) GlassCard(Modifier.fillMaxWidth(), tint = Glass.colors.accent2.copy(alpha = 0.18f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Emoji3D(E3.Package, 30.dp); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t("وضع تجريبي بدون خادم", "Offline demo mode"), style = Glass.type.headline)
                        Text(t("كل الأرقام هنا نموذجية. اربط خادم سطور من الإعدادات لتتحكم بالتطبيق الحقيقي.", "All numbers here are samples. Pair the Sutoor backend in Settings to control the real app."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                    }
                }
            }
        }
        item {
            LoadView(load) { d -> DashboardBody(d, onOpenTab) }
        }
    }
}

@Composable
private fun DashboardBody(d: JSONObject, onOpenTab: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassCard(Modifier.fillMaxWidth(), tint = Glass.colors.accent.copy(alpha = 0.14f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Emoji3D(E3.Sparkles, 28.dp); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("متزامن مع سطور v1.1.1 (النسخة المجانية)", "Synced with Sutoor v1.1.1 (Free Edition)"), style = Glass.type.headline)
                    Text(t("الورق والحبر · التأثيرات الزجاجية · بلاغات AI · صلاحيات الفريق V2-1", "Paper & Ink · Glass effects · AI reports · V2-1 RBAC"), style = Glass.type.caption, color = Glass.colors.textSecondary)
                }
                Pill("v1.1.1", Glass.colors.accent)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(t("نشطون اليوم", "Daily active"), d.optInt("dau").toString(), E3.Sun, Modifier.weight(1f))
            StatTile(t("نشطون هذا الأسبوع", "Weekly active"), d.optInt("wau").toString(), E3.Calendar, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(t("أعضاء بلس", "Plus members"), d.optInt("plusCount").toString(), E3.Crown, Modifier.weight(1f))
            StatTile(t("مسودات الوكلاء", "Agent drafts"), d.optInt("pendingDrafts").toString(), E3.CrystalBall, Modifier.weight(1f).let { it }, sub = if (d.optInt("pendingDrafts") > 0) t("بانتظار موافقتك", "awaiting you") else null)
        }
        val alerts = d.optJSONArray("alerts").objects()
        Panel(t("التنبيهات", "Alerts"), E3.Warning) {
            if (alerts.isEmpty()) Text(t("لا توجد تنبيهات. كل شيء هادئ.", "No alerts. All calm."), style = Glass.type.callout, color = Glass.colors.textSecondary)
            alerts.forEach { a ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(if (a.optString("kind") == "quota") t("حصة", "quota") else t("ارتفاع أخطاء", "error spike"), Color(0xFFE5484D))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (a.optString("kind") == "quota") t("طلبات اليوم ${a.optInt("today")} من ${a.optInt("limit")}", "Requests today ${a.optInt("today")} of ${a.optInt("limit")}")
                        else "${a.optString("key")}: ${a.optInt("today")} " + t("اليوم مقابل متوسط", "today vs avg") + " %.1f".format(a.optDouble("avg7")),
                        style = Glass.type.subhead, modifier = Modifier.weight(1f),
                    )
                }
            }
            if (alerts.isNotEmpty()) Row(Modifier.padding(top = 6.dp)) { SmallButton(t("اطلب من وكيل الصحة اقتراحًا", "Ask the Health agent")) { onOpenTab(4) } }
        }
        Panel(t("حصة الخطة المجانية", "Free-plan quota"), E3.HighVoltage) {
            val req = d.optInt("requestsToday")
            Text(t("طلبات اليوم: $req من 100,000", "Requests today: $req of 100,000"), style = Glass.type.subhead)
            Spacer(Modifier.height(6.dp))
            GlassProgress(req / 100_000f, Modifier.fillMaxWidth(), height = 8.dp)
            Spacer(Modifier.height(6.dp))
            KeyValue(t("وضع الصيانة", "Maintenance"), if (d.optBoolean("maintenance")) t("مُفعّل", "ON") else t("متوقف", "off"))
            KeyValue(t("أخطاء المزامنة اليوم", "Sync errors today"), d.optInt("syncErrors").toString())
            KeyValue(t("الحسابات المسجّلة", "Signed-in accounts"), d.optInt("users").toString())
        }
        val byV = d.optJSONArray("byVersion").objects()
        Panel(t("التثبيتات حسب الإصدار (اليوم)", "Installs by version (today)"), E3.MobilePhone) {
            val max = byV.maxOfOrNull { it.optInt("n") } ?: 1
            if (byV.isEmpty()) Text("—", color = Glass.colors.textSecondary)
            byV.forEach { Bar("v" + it.optInt("vc"), it.optInt("n"), max) }
        }
        MapBars(t("الصيغ المفتوحة", "Formats opened"), E3.Books, d.optJSONObject("opens"), Glass.colors.accent)
        MapBars(t("فشل الفتح حسب الصيغة", "Open failures by format"), E3.CrossMark, d.optJSONObject("failures"), Color(0xFFE5484D))
        MapBars(t("استخدام الذكاء الاصطناعي", "AI usage"), E3.Sparkles, d.optJSONObject("ai"), Glass.colors.accent2)
        d.optJSONObject("auditHead")?.let { h ->
            Panel(t("رأس سجل التدقيق", "Audit chain head"), E3.Ledger) {
                KeyValue("#", h.optInt("seq").toString())
                Text(h.optString("hash").take(32) + "…", style = Glass.type.caption, color = Glass.colors.textSecondary)
            }
        }
        Text(t("آخر تحديث ", "Updated ") + fmtTime(d.optLong("ts")), style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(4.dp))
    }
}

@Composable
private fun MapBars(title: String, emoji: E3, m: JSONObject?, color: Color) {
    val entries = m?.keys()?.asSequence()?.map { it to m.optInt(it) }?.sortedByDescending { it.second }?.toList().orEmpty()
    Panel(title, emoji) {
        if (entries.isEmpty()) Text("—", color = Glass.colors.textSecondary)
        val max = entries.maxOfOrNull { it.second } ?: 1
        entries.forEach { (k, v) -> Bar(k.uppercase(), v, max, color) }
    }
}
