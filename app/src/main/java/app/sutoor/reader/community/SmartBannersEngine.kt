package app.sutoor.reader.community

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import app.sutoor.reader.R
import app.sutoor.reader.ui.glass.Glass
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Sutoor Smart Banners (200+ Contextual Milestones & Reading Prompts) + Smart Notification Center.
 * Clean, realistic, non-intrusive banners that appear naturally when the user finishes a book,
 * hits a reading milestone, saves a quote, switches formats, or receives a friend/book alert.
 */
data class SmartBanner(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
)

data class SmartNotification(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val kind: String, // "book" | "message" | "friend" | "milestone" | "safety" | "system"
    val createdAt: Long = System.currentTimeMillis(),
    val read: Boolean = false,
)

object SmartBannersEngine {
    private val _currentBanner = MutableStateFlow<SmartBanner?>(null)
    val currentBanner: StateFlow<SmartBanner?> = _currentBanner

    /** 200 distinct realistic contextual events across reading, library, study, eye-health, formats, and community. */
    val catalog200: List<Pair<String, String>> by lazy { buildCatalog200() }

    private fun buildCatalog200(): List<Pair<String, String>> {
        val list = ArrayList<Pair<String, String>>(210)
        // 1..30 Book completion & milestone banners
        val finishMsgs = listOf(
            "أنهيت كتاباً جديداً" to "تم تسجيل إتمام الكتاب في سجل قراءتك وتحديث إحصاءاتك.",
            "بداية موفّقة" to "أول خطوة نحو عادة قراءة يومية ثابتة.",
            "نصف الطريق" to "وصلت إلى 50% من هذا الكتاب — واصل بنفس الوتيرة.",
            "الربع الأخير" to "لم يتبقَّ سوى 25% لإنهاء هذا الكتاب بالكامل.",
            "قارئ مثابر" to "أتممت 3 جلسات قراءة متتالية دون انقطاع.",
            "خاتمة ممتازة" to "يمكنك الآن تقييم الكتاب أو مشاركته مع أصدقائك في المجتمع.",
            "مكتبة متنامية" to "مكتبتك باتت أكثر تنظيماً وتنوعاً.",
            "لحظة هدوء" to "دقائق القراءة المسائية تمنح الذهن صفاءً قبل النوم.",
            "قراءة الفجر" to "بداية اليوم بالمعرفة تصنع فرقاً واضحاً في التركيز.",
            "دفتر الاقتباسات" to "تم حفظ اقتباسك مع موضع الصفحة للرجوع السريع.",
        )
        list.addAll(finishMsgs)
        // 11..40 Page milestones (10 to 3000 pages)
        listOf(10, 25, 50, 75, 100, 150, 200, 250, 300, 400, 500, 600, 750, 900, 1000, 1250, 1500, 2000, 2500, 3000,
            3500, 4000, 5000, 6000, 7500, 10000, 12000, 15000, 20000, 25000).forEach { p ->
            list += "إنجاز $p صفحة" to "بلغ مجموع ما قرأته $p صفحة — استمر في بناء مكتبتك المعرفية."
        }
        // 41..65 Streak milestones (days)
        listOf(2, 3, 5, 7, 10, 14, 21, 30, 45, 60, 75, 90, 100, 120, 150, 180, 200, 240, 270, 300, 330, 365, 500, 730, 1000).forEach { d ->
            list += "سلسلة قراءة: $d يوماً" to "حافظت على وتيرة القراءة لمدة $d يوماً متتالياً."
        }
        // 66..95 Book count milestones
        listOf(1, 2, 3, 5, 7, 10, 12, 15, 20, 25, 30, 35, 40, 50, 60, 70, 75, 80, 90, 100, 125, 150, 200, 250, 300, 400, 500, 750, 1000, 1500).forEach { b ->
            list += "مكتبة تضم $b كتاباً" to "كل ملفاتك منظّمة وقابلة للبحث السريع بلمسة واحدة."
        }
        // 96..135 Format mastery banners (40 formats)
        listOf("EPUB", "PDF", "MOBI", "AZW3", "FB2", "FB3", "CBZ", "CBR", "CB7", "DJVU",
            "DOCX", "DOC", "ODT", "RTF", "PPTX", "XLSX", "ODS", "ODP", "CSV", "TSV",
            "TXT", "MD", "HTML", "MHTML", "CHM", "JSON", "XML", "YAML", "TOML", "TEX",
            "ORG", "SRT", "VTT", "KT", "PY", "JS", "SQL", "LOG", "PNG", "WEBP").forEach { fmt ->
            list += "فتح صيغة $fmt بنجاح" to "يدعم سطور صيغة $fmt بالكامل مع التظليل والبحث وتنسيق القراءة."
        }
        // 136..165 Study, Productivity & Eye-Health tips
        val tips = listOf(
            "قاعدة 20-20-20 لصحة العين" to "أرح عينيك 20 ثانية بالنظر لهدف بعيد كل 20 دقيقة قراءة.",
            "وضع الحبر الإلكتروني (E-Ink)" to "فعّله من الإعدادات لتقليل الحركة ورفع تباين النص.",
            "تصدير ملاحظات Obsidian وNotion" to "صدّر كل اقتباساتك كملفات Markdown منظمة من الإعدادات.",
            "بطاقات الاستذكار SM-2" to "حوّل أهم اقتباساتك إلى بطاقات مراجعة متباعدة من الإعدادات.",
            "القراءة البيونية المتصلة" to "تقوّي سرعة التقاط الكلمات العربية والإنجليزية دون تقطيع الحروف.",
            "مسرح القراءة السريعة RSVP" to "اضبط سرعتك بين 150 و900 كلمة/دقيقة لمراجعة الفصول بسرعة.",
            "كبسولة الزمن للكتاب" to "اكتب ملاحظة لنفسك تُفتح تلقائياً عند بلوغك 100% من الكتاب.",
            "التوثيق الأكاديمي الفوري" to "انسخ توثيق الكتاب بصيغ APA أو MLA أو Chicago أو BibTeX.",
            "أين كنت؟ (ملخص بلا حرق)" to "يعرض لك آخر اقتباساتك وموضعك دون كشف الأحداث القادمة.",
            "مازج الأصوات المحيطية" to "امزج صوت المطر والضوضاء البنية للتركيز العميق بلا إنترنت.",
            "اختبارات الفهم الفورية" to "اختبر ذاكرتك تلقائياً بأسئلة مستخرجة من اقتباساتك.",
            "خريطة الشخصيات والمفاهيم" to "تعرّف على أكثر المصطلحات والشخصيات تكراراً في النص.",
            "تخصيص خط لكل كتاب" to "يحفظ سطور إعدادات الخط والهوامش لكل كتاب بشكل مستقل.",
            "القراءة الصوتية في الخلفية" to "استمع لكتبك أثناء التنقل مع مؤقّت نوم تلقائي.",
            "التعرّف الضوئي OCR" to "استخرج النص العربي والإنجليزي من صفحات PDF المصوّرة.",
            "الرف الخاص المقفل بالبصمة" to "احمِ كتبك ومستنداتك الشخصية بالمصادقة الحيوية.",
            "النقل عبر Wi-Fi المحلي" to "انقل كتبك من الكمبيوتر إلى سطور مباشرة عبر المتصفح.",
            "مكتبات OPDS المجانية" to "حمّل آلاف الكتب المفتوحة مباشرة إلى مكتبتك.",
            "البحث العربي الذكي" to "يبحث في الكتب بتجاهل التشكيل وتوحيد الهمزات تلقائياً.",
            "دعم تقليب البلوتوث" to "استخدم أزرار الصوت أو قلاب البلوتوث لتقليب الصفحات.",
            "النسخ الاحتياطي التلقائي" to "حافظ على مكتبتك واقتباساتك محمية دائماً.",
            "مشاركة قوائم القراءة بـ QR" to "شارك قائمتك المفضلة مع أصدقائك عبر رمز QR فوري.",
            "36 ثيماً مريحاً للعين" to "كل ثيمات سطور متوافقة مع معيار التباين العالمي WCAG-AA.",
            "وضع المصحف المحترم" to "واجهة هادئة مخصصة لتلاوة القرآن الكريم بلا مشتّتات.",
            "وضع الأطفال الآمن" to "يمنع حذف الملفات ويقفل الإعدادات لتجربة قراءة آمنة.",
            "ثيمات موسمية تلقائية" to "تتبدّل بهدوء في رمضان والعيد والشتاء ويمكن إيقافها.",
            "تظليل مريح لعمى الألوان" to "لوحة ألوان بديلة واضحة في إعدادات القراءة.",
            "حواشي منبثقة فورية" to "اقرأ الهامش في نافذة سريعة دون مغادرة الصفحة.",
            "سجل الصفحات والدبابيس" to "تنقّل ذهاباً وإياباً بين مواضعك المثبّتة بلمسة.",
            "تحكم السطوع بالسحب" to "اسحب على حافة الشاشة لضبط إضاءة القراءة الليلية بدقة.",
        )
        list.addAll(tips)
        // 166..205 Community, Security & Social Milestones
        val social = listOf(
            "مرحباً في مجتمع سطور" to "معرّفك الفريد STR جاهز للتواصل وتبادل الكتب.",
            "تشفير AES-256-GCM نشط" to "محادثاتك الخاصة مشفّرة بالكامل ولا يطّلع عليها أحد.",
            "إرسال كتاب لصديق" to "يمكنك إرسال أي كتاب من مكتبتك مباشرة لمكتبة صديقك.",
            "كتاب جديد في واردك" to "اضغط تحميل لإضافة الكتاب فوراً إلى مكتبتك المحلية.",
            "طلب صداقة جديد" to "راجع قائمة الأصدقاء لقبول الدعوة والبدء بالنقاش.",
            "غرف النقاش الأدبية" to "انضم لنقاشات الكتب والروايات والتقنية مع قرّاء متصلين.",
            "حالتك الجديدة منشورة" to "تبقى حالتك متاحة لأصدقائك لمدة 24 ساعة.",
            "تم تحديث صورة ملفك" to "تم فحص الصورة أمنياً وحفظها بنجاح.",
            "تم تحديث غلاف ملفك" to "ملفك الشخصي بات يعكس ذوقك القرائي.",
            "درع الرقابة التلقائية نشط" to "يتم فحص النصوص والصور والفيديوهات محلياً قبل النشر.",
            "بصمة التوقيع سليمة" to "تحققنا من سلامة التطبيق وعدم التلاعب به.",
            "درع منع التصوير متاح" to "يمكنك تفعيل FLAG_SECURE من إعدادات الأمان.",
            "مزامنة السيرفر متصلة" to "تم التحقق من الاتصال بخادم سطور المباشر.",
            "ملخص أسبوعي جاهز" to "اطّلع على ساعات قراءتك وتقدمك الأسبوعي.",
            "اقتباس اليوم" to "افتح قائمة الاقتباسات لاستكشاف فكرة يومية جديدة.",
            "تحدي 15 دقيقة يومياً" to "ربع ساعة يومياً تعادل أكثر من 18 كتاباً في السنة.",
            "تنظيم بالسلاسل والمؤلفين" to "استخدم أقسام السلاسل والمجموعات لفرز مكتبتك.",
            "ملاحظة جديدة محفوظة" to "كل ملاحظاتك مفهرسة وقابلة للبحث الفوري.",
            "قارئ منظم" to "أضفت كتاباً إلى مجموعتك المخصصة.",
            "مفضلة القارئ" to "أضفت كتاباً إلى قائمة المفضلة للوصول السريع.",
            "قائمة القراءة لاحقاً" to "تمت جدولة الكتاب في قائمة القراءة المستقبلية.",
            "تقدم سريع" to "تجاوزت 10% من الكتاب في جلستك الأولى.",
            "تعمّق في القراءة" to "تجاوزت 25% من الكتاب — واصل التركيز.",
            "قرب النهاية" to "تجاوزت 80% من الكتاب — بضع فصول متبقية.",
            "مراجعة سريعة" to "أضف مراجعة شخصية وتقييماً بالنجوم بعد إنهاء الكتاب.",
            "تحديث سجل القراءة" to "تم حفظ آخر موضع بدقة لتكمل من نفس السطر.",
            "ترشيح صديق" to "شارك أفضل كتاب قرأته هذا الشهر في غرفة الترشيحات.",
            "قراءة متعددة اللغات" to "يدعم سطور 17 لغة واجهة وترجمة فورية داخل النص.",
            "بحث بدون إنترنت" to "يعمل البحث داخل الكتب والمكتبة بالكامل على جهازك.",
            "خصوصيتك أولاً" to "عناوين كتبك ومحتواها تبقى على جهازك ولا تُشارك أبداً.",
            "تقييم الأمان مرتفع" to "إعدادات التشفير وحماية الجهاز مفعّلة بالكامل.",
            "أرشفة ذكية" to "يمكنك نقل الكتب المكررة أو المنتهية لسلة المهملات بأمان.",
            "توفير المساحة" to "تُحفظ ملفات التحويل المؤقتة بذكاء دون إهدار الذاكرة.",
            "دعم الكتب المصورة" to "اقرأ CBZ وCBR وCB7 بتقليب سلس وتكبير واضح.",
            "قارئ الأكواد والمستندات" to "افتح ملفات البرمجة والبيانات مع ترقيم الأسطر.",
            "دعم ملفات الترجمة SRT/VTT" to "تصفّح نصوص المحاضرات والأفلام المترجمة بسهولة.",
            "دعم العروض والجداول" to "افتح PPTX وXLSX وCSV كصفحات منظمة داخل سطور.",
            "تزامن مع لوحة سطور" to "يستقبل التطبيق التحديثات والإعدادات مباشرة من الخادم.",
            "دعوة صديق بالمعرّف" to "شارك معرّفك STR ليضيفك أصدقاؤك فوراً.",
            "إنجاز المجتمع" to "مساهمتك في غرف النقاش تُثري تجربة القرّاء الآخرين.",
        )
        list.addAll(social)
        return list
    }

    fun show(title: String, subtitle: String, category: String = "reading") {
        _currentBanner.value = SmartBanner(UUID.randomUUID().toString(), title, subtitle, category)
    }

    fun showByIndex(index: Int) {
        val (t, s) = catalog200[kotlin.math.abs(index) % catalog200.size]
        show(t, s, "milestone")
    }

    fun showRandomMilestone(seed: Int = (System.currentTimeMillis() / 1000L).toInt()) {
        val scenarios = app.sutoor.reader.v2.CelebrationsCatalog700.all
        if (scenarios.isNotEmpty()) {
            val sc = scenarios[kotlin.math.abs(seed) % scenarios.size]
            show(sc.title, sc.subtitle, sc.category)
        } else {
            val (t, s) = catalog200[kotlin.math.abs(seed) % catalog200.size]
            show(t, s, "tip")
        }
    }

    fun dismiss() {
        _currentBanner.value = null
    }
}

object SmartNotificationCenter {
    private const val PREFS = "sutoor_smart_notifs_v21"
    private const val KEY_LIST = "notifs_json"
    private const val CHANNEL_ID = "sutoor_community_notifs"

    private val _items = MutableStateFlow<List<SmartNotification>>(emptyList())
    val items: StateFlow<List<SmartNotification>> = _items

    val unreadCount: Int get() = _items.value.count { !it.read }

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val raw = p(ctx).getString(KEY_LIST, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            _items.value = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { o ->
                SmartNotification(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    kind = o.optString("kind", "system"),
                    createdAt = o.optLong("at", System.currentTimeMillis()),
                    read = o.optBoolean("read", false),
                )
            }
        }
    }

    fun push(ctx: Context, title: String, body: String, kind: String = "system", showBanner: Boolean = true, systemNotify: Boolean = false) {
        val n = SmartNotification(title = title, body = body, kind = kind)
        val updated = (listOf(n) + _items.value).take(80)
        save(ctx, updated)
        if (showBanner) SmartBannersEngine.show(title, body, kind)
        if (systemNotify) postAndroidNotification(ctx, n)
    }

    fun markAllRead(ctx: Context) {
        save(ctx, _items.value.map { it.copy(read = true) })
    }

    private fun save(ctx: Context, list: List<SmartNotification>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(JSONObject().put("id", n.id).put("title", n.title).put("body", n.body).put("kind", n.kind).put("at", n.createdAt).put("read", n.read))
        }
        p(ctx).edit().putString(KEY_LIST, arr.toString()).apply()
    }

    private fun postAndroidNotification(ctx: Context, n: SmartNotification) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "إشعارات سطور الذكية", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(n.title)
                .setContentText(n.body)
                .setAutoCancel(true)
                .build()
            nm.notify(n.id.hashCode(), notif)
        }
    }
}

/** Calm, realistic top notification banner host (replaces flashy confetti dialogs for everyday events). */
@Composable
fun SmartBannerHost() {
    val banner by SmartBannersEngine.currentBanner.collectAsState()
    val c = Glass.colors
    LaunchedEffect(banner?.id) {
        if (banner != null) {
            delay(4200)
            SmartBannersEngine.dismiss()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = banner != null,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val b = banner ?: return@AnimatedVisibility
            Row(
                Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.tintStrong)
                    .border(0.8.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .clickable { SmartBannersEngine.dismiss() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Notifications, null, tint = c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = Glass.type.headline, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(b.subtitle, style = Glass.type.footnote, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.Close, null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
