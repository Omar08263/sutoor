package app.sutoor.reader.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FontDownload
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.app
import app.sutoor.reader.reader.fonts.SutoorFontLibrary
import app.sutoor.reader.ui.glass.Glass
import app.sutoor.reader.ui.glass.GlassButton
import app.sutoor.reader.v2.CelebrationsCatalog700
import app.sutoor.reader.v2.SoundCue
import app.sutoor.reader.v2.SutoorSoundEngine

/**
 * Sutoor v4.0 — Safqa-Inspired Luxury Welcome Splash & Interactive Feature Tour.
 * Features obsidian-gold radial aura (matching safqaeg.pages.dev), gentle procedural welcome chime,
 * live Safqa Dark/Light/Pharaonic/Andalusian theme switcher, and interactive guides to v4.0 breakthroughs.
 */
object WelcomeTourPrefs {
    private const val PREFS = "sutoor_v4_tour"
    private const val KEY_SEEN = "seen_v400"
    fun shouldShow(ctx: Context): Boolean = !ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SEEN, false)
    fun markSeen(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SEEN, true).apply()
    }
}

private data class TourSlide(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val subtitle: String,
    val highlights: List<String>,
    val cue: SoundCue,
)

@Composable
fun WelcomeTourScreen(onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val appPrefs = ctx.app.prefs
    val appState by appPrefs.app.collectAsState()
    var step by remember { mutableIntStateOf(0) }
    var soundOn by remember { mutableStateOf(SutoorSoundEngine.isEnabled(ctx)) }

    val slides = remember {
        listOf(
            TourSlide(
                icon = Icons.Default.Star,
                badge = "سطور v4.0 · إصدار صفقة الملكي",
                title = "أهلاً بك في تجربة القراءة الأرقى",
                subtitle = "واجهة مستوحاة من فخامة صفقة بتدرّج ذهبي ملكي، مؤثرات صوتية هادئة، وسلاسة فائقة بلا أي تقطيع.",
                highlights = listOf(
                    "ثيمات صفقة الملكية (الداكن الذهبي · الرملي · الفرعوني · الأندلسي)",
                    "ترابط مباشر مع لوحة سطور السحابية دون وضع تجريبي",
                    "مؤثرات صوتية ناعمة قابلة للتحكم في أي لحظة",
                ),
                cue = SoundCue.WELCOME,
            ),
            TourSlide(
                icon = Icons.Default.Palette,
                badge = "مظهر جذري متكامل",
                title = "اختر ثيمك الملكي الآن",
                subtitle = "جرّب الثيمات مباشرة بلمسة واحدة — كل الألوان مدروسة لمعيار التباين العالمي لراحة العين.",
                highlights = listOf(
                    "صفقة الملكي داكن: سبج عميق #0A0907 مع لمعان ذهبي #E6BA56",
                    "صفقة الرملي فاتح: ورق دافئ #F3EEE4 بتباين حبري واضح",
                    "أكثر من 48 ثيماً متكاملاً داخل استوديو المظهر",
                ),
                cue = SoundCue.LOCK,
            ),
            TourSlide(
                icon = Icons.Default.FontDownload,
                badge = "${SutoorFontLibrary.all.size} خط عربي وعالمي",
                title = "غيّر خط أي كتاب بالكامل — حتى PDF!",
                subtitle = "اختر من بين ${SutoorFontLibrary.all.size} خطاً أصيلاً (نسخ، رقعة، كوفي، أميري، لكسند لعسر القراءة) مع تحميل وحفظ دائم بلا إنترنت.",
                highlights = listOf(
                    "تطبيق فوري على كتب EPUB وDOCX وTXT وHTML",
                    "تطبيق الخط المختار على ملفات PDF عبر وضع النص المرن الذكي",
                    "استخراج OCR فوري للصفحات المصوّرة بضغطة زر",
                ),
                cue = SoundCue.PAGE_TURN,
            ),
            TourSlide(
                icon = Icons.Default.Lock,
                badge = "قراءة الروايات بلا تشتيت",
                title = "قفل شاشة القراءة + قراءة صوتية لـ PDF",
                subtitle = "اقفل الشاشة بلمسة واحدة لمنع اللمسات الجانبية أو القوائم العرضية أثناء قراءة الروايات الطويلة.",
                highlights = listOf(
                    "وضع ملء الشاشة الكامل مع تقليب سلس فقط",
                    "فك القفل بضغطة مطوّلة أو نقرتين على الرمز السفلي الهادئ",
                    "قراءة صوتية TTS تعمل الآن على كل من EPUB وPDF",
                ),
                cue = SoundCue.LOCK,
            ),
            TourSlide(
                icon = Icons.Default.AutoAwesome,
                badge = "Cloudflare Workers AI · Llama 3.3 70B",
                title = "مساعد ذكاء اصطناعي حي يعمل فوراً",
                subtitle = "اسأل كتابك، لخّص الفصول، بسّط الفقرات، أو تذكّر الشخصيات بلا حرق — على PDF وEPUB مجاناً دون مفاتيح معقّدة.",
                highlights = listOf(
                    "مدعوم مباشرة بسيرفر سطور السحابي (Llama 3.3 70B)",
                    "يعمل على ملفات PDF والروايات حتى عند قلة النص المدمج",
                    "تحديد أي فقرة في PDF يفتح شرح الذكاء الاصطناعي فوراً",
                ),
                cue = SoundCue.MILESTONE,
            ),
            TourSlide(
                icon = Icons.Default.Forum,
                badge = "المجتمع + ${CelebrationsCatalog700.count} إنجاز واحتفال",
                title = "دردشة مشفّرة، 65+ صيغة، وحفظ مقالات الويب",
                subtitle = "تواصل في غرف القرّاء بتشفير AES-256-GCM، شارك أي رابط مقال من المتصفح ليُحفظ كتاباً بلا إنترنت، واحتفل بأكثر من ${CelebrationsCatalog700.count} سيناريو قرائي!",
                highlights = listOf(
                    "دردشة حية وتبادل كتب فوري عبر معرّف STR الفريد",
                    "حفظ مقالات الويب ككتب EPUB للقراءة دون إنترنت",
                    "أكثر من ${CelebrationsCatalog700.count} احتفال ولافتة إنجاز ذكية ومبتكرة",
                ),
                cue = SoundCue.CHAT_PING,
            ),
        )
    }

    LaunchedEffect(Unit) {
        SutoorSoundEngine.play(ctx, SoundCue.WELCOME)
    }

    val cur = slides[step]
    val gold = Color(0xFFE6BA56)
    val warmInk = Color(0xFFF5EFE3)
    val mutedStone = Color(0xFFB8AB93)
    val haloColor by animateColorAsState(
        targetValue = when (step % 4) {
            0 -> Color(0xFF2B200B)
            1 -> Color(0xFF2A1D0A)
            2 -> Color(0xFF142847)
            else -> Color(0xFF10312E)
        },
        label = "tourHalo",
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(haloColor, Color(0xFF0A0907), Color(0xFF050504)),
                    radius = 1200f,
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top controls: Sound toggle + Skip
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF16120B))
                        .border(0.8.dp, gold.copy(alpha = 0.4f), RoundedCornerShape(50))
                        .clickable {
                            soundOn = !soundOn
                            SutoorSoundEngine.setEnabled(ctx, soundOn)
                            if (soundOn) SutoorSoundEngine.play(ctx, cur.cue)
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, null, tint = gold, modifier = Modifier.size(16.dp))
                    Text(if (soundOn) "الأصوات مفعّلة" else "صامت", style = Glass.type.caption, color = warmInk)
                }

                Text(
                    "تخطي",
                    style = Glass.type.callout,
                    color = mutedStone,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            WelcomeTourPrefs.markSeen(ctx)
                            onFinish()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(22.dp))

            // Safqa Golden Halo Emblem
            Box(
                Modifier
                    .size(96.dp)
                    .shadow(24.dp, CircleShape, ambientColor = gold, spotColor = gold)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(gold.copy(alpha = 0.28f), Color(0xFF16120B))))
                    .border(2.dp, gold.copy(alpha = 0.72f), CircleShape)
                    .clickable { SutoorSoundEngine.play(ctx, cur.cue) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(cur.icon, null, tint = gold, modifier = Modifier.size(44.dp))
            }

            Spacer(Modifier.height(18.dp))

            // Golden badge pill
            Text(
                cur.badge,
                style = Glass.type.caption,
                color = Color(0xFF1A1300),
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(gold)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            )

            Spacer(Modifier.height(14.dp))

            Text(cur.title, style = Glass.type.title2, color = warmInk, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(cur.subtitle, style = Glass.type.body, color = mutedStone, textAlign = TextAlign.Center, lineHeight = 23.sp)

            Spacer(Modifier.height(18.dp))

            // Interactive Safqa Theme Switcher right inside Step 1!
            if (step == 1) {
                val quickThemes = listOf(
                    Triple("safqa_obsidian", "صفقة داكن", Color(0xFF16120B)),
                    Triple("safqa_sand", "صفقة رملي", Color(0xFFE9DEC9)),
                    Triple("safqa_pharaonic", "فرعوني", Color(0xFF13294E)),
                    Triple("safqa_andalusian", "أندلسي", Color(0xFF153B38)),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quickThemes.forEach { (id, label, swatch) ->
                        val active = appState.appTheme == id
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF16120B))
                                .border(if (active) 2.dp else 0.8.dp, if (active) gold else gold.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                                .clickable {
                                    appPrefs.setApp(appState.copy(appTheme = id, dynamicColor = false))
                                    SutoorSoundEngine.play(ctx, SoundCue.LOCK)
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(swatch).border(1.5.dp, gold, CircleShape), contentAlignment = Alignment.Center) {
                                if (active) Icon(Icons.Default.Check, null, tint = gold, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(label, style = Glass.type.caption, color = warmInk, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            // Feature highlight card
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF16120B).copy(alpha = 0.92f))
                    .border(1.dp, gold.copy(alpha = 0.3f), RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                cur.highlights.forEach { h ->
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.padding(top = 4.dp).size(8.dp).clip(CircleShape).background(gold))
                        Text(h, style = Glass.type.callout, color = warmInk, modifier = Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(20.dp))

            // Page indicator dots
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                slides.indices.forEach { i ->
                    Box(
                        Modifier
                            .height(7.dp)
                            .width(if (i == step) 26.dp else 7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (i == step) gold else mutedStone.copy(alpha = 0.35f))
                            .clickable { step = i; SutoorSoundEngine.play(ctx, slides[i].cue) },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (step > 0) {
                    GlassButton(onClick = { step-- }, modifier = Modifier.weight(0.45f)) {
                        Text("السابق", color = warmInk)
                    }
                }
                GlassButton(
                    onClick = {
                        if (step < slides.lastIndex) {
                            step++
                            SutoorSoundEngine.play(ctx, slides[step].cue)
                        } else {
                            SutoorSoundEngine.play(ctx, SoundCue.MILESTONE)
                            WelcomeTourPrefs.markSeen(ctx)
                            onFinish()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    prominent = true,
                ) {
                    Text(
                        if (step < slides.lastIndex) "التالي ←" else "ابدأ القراءة في سطور v4.0 ✨",
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
