package app.sutoor.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassListRow
import org.json.JSONObject

/**
 * Tab 2 of Sutoor Panel v4.0 — 100% REAL Live Community, Moderation & Discussion Rooms Control.
 * Controls real registered users, real automated moderation reports, and real discussion rooms on Cloudflare.
 */
@Composable
fun CommunityLiveScreen() {
    val s = LocalState.current
    val load = rememberLoad { s.backend.call("GET", "/admin/community/overview") }
    var roomName by remember { mutableStateOf("") }
    var roomTopic by remember { mutableStateOf("") }
    val tMod = t("إجراء رقابة مباشر", "Live moderation action")
    val tRoom = t("إنشاء غرفة نقاش رسمية", "Create official room")
    val tDelMsg = t("حذف رسالة من غرفة", "Delete room message")

    ScreenList {
        item {
            LoadView(load) { j ->
                val members = j.optJSONArray("members").objects()
                val reports = j.optJSONArray("reports").objects()
                val rooms = j.optJSONArray("rooms").objects()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Panel(t("ملخص المجتمع الحي", "Live community overview"), E3.Cloud) {
                        KeyValue(t("الأعضاء المسجلون", "Registered members"), j.optInt("membersCount").toString())
                        KeyValue(t("البلاغات المفتوحة", "Open reports"), j.optInt("openReportsCount").toString())
                        KeyValue(t("الكتب المتبادلة", "Shared books"), j.optInt("sharedBooksCount").toString())
                        KeyValue(t("غرف النقاش الحية", "Live discussion rooms"), rooms.size.toString())
                    }

                    SectionTitle(t("بلاغات محرك الرقابة التلقائية", "Automated safety reports"), E3.Warning)
                    if (reports.isEmpty()) {
                        Panel(t("لا توجد مخالفات مسجلة", "No violations"), E3.CheckMark) {
                            Text(t("المجتمع نظيف بالكامل ولا توجد بلاغات مفتوحة.", "Community is clean with zero open reports."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                        }
                    } else {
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
                                KeyValue(t("المخالفات", "Strikes"), rep.optInt("strikeCount", 1).toString())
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
                                        SmallButton(t("تجاهل/رفع", "Dismiss")) {
                                            s.change(tMod, "unban $uid") { r, at ->
                                                s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("reportId", rid).put("op", "unban"), r, at); null
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionTitle(t("الأعضاء المسجلون (${members.size})", "Registered readers (${members.size})"), E3.SmilingFace)
                    if (members.isEmpty()) {
                        Panel(t("لا يوجد أعضاء مسجلون بعد", "No members yet"), E3.Bell) {
                            Text(t("بمجرد تسجيل الدخول في «مجتمع سطور» من تطبيق سطور سيظهر الأعضاء الحقيقيون هنا فوراً.", "Once readers sign in inside Sutoor Community, real members appear here instantly."), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                        }
                    } else {
                        members.forEach { m ->
                            val uid = m.optString("userId")
                            val banned = m.optBoolean("banned", false)
                            val muted = m.optLong("mutedUntil", 0L) > System.currentTimeMillis()
                            Panel(
                                title = "${m.optString("displayName", uid)} ($uid)",
                                emoji = if (banned) E3.CrossMark else E3.SmilingFace,
                                trailing = { Pill(if (banned) t("محظور", "banned") else if (muted) t("مكتوم", "muted") else t("نشط", "active"), statusColor(if (banned) "block" else "ok")) },
                            ) {
                                KeyValue(t("البريد", "Email"), m.str("email"))
                                KeyValue(t("آخر ظهور", "Last seen"), fmtTime(m.optLong("lastSeen")))
                                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!banned) {
                                        SmallButton(t("كتم 24 ساعة", "Mute 24h")) {
                                            s.change(tMod, "mute $uid") { r, at -> s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("op", "mute"), r, at); null }
                                        }
                                        SmallButton(t("حظر", "Ban")) {
                                            s.change(tMod, "ban $uid") { r, at -> s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("op", "ban"), r, at); null }
                                        }
                                    } else {
                                        SmallButton(t("فك الحظر", "Unban"), prominent = true) {
                                            s.change(tMod, "unban $uid") { r, at -> s.backend.call("POST", "/admin/community/moderate", JSONObject().put("userId", uid).put("op", "unban"), r, at); null }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionTitle(t("إدارة غرف النقاش الحية", "Manage live discussion rooms"), E3.SpeechBalloon)
                    Panel(t("إنشاء غرفة نقاش جديدة", "Create new discussion room"), E3.Sparkles) {
                        GlassField(roomName, { roomName = it.take(60) }, t("اسم الغرفة", "Room name"))
                        GlassField(roomTopic, { roomTopic = it.take(140) }, t("وصف وموضوع الغرفة", "Room topic"))
                        SmallButton(t("إنشاء الغرفة فوراً", "Create room live"), prominent = true, enabled = roomName.trim().length >= 2) {
                            val n = roomName.trim(); val tp = roomTopic.trim()
                            s.change(tRoom, n) { r, at ->
                                s.backend.call("POST", "/admin/community/rooms", JSONObject().put("name", n).put("topic", tp), r, at)
                                roomName = ""; roomTopic = ""
                                t2(s, "تم إنشاء الغرفة على الخادم ✓", "Room created live ✓")
                            }
                        }
                    }
                    rooms.forEach { rm ->
                        val msgs = rm.optJSONArray("messages").objects()
                        Panel(rm.optString("name"), E3.SpeechBalloon, trailing = { Pill("${msgs.size} " + t("رسالة", "msgs"), Glass.colors.accent) }) {
                            Text(rm.optString("topic"), style = Glass.type.footnote, color = Glass.colors.textSecondary)
                            msgs.takeLast(5).forEach { msg ->
                                val mid = msg.optString("id")
                                GlassListRow(
                                    title = "${msg.optString("authorName")} (${msg.optString("authorId")})",
                                    subtitle = msg.optString("text"),
                                    emoji = E3.Memo,
                                    trailing = {
                                        SmallButton(t("حذف", "Del")) {
                                            s.change(tDelMsg, mid) { r, at -> s.backend.call("DELETE", "/admin/community/messages/$mid", null, r, at); null }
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
}
