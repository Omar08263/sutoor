package app.sutoor.admin.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.sutoor.admin.ui.glass.E3
import app.sutoor.admin.ui.glass.Glass
import app.sutoor.admin.ui.glass.GlassListRow

/** One entry of the Tools hub (the screens that don't deserve a bottom tab). */
data class Tool(val id: String, val ar: String, val en: String, val subAr: String, val subEn: String, val emoji: E3, val feature: Int)

val TOOLS = listOf(
    Tool("community", "المجتمع والرقابة التلقائية", "Community & Moderation", "مراجعة المخالفات التلقائية، حظر/كتم الأعضاء، وإدارة الغرف", "Review NSFW/abuse strikes, ban/mute members & manage rooms", E3.Locked, 208),
    Tool("notifications", "الإشعارات الذكية", "Smart Notifications", "إرسال إشعارات فورية لجميع المستخدمين أو لمعرّف STR محدد", "Dispatch smart notifications to all readers or one STR-ID", E3.Bell, 209),
    Tool("team", "الفريق والرتب", "Team & roles", "المالك + 5 رتب ودعوات الأجهزة والصلاحيات", "Owner + 5 roles, device invites & grants", E3.Crown, 201),
    Tool("approvals", "الموافقات الثنائية", "Two-person approvals", "اعتماد أو رفض الإجراءات الحساسة", "Approve or reject sensitive actions", E3.Key, 202),
    Tool("content", "المحتوى اليومي", "Daily content", "اقتباس اليوم والمحتوى المتزامن مع سطور", "Quote of the day synced with Sutoor", E3.Scroll, 203),
    Tool("showcase", "جولة الجديد v2.0", "v2.0 Showcase", "تحكم بشاشة البداية المصوّرة ومحتوى التحديث", "Manage illustrated v2.0 welcome slides", E3.Sparkles, 204),
    Tool("security", "حصن الأمان والدرع", "Security Fortress", "سياسات التشفير AES-256 وفرض درع الشاشة", "E2E enforcement, screen shield & integrity", E3.Locked, 205),
    Tool("messenger", "حسابات Google والتراسل", "Google & E2E Relay", "مراقبة الحسابات وإرسال رسالة رسمية مشفّرة", "Connected Google accounts & E2E relay", E3.Cloud, 206),
    Tool("celebrations", "استوديو الاحتفالات", "Celebrations Studio", "دفع احتفالات وحِكم وأوسمة مباشرة لسطور", "Push live milestones & wisdom to Sutoor", E3.PartyPopper, 207),
    Tool("overrides", "استثناءات المفاتيح", "Flag overrides", "أوقف ميزة لإصدار أو فئة فقط", "Turn a feature off for one version or tier", E3.Label, 162),
    Tool("crashes", "تحليل الأعطال", "Crash analysis", "الصيغة × الإصدار × أندرويد × الطراز", "Format × version × Android × model", E3.Magnifier, 180),
    Tool("experiments", "تجارب A/B", "A/B experiments", "نِسب وإيقاف تلقائي عند الأخطاء", "Splits with auto-stop on errors", E3.Bullseye, 183),
    Tool("packs", "ناشر الحزم", "Pack publisher", "قواميس وخطوط وOCR بتوقيع الـmanifest", "Dictionaries, fonts, OCR — signed manifest", E3.Package, 182),
    Tool("whatsnew", "ما الجديد", "What's new", "سجل تغييرات معرّب لكل إصدار", "Localised changelog per version", E3.Sparkles, 197),
    Tool("translate", "وكيل التعريب", "Localisation agent", "ترجمة الرسائل وسجل التغييرات إلى 17 لغة", "Translate messages & changelogs to 17 languages", E3.Globe, 185),
    Tool("i18n", "تغطية الترجمات", "Translation coverage", "نسبة اكتمال كل لغة من CI", "Completeness per language from CI", E3.SpeechBalloon, 184),
    Tool("support", "صندوق الدعم", "Support inbox", "ملاحظات المستخدمين بلا محتوى كتب", "User feedback, never book content", E3.InboxTray, 195),
    Tool("prices", "الأسعار والتجربة", "Prices & trial", "عرض فقط حتى تُعتمد الفوترة", "Display only until billing is approved", E3.Gem, 170),
    Tool("alerts", "تنبيهات الهاتف", "Phone alerts", "فحص موقّع كل 15 دقيقة بلا FCM", "Signed check every 15 min, no FCM", E3.AlarmClock, 186),
    Tool("export", "تصدير موقّع", "Signed export", "تقارير وسجل CSV/JSON بتوقيع الجهاز", "Reports & audit as signed CSV/JSON", E3.PageFacingUp, 181),
    Tool("backup", "نسخة الخادم الاحتياطية", "Server backup", "لقطة JSON موقّعة على هذا الهاتف", "Signed JSON snapshot on this phone", E3.Folder, 200),
)

@Composable
fun toolTitle(id: String): String {
    val tool = TOOLS.firstOrNull { it.id == id } ?: return t("الأدوات", "Tools")
    return t(tool.ar, tool.en)
}

/** Tools hub (id == null) or one tool. */
@Composable
fun ToolsHost(id: String?, onOpen: (String?) -> Unit) {
    if (id == null) ToolsHub(onOpen) else ToolScreen(id)
}

@Composable
private fun ToolsHub(onOpen: (String?) -> Unit) {
    ScreenList {
        item { SectionTitle(t("أدوات التحكم", "Control tools"), E3.Package) }
        TOOLS.forEach { tool ->
            item(tool.id) {
                GlassListRow(t(tool.ar, tool.en), subtitle = t(tool.subAr, tool.subEn), emoji = tool.emoji, onClick = { onOpen(tool.id) },
                    trailing = { Text("#${tool.feature}", style = Glass.type.caption, color = Glass.colors.textSecondary) })
            }
        }
    }
}

@Composable
fun ToolScreen(id: String) {
    when (id) {
        "community" -> CommunityModerationTool()
        "notifications" -> SmartNotificationsTool()
        "team" -> TeamRolesTool()
        "approvals" -> ApprovalsTool()
        "content" -> DailyContentTool()
        "showcase" -> ShowcaseTool()
        "security" -> SecurityFortressTool()
        "messenger" -> MessengerRelayTool()
        "celebrations" -> CelebrationsStudioTool()
        "overrides" -> OverridesTool()
        "crashes" -> CrashesTool()
        "experiments" -> ExperimentsTool()
        "packs" -> PacksTool()
        "whatsnew" -> WhatsNewTool()
        "translate" -> TranslateTool()
        "i18n" -> CoverageTool()
        "support" -> SupportTool()
        "prices" -> PricesTool()
        "alerts" -> AlertsTool()
        "export" -> ExportTool()
        "backup" -> BackupTool()
        else -> ScreenList { item { Panel(toolTitle(id), E3.Hourglass) { Text(t("قيد الإنشاء", "Coming up"), style = Glass.type.callout) } } }
    }
}
