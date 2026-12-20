package app.sutoor.reader.v2

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.sutoor.reader.R
import app.sutoor.reader.data.Section
import app.sutoor.reader.ui.glass.*
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sutoor v2.0 Ultra — Animated Illustrated Welcome / What's New Showcase & Art Empty States.
 * Wires the bundled `art_*.webp` illustrations into the live Liquid Glass UI with subtle ambient motion.
 */
object ShowcasePrefs {
    private const val PREFS = "sutoor_v2_showcase"
    private const val KEY_SEEN_VERSION = "seen_v2_ver"
    const val CURRENT_SHOWCASE_VERSION = 200

    fun shouldShow(ctx: Context): Boolean =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_SEEN_VERSION, 0) < CURRENT_SHOWCASE_VERSION

    fun markSeen(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_SEEN_VERSION, CURRENT_SHOWCASE_VERSION).apply()
    }

    fun reset(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_SEEN_VERSION, 0).apply()
    }
}

data class ShowcaseSlide(
    val artRes: Int,
    val badge: String,
    val title: String,
    val subtitle: String,
    val highlights: List<String>,
    val emoji: E3,
)

private val v2Slides = listOf(
    ShowcaseSlide(
        artRes = R.drawable.art_onboard_welcome,
        badge = "سطور v2.0 Ultra",
        title = "مرحباً بك في أذكى مكتبة قراءة عربية وعالمية",
        subtitle = "تحديث جذري يجمع جمال الزجاج السائل مع أكثر من 80 ميزة احترافية و20 أداة عبقرية حصرية.",
        highlights = listOf(
            "إصلاح شامل لمحرك PDF وشريط التنقل والانطلاق الفائق",
            "دعم أكثر من 38 صيغة ملفات على وجه الأرض بدون تحويل خارجي",
            "تصميم سطور الأصلي مع 12 ثيماً فاخراً جديداً (المجموع 36 ثيماً)",
        ),
        emoji = E3.Sparkles,
    ),
    ShowcaseSlide(
        artRes = R.drawable.art_onboard_library,
        badge = "محرك الصيغ الكوني",
        title = "افتح أي ملف في العالم داخل سطور فوراً",
        subtitle = "الكتب، المستندات، الجداول، العروض، الشيفرات البرمجية، الترجمات والصور — كلها في مكان واحد.",
        highlights = listOf(
            "EPUB · PDF · MOBI · AZW3 · FB2 · FB3 · CBZ · CBR · CB7 · DJVU",
            "DOCX · PPTX · XLSX · ODT · ODS · ODP · RTF · DOC · CHM · MHTML",
            "JSON · XML · YAML · CSV · LaTeX · Org · SRT/VTT · وأكثر من 20 لغة برمجة",
        ),
        emoji = E3.Books,
    ),
    ShowcaseSlide(
        artRes = R.drawable.art_onboard_daynight,
        badge = "20 ميزة عبقرية حصرية",
        title = "اقرأ أسرع، تذكّر أكثر، واستمتع بكل سطر",
        subtitle = "أدوات لا تجدها حتى في أشهر التطبيقات المدفوعة — كلها مدمجة ومجانية بالكامل.",
        highlights = listOf(
            "القراءة البيونية + مسرح القراءة السريعة RSVP حتى 900 كلمة/دقيقة",
            "بطاقات الاستذكار الذكية SM-2 + كبسولة الزمن للكتاب + مولّد الاستشهاد الأكاديمي",
            "مازج أصوات محيطية فوري (مطر، ضوضاء بنية، نسيم ليل) + استوديو بطاقات الاقتباس",
        ),
        emoji = E3.LightBulb,
    ),
    ShowcaseSlide(
        artRes = R.drawable.art_onboard_habit,
        badge = "جوجل + تشفير عسكري",
        title = "مزامنة بحساب جوجل وتراسل مشفّر AES-256-GCM",
        subtitle = "اربط حسابك بجوجل، أرسل رسائل واقتباسات وملفات مشفّرة لأي مستخدم في سطور بحماية قصوى.",
        highlights = listOf(
            "تشفير AES-256-GCM + اشتقاق PBKDF2-HMAC-SHA256 بـ 100,000 دورة",
            "درع فحص سلامة التطبيق + منع التصوير + تقييم أمني حي من 100%",
            "اتصال مباشر ومتزامن مع لوحة سطور السحابية لحظة بلحظة",
        ),
        emoji = E3.Locked,
    ),
    ShowcaseSlide(
        artRes = R.drawable.art_finish_bg,
        badge = "عالم من الاحتفالات",
        title = "كل إنجاز في قراءتك يستحق لحظة مبهرة",
        subtitle = "حديقة قراءة تنمو مع كتبك، أوسمة سلاسل القراءة، واحتفالات مصوّرة عند إنهاء كل قصة أو كتاب.",
        highlights = listOf(
            "احتفال فوري عند إنهاء الكتاب مع فتح كبسولة الزمن السرية",
            "5 مراحل لنمو شجرة قراءتك + 4 أوسمة سلاسل ذهبية + 50 حكمة أدبية",
            "يمكنك فتح «مختبر سطور العبقري» في أي وقت من الشريط العلوي ✨",
        ),
        emoji = E3.PartyPopper,
    ),
)

@Composable
fun SutoorV2ShowcaseDialog(
    onDismiss: () -> Unit,
    onOpenGeniusHub: () -> Unit,
) {
    val ctx = LocalContext.current
    val c = Glass.colors
    var page by remember { mutableIntStateOf(0) }
    val slide = v2Slides[page]
    val inf = rememberInfiniteTransition(label = "v2_showcase")
    val phase by inf.animateFloat(
        initialValue = 0f,
        targetValue = 6.283185f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart),
        label = "particles",
    )
    val floatY by inf.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "float",
    )

    Dialog(
        onDismissRequest = { ShowcasePrefs.markSeen(ctx); onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            GlassCard(
                modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth(),
                elevation = 18.dp,
                shape = RoundedCornerShape(28.dp),
                padding = PaddingValues(0.dp),
            ) {
                Box(Modifier.fillMaxWidth()) {
                    // Ambient animated floating particles behind the illustration
                    Canvas(Modifier.fillMaxWidth().height(230.dp)) {
                        val pts = listOf(0.15f to 0.25f, 0.82f to 0.20f, 0.30f to 0.78f, 0.72f to 0.74f, 0.50f to 0.14f)
                        pts.forEachIndexed { idx, (px, py) ->
                            val dx = sin(phase + idx * 1.3f) * 18f
                            val dy = cos(phase + idx * 1.7f) * 12f
                            drawCircle(
                                color = c.accent.copy(alpha = 0.18f),
                                radius = 10f + idx * 3f,
                                center = Offset(size.width * px + dx, size.height * py + dy),
                            )
                        }
                    }

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(c.accent.copy(alpha = 0.18f))
                                    .border(0.8.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Emoji3D(slide.emoji, 18.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(slide.badge, style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                            }
                            GlassBarIcon(onClick = { ShowcasePrefs.markSeen(ctx); onDismiss() }, contentDescription = "إغلاق") {
                                Icon(Icons.Default.Close, null, tint = c.textSecondary)
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        AnimatedContent(
                            targetState = slide,
                            transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                            label = "slide_art",
                        ) { s ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(190.dp)
                                        .graphicsLayer { translationY = floatY }
                                        .shadow(12.dp, RoundedCornerShape(22.dp))
                                        .clip(RoundedCornerShape(22.dp))
                                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(22.dp)),
                                ) {
                                    Image(
                                        painter = painterResource(s.artRes),
                                        contentDescription = s.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                                                ),
                                            ),
                                    )
                                }

                                Spacer(Modifier.height(16.dp))
                                Text(s.title, style = Glass.type.title3, color = c.text, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                Text(s.subtitle, style = Glass.type.subhead, color = c.textSecondary, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(14.dp))

                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(c.tintThin)
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    s.highlights.forEach { item ->
                                        Row(verticalAlignment = Alignment.Top) {
                                            Text("✦", color = c.accent, style = Glass.type.callout)
                                            Spacer(Modifier.width(8.dp))
                                            Text(item, style = Glass.type.footnote, color = c.text)
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        // Pager dots
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            v2Slides.indices.forEach { idx ->
                                val active = idx == page
                                Box(
                                    Modifier
                                        .height(8.dp)
                                        .width(if (active) 26.dp else 8.dp)
                                        .clip(CircleShape)
                                        .background(if (active) c.accent else c.textTertiary.copy(alpha = 0.45f))
                                        .clickable { page = idx },
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (page > 0) {
                                GlassButton(onClick = { page-- }, modifier = Modifier.weight(1f)) {
                                    Text("السابق", style = Glass.type.headline)
                                }
                            } else {
                                GlassButton(onClick = { ShowcasePrefs.markSeen(ctx); onDismiss() }, modifier = Modifier.weight(1f)) {
                                    Text("تخطي", style = Glass.type.headline)
                                }
                            }
                            if (page < v2Slides.lastIndex) {
                                GlassButton(onClick = { page++ }, modifier = Modifier.weight(1.4f), prominent = true) {
                                    Text("التالي ←", style = Glass.type.headline)
                                }
                            } else {
                                GlassButton(
                                    onClick = {
                                        ShowcasePrefs.markSeen(ctx)
                                        onDismiss()
                                        onOpenGeniusHub()
                                    },
                                    modifier = Modifier.weight(1.5f),
                                    prominent = true,
                                ) {
                                    Text("استكشف مختبر v2.0 ✨", style = Glass.type.headline)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Maps each library section to its bespoke bundled `art_empty_*.webp` illustration. */
fun emptyArtFor(section: Section, filtered: Boolean): Int {
    if (filtered) return R.drawable.art_empty_search
    return when (section) {
        Section.READING_NOW -> R.drawable.art_empty_reading_now
        Section.BOOKS -> R.drawable.art_empty_books
        Section.FAVORITES -> R.drawable.art_empty_favorites
        Section.TO_READ -> R.drawable.art_empty_to_read
        Section.HAVE_READ -> R.drawable.art_empty_have_read
        Section.AUTHORS -> R.drawable.art_empty_authors
        Section.SERIES -> R.drawable.art_empty_series
        Section.COLLECTIONS -> R.drawable.art_empty_collections
        Section.QUOTES -> R.drawable.art_empty_quotes
        Section.DICTIONARY -> R.drawable.art_empty_dictionary
        Section.FORMATS -> R.drawable.art_empty_formats
        Section.LANGUAGES -> R.drawable.art_empty_languages
        Section.FOLDERS -> R.drawable.art_empty_folders
        Section.DOWNLOADS -> R.drawable.art_empty_downloads
        Section.TRASH -> R.drawable.art_empty_trash
    }
}

@Composable
fun IllustratedEmptyBadge(artRes: Int, sizeDp: Int = 148) {
    val inf = rememberInfiniteTransition(label = "empty_breathe")
    val scale by inf.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(tween(2800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "scale",
    )
    Box(
        Modifier
            .size(sizeDp.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(10.dp, RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(28.dp)),
    ) {
        Image(
            painter = painterResource(artRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
