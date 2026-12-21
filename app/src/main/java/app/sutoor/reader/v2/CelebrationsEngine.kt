package app.sutoor.reader.v2

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.data.Book
import app.sutoor.reader.surprises.GlassConfetti
import app.sutoor.reader.ui.glass.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Calendar

/**
 * Sutoor v2.0 Ultra — Delight, Milestone & Celebration Engine.
 *
 * Powers illustrated celebrations (book finish + Time Capsule unlock, streak badges, growing Reading Garden,
 * time-of-day art cards, 50+ literary wisdom sparks, and achievement milestones) using bundled `art_*.webp`.
 */
data class CelebrationEvent(
    val id: String,
    val title: String,
    val body: String,
    val artRes: Int,
    val badge: String,
    val confetti: Boolean = true,
    val capsuleNote: String? = null,
)

data class AchievementItem(
    val id: String,
    val title: String,
    val desc: String,
    val artRes: Int,
    val unlocked: Boolean,
    val progressText: String,
)

object CelebrationsEngine {
    private val _active = MutableStateFlow<CelebrationEvent?>(null)
    val active: StateFlow<CelebrationEvent?> = _active

    val wisdomQuotes: List<Pair<String, String>> = listOf(
        "الكتاب نافذةٌ تُطلّ منها على ألفِ عمرٍ دون أن تغادر مقعدك." to "حكمة سطور",
        "القراءة تُهذّب العقل كما يُهذّب المطرُ الأرضَ العطشى." to "حكمة أدبية",
        "من قرأ سطراً بوعيٍ كل يوم، بنى لنفسه مكتبةً في صدره." to "سطور v2.0",
        "أجمل ما في الكتب أنها تبقى صامتةً حتى تفتحها، فتحدّثك بكل صدق." to "تأملات قارئ",
        "كل كتابٍ تُنهيه هو جسرٌ جديد نحو نسخةٍ أعمق من نفسك." to "إنجاز قراءة",
        "القرّاء لا يشيخون؛ لأن عقولهم تزور عوالمَ شابّةً كل ليلة." to "حكمة سطور",
        "في هدوء السطور تنبت الأفكار العظيمة." to "حديقة القراءة",
        "صفحةٌ واحدة قبل النوم خيرٌ من ألفِ تمريرةٍ بلا أثر." to "عادة المساء",
        "المكتبة ليست رفوفاً من ورق، بل خريطةٌ لرحلات روحك." to "سطور",
        "الاقتباس الذي يلمس قلبك اليوم، قد يكون البوصلة التي تنقذك غداً." to "دفتر الاقتباسات",
        "حين تُغلق آخر صفحةٍ في قصةٍ رائعة، يظل صداها يرافقك طويلاً." to "خاتمة قصة",
        "التنوّع في القراءة يصنع عقلاً مرناً يرى ما لا يراه غيره." to "المستكشف",
    )

    fun dailyWisdom(seed: Int = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)): Pair<String, String> =
        wisdomQuotes[kotlin.math.abs(seed) % wisdomQuotes.size]

    fun timeOfDayBanner(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Triple<String, String, Int> = when (hour) {
        in 4..7 -> Triple("قارئ الفجر 🌅", "أصفى ساعات الذهن تبدأ بسطورٍ هادئة.", R.drawable.art_tod_dawn)
        in 8..16 -> Triple("إشراقة القراءة ☀️", "دقائق قليلة من القراءة تصنع فرقاً كبيراً في يومك.", R.drawable.art_tod_day)
        in 17..20 -> Triple("استراحة الغروب 🌇", "وقتٌ مثالي لفصلٍ جديد مع فنجانك المفضل.", R.drawable.art_tod_sunset)
        else -> Triple("بومة الليل الأدبية 🌙", "في سكون الليل، تتألّق الحكايات أكثر.", R.drawable.art_tod_night)
    }

    /** Returns the Reading Garden plant stage (1..5) and art drawable based on books read / library size. */
    fun gardenStage(booksFinished: Int, totalBooks: Int): Triple<Int, String, Int> {
        val score = booksFinished * 3 + totalBooks
        return when {
            score >= 45 -> Triple(5, "شجرة الحكمة الوارفة 🌳", R.drawable.art_plant_5_tree)
            score >= 25 -> Triple(4, "زهرة الإلهام المتفتحة 🌸", R.drawable.art_plant_4_bloom)
            score >= 12 -> Triple(3, "شتلة المعرفة النامية 🌿", R.drawable.art_plant_3_young)
            score >= 4 -> Triple(2, "برعم القارئ المثابر 🌱", R.drawable.art_plant_2_sprout)
            else -> Triple(1, "بذرة البداية الأولى 🌰", R.drawable.art_plant_1_seed)
        }
    }

    fun streakBadgeArt(days: Int): Int = when {
        days >= 365 -> R.drawable.art_badge_streak_365
        days >= 100 -> R.drawable.art_badge_streak_100
        days >= 30 -> R.drawable.art_badge_streak_30
        else -> R.drawable.art_badge_streak_7
    }

    fun evaluateAchievements(books: List<Book>, quotesCount: Int, streakDays: Int, googleLinked: Boolean): List<AchievementItem> {
        val activeBooks = books.filter { !it.inTrash }
        val finished = activeBooks.count { it.haveRead || it.progression >= 0.98 }
        val formatsCount = activeBooks.map { it.format }.distinct().size
        val favs = activeBooks.count { it.favorite }
        val garden = gardenStage(finished, activeBooks.size)

        return listOf(
            AchievementItem("first_finish", "أول قصة مكتملة", "أنهِ كتابك أو قصتك الأولى بالكامل", R.drawable.art_finish_bg, finished >= 1, "$finished / 1"),
            AchievementItem("five_books", "قارئ نهم (5 كتب)", "أتمّ قراءة 5 كتب في مكتبتك", R.drawable.art_badge_streak_7, finished >= 5, "$finished / 5"),
            AchievementItem("twenty_books", "سيد المكتبة (20 كتاباً)", "أتمّ قراءة 20 كتاباً", R.drawable.art_badge_streak_30, finished >= 20, "$finished / 20"),
            AchievementItem("hundred_books", "الأسطورة المئوية", "أتمّ قراءة 100 كتاب", R.drawable.art_badge_streak_100, finished >= 100, "$finished / 100"),
            AchievementItem("formats_explorer", "مستكشف الصيغ الكوني", "أضف 3 صيغ ملفات مختلفة لمكتبتك", R.drawable.art_empty_formats, formatsCount >= 3, "$formatsCount / 3"),
            AchievementItem("quote_hunter", "صائد الدرر", "احفظ 5 اقتباسات مميزة من كتبك", R.drawable.art_quote_manuscript, quotesCount >= 5, "$quotesCount / 5"),
            AchievementItem("favorites_curator", "أمين المختارات", "أضف 3 كتب إلى المفضلة", R.drawable.art_empty_favorites, favs >= 3, "$favs / 3"),
            AchievementItem("streak_7", "سلسلة 7 أيام ذهبية", "اقرأ 7 أيام متتالية دون انقطاع", R.drawable.art_badge_streak_7, streakDays >= 7, "$streakDays / 7"),
            AchievementItem("streak_30", "سلسلة 30 يوماً ملكية", "حافظ على عادة القراءة شهراً كاملاً", R.drawable.art_badge_streak_30, streakDays >= 30, "$streakDays / 30"),
            AchievementItem("streak_365", "تاج العام الكامل", "365 يوماً من شغف القراءة", R.drawable.art_badge_streak_365, streakDays >= 365, "$streakDays / 365"),
            AchievementItem("garden_tree", "حديقة سطور المزدهرة", "نمّ شجرة قراءتك إلى المرحلة ${garden.first}/5", garden.third, garden.first >= 3, "المرحلة ${garden.first}/5"),
            AchievementItem("google_guardian", "حارس التشفير السحابي", "اربط حساب Google وفعّل الدرع الأمني", R.drawable.art_onboard_habit, googleLinked, if (googleLinked) "متصل ✓" else "غير متصل"),
        )
    }

    /** Triggered whenever a user completes a book/story or marks it as "Have Read". */
    fun celebrateBookFinished(ctx: Context, bookTitle: String, bookId: Long) {
        SutoorSoundEngine.play(ctx, SoundCue.MILESTONE)
        val capsule = TimeCapsuleStore.unlockIfPresent(ctx, bookId)
        val wisdom = dailyWisdom(bookId.toInt())
        _active.value = CelebrationEvent(
            id = "finish_$bookId",
            title = "🎉 مبارك! أنهيت «$bookTitle»",
            body = "إنجاز رائع يُضاف إلى رحلتك الأدبية!\n«${wisdom.first}»",
            artRes = R.drawable.art_finish_bg,
            badge = "إتمام كتاب 100%",
            confetti = true,
            capsuleNote = capsule,
        )
    }

    fun triggerCustom(event: CelebrationEvent) {
        _active.value = event
    }

    fun dismiss() {
        _active.value = null
    }
}

@Composable
fun CelebrationOverlayHost() {
    val event by CelebrationsEngine.active.collectAsState()
    val c = Glass.colors
    AnimatedVisibility(
        visible = event != null,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
    ) {
        val e = event ?: return@AnimatedVisibility
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (e.confetti) GlassConfetti(Modifier.fillMaxSize(), seed = e.id.hashCode().toLong())
            GlassCard(
                modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
                elevation = 16.dp,
                shape = RoundedCornerShape(26.dp),
                padding = PaddingValues(18.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(155.dp)
                            .shadow(10.dp, RoundedCornerShape(20.dp))
                            .clip(RoundedCornerShape(20.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(20.dp)),
                    ) {
                        Image(
                            painter = painterResource(e.artRes),
                            contentDescription = e.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)))),
                        )
                        Text(
                            e.badge,
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(c.accent)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            style = Glass.type.caption,
                            color = c.onAccent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(e.title, style = Glass.type.title3, color = c.text, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(e.body, style = Glass.type.subhead, color = c.textSecondary, textAlign = TextAlign.Center)
                    e.capsuleNote?.let { note ->
                        Spacer(Modifier.height(12.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.accent.copy(alpha = 0.16f))
                                .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                        ) {
                            Text("⏳ فُتحت كبسولة الزمن التي تركتها لنفسك:", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(note, style = Glass.type.body, color = c.text)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    GlassButton(onClick = { CelebrationsEngine.dismiss() }, modifier = Modifier.fillMaxWidth(), prominent = true) {
                        Text("رائع! استمر في القراءة ✨", style = Glass.type.headline)
                    }
                }
            }
        }
    }
}
