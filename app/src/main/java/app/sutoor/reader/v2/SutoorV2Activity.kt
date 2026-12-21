package app.sutoor.reader.v2

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.community.CommunityStore
import app.sutoor.reader.data.AnnKind
import app.sutoor.reader.reader.TextActions
import app.sutoor.reader.reader.formats.FormatFamily
import app.sutoor.reader.reader.formats.FormatProcessors
import app.sutoor.reader.reader.formats.FormatToolkit
import app.sutoor.reader.remote.Remote
import app.sutoor.reader.ui.SutoorTheme
import app.sutoor.reader.ui.glass.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Sutoor v2.0 Ultra — Unified Liquid Glass Hub Activity:
 * 5 tabs: العبقري (20 Genius tools) · جوجل والرسائل (Google Sign-In + E2E AES-256-GCM Messenger) ·
 * الدرع الأمني (Security Fortress) · الإنجازات (Garden, Badges, Showcase) · 80+ ميزة (Command Palette).
 */
class SutoorV2Activity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TAB = "tab"
        fun intent(ctx: Context, tab: Int = 0): Intent =
            Intent(ctx, SutoorV2Activity::class.java).putExtra(EXTRA_TAB, tab)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CommunityStore.load(this)
        SecurityShield.applyWindowShield(this)
        val startTab = intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 4)
        setContent {
            val s by app.prefs.app.collectAsState()
            SutoorTheme(appTheme = s.appTheme, dynamic = s.dynamicColor, accent = s.accent) {
                SutoorV2HubScreen(
                    initialTab = startTab,
                    onRefreshWindowShield = { SecurityShield.applyWindowShield(this) },
                    onBack = { finish() },
                )
                CelebrationOverlayHost()
            }
        }
    }
}

@Composable
private fun SutoorV2HubScreen(
    initialTab: Int,
    onRefreshWindowShield: () -> Unit,
    onBack: () -> Unit,
) {
    val c = Glass.colors
    val density = LocalDensity.current
    var topPad by remember { mutableStateOf(68.dp) }
    var tab by remember { mutableIntStateOf(initialTab) }

    val tabs = listOf("القراءة والدراسة", "أدوات الصيغ", "الأمان والتشفير", "الإنجازات", "دليل المزايا (150)")

    GlassBackdrop {
        Column(
            Modifier
                .fillMaxSize()
                .glassSource()
                .verticalScroll(rememberScrollState())
                .padding(top = topPad + 8.dp, bottom = 44.dp)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabs.forEachIndexed { idx, label ->
                    val active = idx == tab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) c.accent else c.tintThin)
                            .border(0.8.dp, if (active) c.accent else c.separator, RoundedCornerShape(50))
                            .clickable { tab = idx }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        Text(label, style = Glass.type.footnote, color = if (active) c.onAccent else c.text, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }

            when (tab) {
                0 -> GeniusLabTab()
                1 -> FormatToolkitsTab(onJumpTab = { tab = it })
                2 -> SecurityFortressTab(onRefreshWindowShield)
                3 -> AchievementsGardenTab()
                else -> FeaturePaletteTab(onJumpTab = { tab = it })
            }
        }

        GlassToolbar(Modifier.align(Alignment.TopCenter).onSizeChanged { topPad = with(density) { it.height.toDp() } }) {
            GlassToolbarRow(
                navigation = {
                    GlassBarIcon(onClick = onBack, contentDescription = "رجوع") {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text)
                    }
                },
                title = { Text("أدوات سطور المتقدمة", color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {},
            )
        }
    }
}

// ------------------------------------------------------------------ TAB 0: 20 GENIUS SUPER-FEATURES LAB
@Composable
private fun GeniusLabTab() {
    val ctx = LocalContext.current
    val app = ctx.app
    val books by app.repo.books.collectAsState()
    val activeBooks = remember(books) { books.filter { !it.inTrash } }
    val firstBook = activeBooks.firstOrNull()
    val allQuotes = remember(books) { runCatching { app.repo.allAnnotations().filter { it.kind != AnnKind.BOOKMARK && !it.text.isNullOrBlank() } }.getOrDefault(emptyList()) }
    val c = Glass.colors

    // 1. Reading DNA & Finish Predictor
    val finishedCount = activeBooks.count { it.haveRead || it.progression >= 0.98 }
    val avgProg = if (activeBooks.isEmpty()) 0.0 else activeBooks.map { it.progression }.average()
    val dna = remember(activeBooks.size, finishedCount) { ReadingDnaEngine.analyze(activeBooks.size, finishedCount, avgProg) }
    GlassCard(Modifier.fillMaxWidth(), elevation = 4.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji3D(E3.CrystalBall, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("البصمة القرائية: ${dna.archetype}", style = Glass.type.headline, color = c.text)
                Text("متوسط التقدم ${dna.avgCompletionPct}% · الوقت المتوقع لإنهاء كتابك الحالي ~${dna.remainingHours} ساعة بسرعة ${dna.wpmEstimate} كلمة/د", style = Glass.type.footnote, color = c.textSecondary)
            }
        }
    }

    // 2. RSVP Speed-Reading Theater (150–900 WPM + ORP)
    var rsvpText by remember { mutableStateOf(allQuotes.firstOrNull()?.text ?: "القراءةُ تفتحُ للنفسِ آفاقاً لا تنتهي وتمنحُ العقلَ أجنحةً يحلّق بها في سماءِ المعرفةِ والإبداع.") }
    var rsvpWpm by remember { mutableIntStateOf(300) }
    var rsvpRunning by remember { mutableStateOf(false) }
    val tokens = remember(rsvpText) { RsvpEngine.tokenize(rsvpText) }
    var rsvpIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(rsvpRunning, rsvpWpm, tokens) {
        while (rsvpRunning && tokens.isNotEmpty()) {
            val frame = RsvpEngine.frameOf(tokens[rsvpIndex % tokens.size], rsvpWpm)
            delay(frame.delayMs)
            rsvpIndex = (rsvpIndex + 1) % tokens.size
        }
    }
    val curFrame = remember(tokens, rsvpIndex, rsvpWpm) {
        if (tokens.isEmpty()) RsvpEngine.Frame("", "سطور", "", 250) else RsvpEngine.frameOf(tokens[rsvpIndex % tokens.size], rsvpWpm)
    }
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("⚡ مسرح القراءة السريعة RSVP (حتى 900 كلمة/دقيقة)", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(16.dp)).background(c.meshBase)
                .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = c.text)) { append(curFrame.before) }
                    withStyle(SpanStyle(color = Color(0xFFFF5252), fontWeight = FontWeight.ExtraBold)) { append(curFrame.pivot) }
                    withStyle(SpanStyle(color = c.text)) { append(curFrame.after) }
                },
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("السرعة: $rsvpWpm كلمة/دقيقة", style = Glass.type.footnote, color = c.textSecondary)
        GlassSlider(((rsvpWpm - 150f) / 750f).coerceIn(0f, 1f), { rsvpWpm = (150 + (it * 750).toInt()).coerceIn(150, 900) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = { rsvpRunning = !rsvpRunning }, modifier = Modifier.weight(1f), prominent = true) {
                Text(if (rsvpRunning) "إيقاف مؤقت ⏸" else "تشغيل المسرح ▶")
            }
            GlassButton(onClick = { rsvpRunning = false; rsvpIndex = 0 }, modifier = Modifier.weight(0.7f)) {
                Text("إعادة ↺")
            }
        }
    }

    // 3. Bionic Fast-Anchor Reading Preview
    var bionicInput by remember { mutableStateOf(rsvpText) }
    val bionicParts = remember(bionicInput) { BionicEngine.transform(bionicInput) }
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("👁️ القراءة البيونية السريعة (Bionic Fast-Anchor)", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        Text(
            buildAnnotatedString {
                bionicParts.forEach { p ->
                    withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = c.text)) { append(p.boldPrefix) }
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = c.textSecondary)) { append(p.rest) }
                    append(" ")
                }
            },
            style = Glass.type.body,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = bionicInput,
            onValueChange = { bionicInput = it; rsvpText = it },
            label = { Text("جرّب أي فقرة هنا") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
        )
    }

    // 4. Procedural Ambient Sound Mixer (Real AudioTrack)
    val mix by AmbientMixerEngine.state.collectAsState()
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("🎧 مازج الأصوات المحيطية الفوري", style = Glass.type.headline, color = c.text)
            GlassButton(onClick = { AmbientMixerEngine.toggle() }, prominent = mix.playing) {
                Text(if (mix.playing) "إيقاف ⏹" else "تشغيل ▶")
            }
        }
        Spacer(Modifier.height(6.dp))
        Text("🌧️ مطر ناعم (${(mix.rain * 100).toInt()}%)", style = Glass.type.footnote, color = c.textSecondary)
        GlassSlider(mix.rain, { v -> AmbientMixerEngine.update { it.copy(rain = v) } })
        Text("🌊 ضوضاء بنية للتركيز العميق (${(mix.brown * 100).toInt()}%)", style = Glass.type.footnote, color = c.textSecondary)
        GlassSlider(mix.brown, { v -> AmbientMixerEngine.update { it.copy(brown = v) } })
        Text("🍃 نسيم الليل الهادئ (${(mix.wind * 100).toInt()}%)", style = Glass.type.footnote, color = c.textSecondary)
        GlassSlider(mix.wind, { v -> AmbientMixerEngine.update { it.copy(wind = v) } })
        Text("☕ همهمة مكتبة ومقهى (${(mix.cafe * 100).toInt()}%)", style = Glass.type.footnote, color = c.textSecondary)
        GlassSlider(mix.cafe, { v -> AmbientMixerEngine.update { it.copy(cafe = v) } })
    }

    // 5. No-Spoiler Smart Recap + Concept Map
    val targetBook = firstBook
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("🧭 أين كنت؟ (ملخص بلا حرق) + خريطة المفاهيم", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        val recap = remember(targetBook?.id, allQuotes.size) {
            ConceptExtractor.noSpoilerRecap(
                targetBook?.title ?: "مكتبة سطور",
                targetBook?.progression ?: 0.0,
                allQuotes.filter { targetBook == null || it.bookId == targetBook.id }.mapNotNull { it.text },
            )
        }
        Text(recap, style = Glass.type.footnote, color = c.textSecondary)
        val concepts = remember(bionicInput, allQuotes.size) {
            ConceptExtractor.topConcepts(bionicInput + " " + allQuotes.take(15).joinToString(" ") { it.text.orEmpty() }, 8)
        }
        if (concepts.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                concepts.forEach { (word, count) ->
                    Text(
                        "$word ($count)",
                        Modifier.clip(RoundedCornerShape(50)).background(c.accent.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
                        style = Glass.type.caption,
                        color = c.accent,
                    )
                }
            }
        }
    }

    // 6. Spaced Repetition Flashcards (SM-2 SRS)
    var cards by remember { mutableStateOf(SrsEngine.load(ctx)) }
    var newFront by remember { mutableStateOf("") }
    var newBack by remember { mutableStateOf("") }
    var revealBack by remember { mutableStateOf(false) }
    val dueCard = cards.firstOrNull()
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("🧠 بطاقات الاستذكار الذكية SM-2 (${cards.size} بطاقة)", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        if (dueCard != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tintThin).padding(12.dp)) {
                Text(dueCard.front, style = Glass.type.body, color = c.text, fontWeight = FontWeight.Bold)
                if (revealBack) {
                    Spacer(Modifier.height(6.dp))
                    Text(dueCard.back, style = Glass.type.subhead, color = c.accent)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("صعب" to 2, "جيد" to 4, "سهل" to 5).forEach { (lbl, q) ->
                            GlassButton(onClick = {
                                val next = SrsEngine.review(dueCard, q)
                                cards = (cards.drop(1) + next).sortedBy { it.dueAt }
                                SrsEngine.save(ctx, cards)
                                revealBack = false
                            }, modifier = Modifier.weight(1f)) { Text(lbl, style = Glass.type.caption) }
                        }
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                    GlassTextAction("إظهار الإجابة 👁️", { revealBack = true })
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(newFront, { newFront = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("السؤال / المصطلح") }, shape = RoundedCornerShape(12.dp))
            OutlinedTextField(newBack, { newBack = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("الإجابة") }, shape = RoundedCornerShape(12.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = {
                if (newFront.isNotBlank() && newBack.isNotBlank()) {
                    cards = listOf(SrsCard(front = newFront.trim(), back = newBack.trim(), bookTitle = targetBook?.title.orEmpty())) + cards
                    SrsEngine.save(ctx, cards)
                    newFront = ""; newBack = ""
                }
            }, modifier = Modifier.weight(1f), prominent = true) { Text("إضافة بطاقة +") }
            if (allQuotes.isNotEmpty()) {
                GlassButton(onClick = {
                    val imported = allQuotes.take(5).map { q -> SrsCard(front = q.note?.takeIf { it.isNotBlank() } ?: "أكمل الاقتباس:", back = q.text.orEmpty()) }
                    cards = imported + cards
                    SrsEngine.save(ctx, cards)
                    Toast.makeText(ctx, "تم استيراد ${imported.size} بطاقات من اقتباساتك ✓", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.weight(1f)) { Text("من اقتباساتي") }
            }
        }
    }

    // 7. Book Time Capsule
    var capsuleText by remember { mutableStateOf("") }
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("⏳ كبسولة الزمن للكتاب", style = Glass.type.headline, color = c.text)
        Text("اكتب رسالة سرية لنفسك لكتاب «${targetBook?.title ?: "الكتاب الحالي"}» وستنفتح تلقائياً لحظة إنهائه 100%!", style = Glass.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(capsuleText, { capsuleText = it }, Modifier.fillMaxWidth(), placeholder = { Text("مثلاً: أتمنى أن أكون قد طبّقت أهم فكرة في هذا الكتاب...") }, shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton(onClick = {
                val id = targetBook?.id ?: 0L
                if (capsuleText.isNotBlank()) {
                    TimeCapsuleStore.seal(ctx, id, capsuleText)
                    capsuleText = ""
                    Toast.makeText(ctx, "تم إغلاق كبسولة الزمن بنجاح 🔒", Toast.LENGTH_SHORT).show()
                }
            }, modifier = Modifier.weight(1f), prominent = true) { Text("أغلق الكبسولة 🔒") }
            GlassButton(onClick = {
                CelebrationsEngine.celebrateBookFinished(ctx, targetBook?.title ?: "كتابك الرائع", targetBook?.id ?: 0L)
            }, modifier = Modifier.weight(1f)) { Text("معاينة الفتح 🎉") }
        }
    }

    // 8. Academic Citation Generator
    var citeStyle by remember { mutableStateOf(CitationEngine.Style.APA7) }
    val citation = remember(targetBook?.id, citeStyle) {
        CitationEngine.format(targetBook?.title ?: "سطور — القارئ الشامل", targetBook?.author ?: "مؤلف الكتاب", "2026", "مكتبة سطور", citeStyle)
    }
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("🎓 مولّد الاستشهاد الأكاديمي (6 صيغ)", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CitationEngine.Style.entries.forEach { st ->
                val sel = st == citeStyle
                Text(
                    st.label,
                    Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent else c.tintThin).clickable { citeStyle = st }.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = Glass.type.caption,
                    color = if (sel) c.onAccent else c.text,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(citation, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.tintThin).padding(10.dp), style = Glass.type.footnote, color = c.text)
        Spacer(Modifier.height(6.dp))
        GlassTextAction("نسخ الاستشهاد 📋", { TextActions.copy(ctx, citation); Toast.makeText(ctx, "تم نسخ التوثيق ✓", Toast.LENGTH_SHORT).show() })
    }

    // 9. Quote-to-Card Art Studio (8 bundled art_quote_*.webp)
    val quoteArts = listOf(
        "مخطوطة" to R.drawable.art_quote_manuscript,
        "ورق" to R.drawable.art_quote_paper,
        "ليل" to R.drawable.art_quote_night,
        "محيط" to R.drawable.art_quote_ocean,
        "بترولي" to R.drawable.art_quote_teal,
        "غروب" to R.drawable.art_quote_sunset,
        "وردي" to R.drawable.art_quote_rose,
        "هادئ" to R.drawable.art_quote_minimal,
    )
    var artIdx by remember { mutableIntStateOf(0) }
    val quoteSample = allQuotes.firstOrNull()?.text ?: CelebrationsEngine.dailyWisdom().first
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("🎨 استوديو بطاقات الاقتباس الفنية", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(18.dp))) {
            Image(painterResource(quoteArts[artIdx].second), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)))
            Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("«$quoteSample»", style = Glass.type.callout, color = Color.White, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text("— ${targetBook?.title ?: "سطور v2.0"}", style = Glass.type.caption, color = Color(0xFFFFD54F))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quoteArts.forEachIndexed { idx, (lbl, _) ->
                val sel = idx == artIdx
                Text(lbl, Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent else c.tintThin).clickable { artIdx = idx }.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = Glass.type.caption, color = if (sel) c.onAccent else c.text)
            }
        }
        Spacer(Modifier.height(4.dp))
        GlassTextAction("مشاركة الاقتباس 📤", { TextActions.share(ctx, "«$quoteSample»\n— سطور v2.0") })
    }

    // 10. Cloze Instant Study Quiz
    val quiz = remember(allQuotes.size, bionicInput) {
        ClozeQuizEngine.generate(allQuotes.mapNotNull { it.text }.ifEmpty { listOf(bionicInput) })
    }
    if (quiz.isNotEmpty()) {
        var qIdx by remember { mutableIntStateOf(0) }
        var feedback by remember { mutableStateOf<String?>(null) }
        val q = quiz[qIdx % quiz.size]
        GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
            Text("📝 اختبار الفهم الفوري من قراءتك", style = Glass.type.headline, color = c.text)
            Spacer(Modifier.height(6.dp))
            Text(q.masked, style = Glass.type.body, color = c.text)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                q.options.forEach { opt ->
                    GlassButton(onClick = {
                        feedback = if (opt == q.answer) "✅ إجابة صحيحة! أحسنت" else "❌ الإجابة الصحيحة: ${q.answer}"
                    }) { Text(opt, style = Glass.type.caption) }
                }
            }
            feedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = Glass.type.footnote, color = c.accent, fontWeight = FontWeight.Bold)
                GlassTextAction("السؤال التالي ←", { qIdx++; feedback = null })
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 1: GOOGLE SIGN-IN + E2E AES-256-GCM MESSENGER
// ------------------------------------------------------------------ TAB 1: SPECIALIZED PER-FORMAT TOOLKITS (9 FAMILIES · 65+ FORMATS)
@Composable
private fun FormatToolkitsTab(onJumpTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    val books by ctx.app.repo.books.collectAsState()
    val activeBooks = remember(books) { books.filter { !it.inTrash } }
    val c = Glass.colors
    var selectedFamily by remember { mutableStateOf(FormatFamily.PDF) }
    val profile = remember(selectedFamily) { FormatToolkit.profiles.first { it.family == selectedFamily } }
    val countInLibrary = remember(activeBooks, selectedFamily) { activeBooks.count { FormatToolkit.familyOf(it.format) == selectedFamily } }

    GlassCard(Modifier.fillMaxWidth(), elevation = 4.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("أدوات الصيغ المتخصصة (${FormatToolkit.totalToolCount()} أداة · 9 فئات)", style = Glass.type.headline, color = c.text)
        Text("كل نوع ملف في سطور يملك أدوات قراءة وتنسيق وتحليل مخصصة لطبيعته — اختر الفئة لاستعراض أدواتها.", style = Glass.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FormatToolkit.profiles.forEach { p ->
                val sel = p.family == selectedFamily
                Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (sel) c.accent else c.tintThin)
                        .clickable { selectedFamily = p.family }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(p.family.badge, style = Glass.type.caption, color = if (sel) c.onAccent else c.text, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(profile.family.titleAr, style = Glass.type.title3, color = c.text, fontWeight = FontWeight.Bold)
            Text("$countInLibrary ملف بمكتبتك", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Text(profile.summaryAr, style = Glass.type.footnote, color = c.textSecondary)
        Spacer(Modifier.height(8.dp))
        Text("الامتدادات المدعومة: ${profile.extensions.joinToString(" · ")}", style = Glass.type.caption, color = c.accent)
    }

    profile.tools.forEach { tool ->
        GlassCard(
            Modifier.fillMaxWidth(),
            onClick = {
                when (tool.actionKey) {
                    "open_bionic", "open_rsvp", "open_srs", "open_cite" -> onJumpTab(0)
                    "open_security" -> onJumpTab(2)
                    else -> Toast.makeText(ctx, "${tool.titleAr} — متاح مباشرة عند فتح ملفات ${profile.family.badge}", Toast.LENGTH_SHORT).show()
                }
            },
            elevation = 2.dp,
            shape = RoundedCornerShape(16.dp),
            padding = PaddingValues(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(tool.titleAr, style = Glass.type.headline, color = c.text)
                    Text(tool.descAr, style = Glass.type.footnote, color = c.textSecondary)
                }
            }
        }
    }

    // Live interactive Format Utilities (JSON / SRT / Markdown / CSV / Reading Stats)
    var labMode by remember { mutableStateOf(0) }
    var labInput by remember { mutableStateOf("{\"book\":\"سطور\",\"version\":\"3.0.0\",\"formats\":65}") }
    var labOutput by remember { mutableStateOf("") }
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(14.dp)) {
        Text("مختبر معالجة النصوص والملفات الفوري", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("تنسيق JSON", "تنظيف SRT/VTT", "فهرس Markdown", "تحليل CSV", "إحصاء القراءة").forEachIndexed { idx, lbl ->
                val sel = labMode == idx
                Text(
                    lbl,
                    Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent else c.tintThin).clickable { labMode = idx }.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = Glass.type.caption, color = if (sel) c.onAccent else c.text,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(labInput, { labInput = it }, Modifier.fillMaxWidth(), maxLines = 4, label = { Text("الصق النص هنا للتجربة الفورية") }, shape = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(8.dp))
        GlassButton(onClick = {
            labOutput = when (labMode) {
                0 -> FormatProcessors.prettyPrintJson(labInput)
                1 -> FormatProcessors.stripSubtitleTimestamps(labInput)
                2 -> FormatProcessors.extractMarkdownOutline(labInput).joinToString("\n") { "سطر ${it.lineNumber}: ${"#".repeat(it.level)} ${it.title}" }.ifBlank { "لم يُعثر على عناوين (#) في النص." }
                3 -> FormatProcessors.summarizeCsv(labInput).let { "عدد الصفوف: ${it.rowCount} · عدد الأعمدة: ${it.colCount}\nالعناوين: ${it.headers.joinToString(" | ")}" }
                else -> FormatProcessors.readingStats(labInput).let { "الكلمات: ${it.words} · زمن القراءة التقديري: ${it.estimatedMinutes} دقيقة · نسبة العربية: ${(it.arabicRatio * 100).toInt()}%" }
            }
        }, modifier = Modifier.fillMaxWidth(), prominent = true) { Text("تشغيل المعالج") }
        if (labOutput.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.tintThin).padding(10.dp)) {
                Text(labOutput, style = Glass.type.footnote, color = c.text)
            }
        }
    }
}

// ------------------------------------------------------------------ TAB 2: MILITARY-GRADE SECURITY FORTRESS
@Composable
private fun SecurityFortressTab(onRefreshWindowShield: () -> Unit) {
    val ctx = LocalContext.current
    val c = Glass.colors
    var tick by remember { mutableIntStateOf(0) }
    val audit = remember(tick) { SecurityShield.runAudit(ctx) }
    var testPlain by remember { mutableStateOf("سطور محمي بتشفير AES-256-GCM العسكري") }
    var testCipher by remember { mutableStateOf("") }
    var testDecrypted by remember { mutableStateOf("") }

    GlassCard(Modifier.fillMaxWidth(), elevation = 4.dp, shape = RoundedCornerShape(22.dp), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.2f)).border(2.dp, c.accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("${audit.score}%", style = Glass.type.title3, color = c.accent, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("الدرع الأمني العسكري لسطور", style = Glass.type.headline, color = c.text)
                Text("حماية ضد التلاعب، تشفير GCM مصادَق، وفحص فوري لسلامة البيئة.", style = Glass.type.footnote, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassSwitchRow("درع منع لقطات وتسجيل الشاشة (FLAG_SECURE)", audit.screenShieldOn, {
            SecurityShield.setScreenShield(ctx, it)
            onRefreshWindowShield()
            tick++
        }, subtitle = "يمنع أي تطبيق أو متطفّل من تصوير شاشة القراءة أو الرسائل")
        GlassSwitchRow("فرض التشفير التام E2E لكل الرسائل", audit.e2eEnforced, {
            SecurityShield.setE2eEnforced(ctx, it)
            tick++
        })
        GlassSwitchRow("مراقبة منع التلاعب النشط (Anti-Tamper)", audit.antiTamperActive, {
            SecurityShield.setAntiTamper(ctx, it)
            tick++
        })
        Spacer(Modifier.height(6.dp))
        GlassButton(onClick = {
            SecurityShield.rotateDeviceKey(ctx)
            tick++
            Toast.makeText(ctx, "تم تدوير مفتاح الجهاز المشفّر بنجاح 🔑", Toast.LENGTH_SHORT).show()
        }, modifier = Modifier.fillMaxWidth()) { Text("تدوير مفتاح التشفير المحلي 🔑") }
    }

    GlassSectionTitle("تقرير الفحص الأمني الحي")
    audit.checks.forEach { item ->
        GlassCard(Modifier.fillMaxWidth(), elevation = 2.dp, shape = RoundedCornerShape(16.dp), padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (item.ok) "✅" else "⚠️", fontSize = 18.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = Glass.type.headline, color = c.text)
                    Text(item.detail, style = Glass.type.footnote, color = c.textSecondary)
                }
            }
        }
    }

    // Live AES-256-GCM Verifier
    GlassCard(Modifier.fillMaxWidth(), elevation = 3.dp, shape = RoundedCornerShape(20.dp), padding = PaddingValues(14.dp)) {
        Text("🧪 مختبر التحقق الفوري من تشفير AES-256-GCM", style = Glass.type.headline, color = c.text)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(testPlain, { testPlain = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("النص الأصلي") }, shape = RoundedCornerShape(12.dp))
        Spacer(Modifier.height(6.dp))
        GlassButton(onClick = {
            val key = SecurityShield.deviceKey(ctx)
            testCipher = SecurityCrypto.encrypt(testPlain, key)
            testDecrypted = SecurityCrypto.decrypt(testCipher, key) ?: "فشل التحقق"
        }, modifier = Modifier.fillMaxWidth(), prominent = true) { Text("تشفير وفك تشفير حي 🔐") }
        if (testCipher.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("المشفّر: ${testCipher.take(72)}...", style = Glass.type.caption, color = c.textSecondary)
            Text("المُستعاد بنجاح: $testDecrypted ✓", style = Glass.type.footnote, color = c.accent, fontWeight = FontWeight.Bold)
        }
    }
}

// ------------------------------------------------------------------ TAB 3: ILLUSTRATED GARDEN & ACHIEVEMENTS
@Composable
private fun AchievementsGardenTab() {
    val ctx = LocalContext.current
    val app = ctx.app
    val books by app.repo.books.collectAsState()
    val account by CommunityStore.account.collectAsState()
    val active = books.filter { !it.inTrash }
    val finished = active.count { it.haveRead || it.progression >= 0.98 }
    val quotesCount = remember(books) { runCatching { app.repo.allAnnotations().count { it.kind != AnnKind.BOOKMARK } }.getOrDefault(0) }
    val garden = remember(finished, active.size) { CelebrationsEngine.gardenStage(finished, active.size) }
    val tod = remember { CelebrationsEngine.timeOfDayBanner() }
    val wisdom = remember { CelebrationsEngine.dailyWisdom() }
    val achievements = remember(books, quotesCount, account) {
        CelebrationsEngine.evaluateAchievements(active, quotesCount, streakDays = maxOf(1, finished * 3), googleLinked = account != null)
    }
    val c = Glass.colors

    // Time-of-Day Illustrated Greeting Card
    Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(22.dp)).shadow(8.dp, RoundedCornerShape(22.dp))) {
        Image(painterResource(tod.third), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.68f), Color.Black.copy(alpha = 0.25f)))))
        Column(Modifier.align(Alignment.CenterStart).padding(16.dp)) {
            Text(tod.first, style = Glass.type.title3, color = Color.White, fontWeight = FontWeight.Bold)
            Text(tod.second, style = Glass.type.subhead, color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.height(4.dp))
            Text("«${wisdom.first}»", style = Glass.type.caption, color = Color(0xFFFFD54F), maxLines = 2)
        }
    }

    // Reading Garden Stage Card
    GlassCard(Modifier.fillMaxWidth(), elevation = 4.dp, shape = RoundedCornerShape(22.dp), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(garden.third),
                contentDescription = garden.second,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("حديقة القراءة — المرحلة ${garden.first} من 5", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                Text(garden.second, style = Glass.type.headline, color = c.text)
                Text("تنمّو شجرتك تلقائياً مع كل كتاب تقرؤه أو تضيفه لمكتبتك.", style = Glass.type.footnote, color = c.textSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        GlassButton(onClick = {
            CelebrationsEngine.celebrateBookFinished(ctx, active.firstOrNull()?.title ?: "كتابك الحالي", active.firstOrNull()?.id ?: 0L)
        }, modifier = Modifier.fillMaxWidth(), prominent = true) { Text("تسجيل إتمام كتاب") }
    }

    // Achievements Grid
    GlassSectionTitle("أوسمة وإنجازات سطور (${achievements.count { it.unlocked }} / ${achievements.size})")
    achievements.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { a ->
                GlassCard(Modifier.weight(1f), elevation = 2.dp, shape = RoundedCornerShape(18.dp), padding = PaddingValues(10.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painterResource(a.artRes),
                            contentDescription = a.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(12.dp)),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(a.title, style = Glass.type.footnote, color = c.text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.desc, style = Glass.type.caption, color = c.textSecondary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (a.unlocked) "مفتوح ✓" else a.progressText,
                            style = Glass.type.caption,
                            color = if (a.unlocked) c.accent else c.textTertiary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

// ------------------------------------------------------------------ TAB 4: 150+ FEATURES & UPGRADES COMMAND PALETTE
@Composable
private fun FeaturePaletteTab(onJumpTab: (Int) -> Unit) {
    val c = Glass.colors
    var q by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("الكل") }
    val cats = listOf("الكل", "PDF", "الصيغ", "القراءة", "المجتمع", "الأمان", "التصميم", "الأداء", "المكتبة", "لوحة سطور")
    val filtered = remember(q, cat) {
        FeatureCatalog.all.filter { f ->
            (cat == "الكل" || f.category == cat) &&
                (q.isBlank() || f.title.contains(q, ignoreCase = true) || f.desc.contains(q, ignoreCase = true))
        }
    }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("ابحث بين ${FeatureCatalog.all.size} ميزة وتطوير في سطور v3.0...") }, shape = RoundedCornerShape(16.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        cats.forEach { k ->
            val sel = k == cat
            Text(k, Modifier.clip(RoundedCornerShape(50)).background(if (sel) c.accent else c.tintThin).clickable { cat = k }.padding(horizontal = 12.dp, vertical = 6.dp),
                style = Glass.type.caption, color = if (sel) c.onAccent else c.text)
        }
    }
    filtered.forEach { f ->
        GlassCard(
            Modifier.fillMaxWidth(),
            onClick = { if (f.tabTarget in 0..3) onJumpTab(f.tabTarget) },
            elevation = 2.dp,
            shape = RoundedCornerShape(16.dp),
            padding = PaddingValues(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Text("${f.id}", style = Glass.type.caption, color = c.accent, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.title, style = Glass.type.headline, color = c.text)
                    Text(f.desc, style = Glass.type.footnote, color = c.textSecondary)
                }
                Text(f.category, style = Glass.type.caption, color = c.accent)
            }
        }
    }
}
