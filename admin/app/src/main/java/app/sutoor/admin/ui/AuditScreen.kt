package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Emoji3D
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassCard
import kotlinx.coroutines.launch
import org.json.JSONObject

private val ROLLBACKABLE = setOf("config", "versions", "broadcasts", "memberships", "promos", "plus", "users")

/** Append-only, hash-chained audit log: who/when/why/before→after, chain verification, one-tap rollback. */
@Composable
fun AuditScreen() {
    val s = LocalState.current
    val scope = rememberCoroutineScope()
    val l = rememberLoad { s.backend.call("GET", "/admin/audit") }
    var sigStatus by remember { mutableStateOf<String?>(null) }
    val sigOkMsg = t("✓ كل تواقيع Ed25519 في السجل سليمة", "✓ All Ed25519 audit signatures verified")
    ScreenList {
        item {
            LoadView(l) { j ->
                val chain = j.optJSONObject("chain") ?: JSONObject()
                val ok = chain.optBoolean("ok")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassCard(Modifier.fillMaxWidth(), tint = statusColor(if (ok) "ok" else "broken").copy(alpha = 0.16f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Emoji3D(if (ok) E3.CheckMark else E3.Warning, 30.dp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (ok) t("سلسلة السجل سليمة", "Audit chain intact") else t("السلسلة مكسورة عند #", "Chain broken at #") + chain.optInt("brokenAt"), style = Glass.type.headline)
                                Text(t("${chain.optInt("count")} قيد · لا يمكن تعديل أو حذف أي قيد", "${chain.optInt("count")} entries · entries can't be edited or deleted"), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                            }
                            SmallButton(t("تحقق", "Verify")) {
                                scope.launch {
                                    sigStatus = runCatching {
                                        val v = s.backend.call("GET", "/admin/audit/verify")
                                        if (v.optBoolean("ok", true)) "$sigOkMsg (${v.optInt("verified", chain.optInt("count"))})" else errText(Exception(v.optString("error")))
                                    }.getOrElse { errText(it) }
                                }
                            }
                        }
                        sigStatus?.let { Text(it, style = Glass.type.caption, color = Glass.colors.accent, modifier = Modifier.padding(top = 6.dp)) }
                    }
                    j.optJSONArray("entries").objects().forEach { e -> AuditRow(e) }
                }
            }
        }
    }
}

@Composable
private fun AuditRow(e: JSONObject) {
    val s = LocalState.current
    var open by remember { mutableStateOf(false) }
    val seq = e.optInt("seq")
    val coll = e.str("coll")
    val canRollback = coll in ROLLBACKABLE && e.optString("action") != "user.delete"
    val tRb = t("التراجع عن القيد #$seq", "Roll back entry #$seq")
    val rbSum = t("يعيد الحالة السابقة ويضيف قيدًا جديدًا (لا يُمحى شيء).", "Restores the previous state and appends a new entry (nothing is erased).")
    GlassCard(Modifier.fillMaxWidth(), onClick = { open = !open }, padding = androidx.compose.foundation.layout.PaddingValues(12.dp), elevation = 3.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("#$seq", style = Glass.type.headline, color = Glass.colors.accent)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(e.optString("action") + (if (coll.isNotEmpty()) " · $coll/${e.str("docId")}" else ""), style = Glass.type.subhead, maxLines = 1)
                Text(e.optString("actor") + " · " + fmtTime(e.optLong("ts")), style = Glass.type.caption, color = Glass.colors.textSecondary, maxLines = 1)
            }
            if (!e.isNull("ref")) Pill("↩ #" + e.optInt("ref"), statusColor("warn"))
        }
        Text("“" + e.optString("reason") + "”", style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(top = 4.dp))
        if (open) {
            Text(t("قبل", "Before"), style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(top = 6.dp))
            Text(e.optJSONObject("before")?.toString(2)?.take(1500) ?: "∅", style = Glass.type.caption)
            Text(t("بعد", "After"), style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(top = 6.dp))
            Text(e.optJSONObject("after")?.toString(2)?.take(1500) ?: "∅", style = Glass.type.caption)
            Text("hash " + e.optString("hash").take(24) + "… ← " + e.optString("prev").take(12) + "…", style = Glass.type.caption, color = Glass.colors.textTertiary, modifier = Modifier.padding(top = 4.dp))
            if (canRollback) Row(Modifier.padding(top = 8.dp)) {
                SmallButton(t("تراجع", "Roll back"), prominent = true) {
                    s.change(tRb, rbSum) { r, at -> s.backend.call("POST", "/admin/audit/$seq/rollback", JSONObject(), r, at); null }
                }
            }
        }
    }
}
