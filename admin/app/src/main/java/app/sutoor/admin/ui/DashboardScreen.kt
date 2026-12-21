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

/**
 * Real Live Cloudflare Telemetry Dashboard (ZERO demo numbers, ZERO fake Plus/Agent clutter).
 * Every metric is read live from `https://sutoor-control.sutoor.workers.dev/admin/dashboard`.
 */
@Composable
fun DashboardScreen(onOpenTab: (Int) -> Unit) {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/dashboard") }
    ScreenList {
        item {
            LoadView(load) { d -> DashboardBody(d, onOpenTab) }
        }
    }
}

@Composable
private fun DashboardBody(d: JSONObject, onOpenTab: (Int) -> Unit) {
    val aiReady = d.optBoolean("workersAiReady", true)
    val aiModel = d.optString("aiModel", "@cf/meta/llama-3.3-70b-instruct-fp8-fast").substringAfterLast('/')
    val openReports = d.optInt("openReports", 0)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassCard(Modifier.fillMaxWidth(), tint = Glass.colors.accent.copy(alpha = 0.16f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Emoji3D(E3.HighVoltage, 30.dp); Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t("خادم سطور الحي متصل الآن", "Sutoor Live Server Online"), style = Glass.type.headline)
                    Text(
                        t("Cloudflare Workers + SQLite DO · الذكاء الاصطناعي: ", "Cloudflare Workers + SQLite DO · Workers AI: ") +
                            if (aiReady) aiModel else t("غير مفعّل", "off"),
                        style = Glass.type.caption, color = Glass.colors.textSecondary,
                    )
                }
                Pill("v4.0 LIVE", Color(0xFF2ECC71))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(t("متصلون بالمجتمع الآن", "Online readers now"), d.optInt("onlineReaders").toString(), E3.Sun, Modifier.weight(1f))
            StatTile(t("أعضاء المجتمع المسجلون", "Registered members"), d.optInt("communityMembers").toString(), E3.SmilingFace, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(t("نشطون اليوم (DAU)", "Daily active"), d.optInt("dau").toString(), E3.Calendar, Modifier.weight(1f))
            StatTile(t("نشطون هذا الأسبوع", "Weekly active"), d.optInt("wau").toString(), E3.BarChart, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(t("بلاغات الرقابة المفتوحة", "Open safety reports"), openReports.toString(), E3.Warning, Modifier.weight(1f), sub = if (openReports > 0) t("تحتاج مراجعتك", "needs review") else t("لا توجد مخالفات", "all clean"))
            StatTile(t("كتب متبادلة وغرف حية", "Shared books / rooms"), "${d.optInt("sharedBooks")} / ${d.optInt("roomsCount", 4)}", E3.Books, Modifier.weight(1f))
        }

        // Quick Real Action Shortcuts
        Panel(t("اختصارات التحكم الحقيقي الفوري", "Real live control shortcuts"), E3.Gear) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton(t("الصيانة والميزات", "Flags & Maint"), prominent = true) { onOpenTab(1) }
                SmallButton(t("المجتمع والرقابة", "Community")) { onOpenTab(2) }
                SmallButton(t("إرسال إشعار", "Push alert")) { onOpenTab(3) }
            }
        }

        Panel(t("حصة الخادم المجاني اليوم", "Cloudflare free-tier quota"), E3.Cloud) {
            val req = d.optInt("requestsToday")
            Text(t("الطلبات اليوم: $req من 100,000", "Requests today: $req of 100,000"), style = Glass.type.subhead)
            Spacer(Modifier.height(6.dp))
            GlassProgress((req / 100_000f).coerceIn(0f, 1f), Modifier.fillMaxWidth(), height = 8.dp)
            Spacer(Modifier.height(6.dp))
            KeyValue(t("وضع الصيانة في سطور", "Maintenance mode"), if (d.optBoolean("maintenance")) t("مُفعّل حالياً", "ACTIVE") else t("متوقف (يعمل طبيعي)", "OFF (Normal)"))
            KeyValue(t("محرك الذكاء الاصطناعي", "Workers AI engine"), if (aiReady) t("يعمل مجاناً ✓", "Active ✓") else t("معطّل", "Off"))
            KeyValue(t("أخطاء الفتح اليوم", "Open failures today"), d.optInt("crashesToday").toString())
        }

        val byV = d.optJSONArray("byVersion").objects()
        if (byV.isNotEmpty()) {
            Panel(t("التثبيتات حسب الإصدار اليوم", "Installs by version today"), E3.MobilePhone) {
                val max = byV.maxOfOrNull { it.optInt("n") } ?: 1
                byV.forEach { Bar("v" + it.optInt("vc"), it.optInt("n"), max) }
            }
        }
        MapBars(t("استخدام الذكاء الاصطناعي اليوم", "Live AI usage today"), E3.Sparkles, d.optJSONObject("ai"), Glass.colors.accent)
        MapBars(t("الصيغ المفتوحة اليوم", "Formats opened today"), E3.Books, d.optJSONObject("opens"), Glass.colors.accent2)
        d.optJSONObject("auditHead")?.let { h ->
            Panel(t("سلسلة سجل التدقيق (SHA-256)", "Audit chain head"), E3.Ledger) {
                KeyValue("#", h.optInt("seq").toString())
                Text(h.optString("hash").take(32) + "…", style = Glass.type.caption, color = Glass.colors.textSecondary)
            }
        }
        Text(t("آخر تحديث مباشر: ", "Live updated: ") + fmtTime(d.optLong("ts")), style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(4.dp))
    }
}

@Composable
private fun MapBars(title: String, emoji: E3, m: JSONObject?, color: Color) {
    val entries = m?.keys()?.asSequence()?.map { it to m.optInt(it) }?.sortedByDescending { it.second }?.toList().orEmpty()
    if (entries.isEmpty()) return
    Panel(title, emoji) {
        val max = entries.maxOfOrNull { it.second } ?: 1
        entries.forEach { (k, v) -> Bar(k.uppercase(), v, max, color) }
    }
}
