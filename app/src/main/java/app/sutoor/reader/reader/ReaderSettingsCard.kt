package app.sutoor.reader.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.R
import app.sutoor.reader.i18n.localizedName // [track-c]
import app.sutoor.reader.ui.isArabic
import app.sutoor.reader.ui.glass.*
import kotlin.math.roundToInt

/**
 * ReadEra's reading-settings card: a drop-down card anchored under ⚙ (not a bottom sheet), each control in its own
 * box with a small caps label, fixed order, and a GENERAL SETTINGS footer. Separate reflowable and fixed-layout (PDF) variants.
 */
@Composable
fun ReaderSettingsCard(h: ReaderHost, modifier: Modifier = Modifier, onGeneral: () -> Unit) {
    val s by h.settings.collectAsState()
    val fixed = h.ui.isFixed.value
    val c = Glass.colors
    val ar = isArabic()
    val rb = (h as? app.sutoor.reader.reader.b.ReaderBHost)?.readerB // [track-b]
    val bs = rb?.bSettings?.collectAsState()?.value
    val engine = rb?.b?.pdfEngine?.value == true
    val ctx = androidx.compose.ui.platform.LocalContext.current // [track-c] theme names from resources
    Column(
        modifier.widthIn(max = 400.dp).fillMaxWidth(0.86f).heightIn(max = 620.dp)
            .glass(RoundedCornerShape(GlassTokens.radiusM), tint = c.tintStrong.copy(alpha = 0.97f), elevation = 20.dp),
    ) {
        val scroll = rememberScrollState()
        Column(Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (fixed) R.string.settings_fixed else R.string.settings_reflowable).uppercase(), Modifier.fillMaxWidth().padding(4.dp),
                style = Glass.type.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = ReadEra.Link, textAlign = TextAlign.Center)
            val horizontal = stringResource(R.string.flip_horizontal); val vertical = stringResource(R.string.flip_vertical)
            val quick = stringResource(R.string.quick_switch)
            if (!fixed) {
                GlassDropdown(stringResource(R.string.page_flipping), s.scroll, listOf(false, true), { if (it) vertical else horizontal }, { v -> h.updateSettings { it.copy(scroll = v) } })
                GlassDropdown(stringResource(R.string.color_mode), s.themeId, ReaderThemes.all.map { it.id } + "__quick", { if (it == "__quick") quick else ReaderThemes.byId(it).localizedName(ctx) }, { id ->
                    if (id == "__quick") h.toggleDayNight() else h.updateSettings { it.copy(themeId = id, themePrev = it.themeId) }
                }, leading = { id -> if (id != "__quick") { ColorDot(androidx.compose.ui.graphics.Color(ReaderThemes.byId(id).bg), false, {}, 18.dp); Spacer(Modifier.width(8.dp)) } })
                // [track-b] "My fonts" (#27) appear after the bundled fonts; picking any font clears the other kind
                val userFonts = rb?.b?.userFonts?.value.orEmpty().map { "user:$it" }
                val fontValue = bs?.userFont?.takeIf { it.isNotBlank() }?.let { "user:$it" } ?: s.fontId
                GlassDropdown(stringResource(R.string.font_face), fontValue, ReaderFonts.all.map { it.id } + userFonts, { if (it.startsWith("user:")) "✦ " + it.removePrefix("user:").substringBeforeLast('.') else ReaderFonts.byId(it).label }, { id ->
                    if (id.startsWith("user:")) rb?.useUserFont(id.removePrefix("user:")) else { rb?.let { r -> if (r.bSettings.value.userFont.isNotBlank() || r.bSettings.value.dyslexic) r.updateB { it.copy(userFont = "", dyslexic = false) } }; h.updateSettings { it.copy(fontId = id) } }
                })
                GlassStepperBox(stringResource(R.string.font_size), "${(s.fontSize * 100).roundToInt()}%",
                    { h.updateSettings { it.copy(fontSize = maxOf(0.5, ((it.fontSize - 0.1) * 10).roundToInt() / 10.0)) } },
                    { h.updateSettings { it.copy(fontSize = minOf(3.5, ((it.fontSize + 0.1) * 10).roundToInt() / 10.0)) } })
                GlassBox(stringResource(R.string.font_thickness)) {
                    GlassSlider(((s.fontWeight - 0.4) / 1.6).toFloat().coerceIn(0f, 1f), { v -> h.updateSettings { it.copy(fontWeight = ((0.4 + v * 1.6) * 20).roundToInt() / 20.0, publisherStyles = false) } })
                }
                GlassStepperBox(stringResource(R.string.line_spacing), "${(s.lineHeight * 100 / 1.6).roundToInt()}%",
                    { h.updateSettings { it.copy(lineHeight = maxOf(1.0, ((it.lineHeight - 0.1) * 10).roundToInt() / 10.0), publisherStyles = false) } },
                    { h.updateSettings { it.copy(lineHeight = minOf(2.8, ((it.lineHeight + 0.1) * 10).roundToInt() / 10.0), publisherStyles = false) } })
                val aligns = listOf("justify_h", "justify", "start", "center", "end", "original")
                val alignLabels = mapOf("justify_h" to stringResource(R.string.align_justify_hyph), "justify" to stringResource(R.string.align_justify), "start" to stringResource(R.string.align_start),
                    "center" to stringResource(R.string.align_center), "end" to stringResource(R.string.align_end), "original" to stringResource(R.string.align_original))
                val cur = when { s.align == "justify" && s.hyphenation -> "justify_h"; else -> s.align }
                GlassDropdown(stringResource(R.string.text_align), cur, aligns, { alignLabels.getValue(it) }, { k ->
                    h.updateSettings { when (k) { "justify_h" -> it.copy(align = "justify", hyphenation = true, publisherStyles = false); "justify" -> it.copy(align = "justify", hyphenation = false, publisherStyles = false); else -> it.copy(align = k, publisherStyles = false) } }
                })
                GlassBox(null) {
                    GlassSwitchRow(stringResource(R.string.page_margins), s.marginsOn, { v -> h.updateSettings { it.copy(marginsOn = v) } })
                    if (s.marginsOn) Stepper(stringResource(R.string.margins), "%.2f".format(s.pageMargins),
                        { h.updateSettings { it.copy(pageMargins = maxOf(0.0, it.pageMargins - 0.25)) } }, { h.updateSettings { it.copy(pageMargins = minOf(4.0, it.pageMargins + 0.25)) } })
                }
                GlassBox(stringResource(R.string.paragraph)) {
                    Stepper(stringResource(R.string.paragraph_spacing), "%.2f".format(s.paragraphSpacing),
                        { h.updateSettings { it.copy(paragraphSpacing = maxOf(0.0, it.paragraphSpacing - 0.25), publisherStyles = false) } }, { h.updateSettings { it.copy(paragraphSpacing = minOf(3.0, it.paragraphSpacing + 0.25), publisherStyles = false) } })
                    Stepper(stringResource(R.string.paragraph_indent), if (s.paragraphIndent < 0) stringResource(R.string.by_default) else "%.1f".format(s.paragraphIndent),
                        { h.updateSettings { it.copy(paragraphIndent = if (it.paragraphIndent <= 0) -1.0 else it.paragraphIndent - 0.5, publisherStyles = false) } },
                        { h.updateSettings { it.copy(paragraphIndent = minOf(3.0, if (it.paragraphIndent < 0) 0.0 else it.paragraphIndent + 0.5), publisherStyles = false) } })
                    GlassSwitchRow(stringResource(R.string.hyphenation), s.hyphenation, { v -> h.updateSettings { it.copy(hyphenation = v, publisherStyles = false) } })
                }
                GlassBox(null) { GlassSwitchRow(stringResource(R.string.single_column), !s.twoColumns, { v -> h.updateSettings { it.copy(twoColumns = !v) } }, subtitle = stringResource(R.string.single_column_sub)) }
                val dirs = listOf("auto", "ltr", "rtl", "vertical")
                val dirLabels = mapOf("auto" to stringResource(R.string.dir_auto), "ltr" to stringResource(R.string.dir_ltr), "rtl" to stringResource(R.string.dir_rtl), "vertical" to stringResource(R.string.dir_vertical))
                GlassDropdown(stringResource(R.string.text_direction), s.direction, dirs, { dirLabels.getValue(it) }, { d -> h.updateSettings { it.copy(direction = d) } })
                GlassBox(null) { GlassSwitchRow(stringResource(R.string.publisher_styles), s.publisherStyles, { v -> h.updateSettings { it.copy(publisherStyles = v) } }) }
                if (rb != null) NativeSutoorPowerSwitches(h, rb, bs, isPdf = false)
            } else {
                GlassDropdown(stringResource(R.string.page_flipping), s.pdfScroll, listOf(true, false), { if (it) vertical else horizontal }, { v -> h.updateSettings { it.copy(pdfScroll = v) } })
                GlassDropdown(stringResource(R.string.color_mode), s.pdfThemeId, ReaderThemes.all.map { it.id } + "__quick", { if (it == "__quick") quick else ReaderThemes.byId(it).localizedName(ctx) }, { id ->
                    if (id == "__quick") h.toggleDayNight() else h.updateSettings { it.copy(pdfThemeId = id, pdfThemePrev = it.pdfThemeId) }
                }, leading = { id -> if (id != "__quick") { ColorDot(androidx.compose.ui.graphics.Color(ReaderThemes.byId(id).bg), false, {}, 18.dp); Spacer(Modifier.width(8.dp)) } })
                val fits = mapOf("width" to stringResource(R.string.fit_width), "page" to stringResource(R.string.fit_page))
                GlassDropdown(stringResource(R.string.zoom), s.pdfFit, fits.keys.toList(), { fits.getValue(it) }, { f -> h.updateSettings { it.copy(pdfFit = f) } })
                GlassBox(null) {
                    GlassSwitchRow(stringResource(R.string.pdf_invert), s.pdfInvertImages, { v -> h.updateSettings { it.copy(pdfInvertImages = v) } })
                    // [track-b] live with the Sutoor PDF engine (#34-#36); disabled only on the basic Readium engine
                    val off = stringResource(R.string.b_needs_engine)
                    GlassSwitchRow(stringResource(R.string.pdf_two_pages), s.pdfTwoPages, { v -> h.updateSettings { it.copy(pdfTwoPages = v) } }, subtitle = if (engine) stringResource(R.string.b_two_pages_sub) else off, enabled = engine)
                    GlassSwitchRow(stringResource(R.string.pdf_smart_crop), s.pdfSmartCrop, { v -> h.updateSettings { it.copy(pdfSmartCrop = v) } }, subtitle = if (engine) stringResource(R.string.b_crop_sub) else off, enabled = engine)
                    GlassSwitchRow(stringResource(R.string.pdf_smart_split), s.pdfSmartSplit, { v -> h.updateSettings { it.copy(pdfSmartSplit = v) } }, subtitle = if (engine) stringResource(R.string.b_split_sub) else off, enabled = engine)
                    GlassSwitchRow(stringResource(R.string.pdf_lock_zoom), s.pdfLockZoom, { v -> h.updateSettings { it.copy(pdfLockZoom = v) } }, subtitle = if (engine) stringResource(R.string.b_lock_zoom_sub, ((bs?.pdfZoom ?: 1f) * 100).roundToInt()) else off, enabled = engine)
                    if (engine) GlassSwitchRow(stringResource(R.string.b_enhance), bs?.pdfEnhance == true, { v -> rb?.updateB { it.copy(pdfEnhance = v) } }, subtitle = stringResource(R.string.b_enhance_sub))
                }
                if (rb != null) NativeSutoorPowerSwitches(h, rb, bs, isPdf = true)
            }
        }
        // Sticky footer: a visible rule (stronger while content continues underneath, e.g. at 200 % font) so rows never
        // look like they slide into the footer actions.
        FooterDivider(strong = scroll.canScrollForward)
        if (rb != null) GlassTextAction(stringResource(R.string.b_more_tools), { rb.b.sheet.value = true }, ReadEra.Link) // [track-b]
        GlassTextAction(stringResource(R.string.general_settings).uppercase(), onGeneral, Glass.colors.text)
    }
}

/**
 * Native Sutoor in-book switches matching the exact visual style of the original settings card (GlassBox + GlassSwitchRow).
 * Every toggle acts IMMEDIATELY on the open book without leaving the reader or opening Settings!
 */
@Composable
private fun NativeSutoorPowerSwitches(
    h: ReaderHost,
    rb: app.sutoor.reader.reader.b.ReaderBActions,
    bs: app.sutoor.reader.reader.b.ReaderBSettings?,
    isPdf: Boolean,
) {
    val ambient by app.sutoor.reader.v2.AmbientMixerEngine.state.collectAsState()
    GlassBox(null) {
        GlassSwitchRow(
            "القراءة الصوتية (صوت Google)",
            h.ui.ttsActive.value,
            { on -> if (on) h.ttsStart() else h.ttsStop() },
            subtitle = "قراءة فورية للرواية بأحدث صوت عصبي من Google",
        )
        if (isPdf) {
            GlassSwitchRow(
                "وضع النص المرن (تغيير الخط والترجمة)",
                rb.b.reflow.value,
                { on -> if (on) rb.openReflow() else rb.b.reflow.value = false },
                subtitle = "يعرض نص PDF بخطك المختار من الـ 108 خط مع الترجمة",
            )
        }
        GlassSwitchRow(
            "القراءة البيونية السريعة",
            rb.b.bionicMode.value,
            { on ->
                rb.b.bionicMode.value = on
                if (on && isPdf && !rb.b.reflow.value) rb.openReflow()
            },
            subtitle = "إبراز بداية كل كلمة لتسريع القراءة والتركيز داخل الكتاب",
        )
        GlassSwitchRow(
            "الأصوات المحيطية للتركيز",
            ambient.playing,
            { on -> if (on != ambient.playing) app.sutoor.reader.v2.AmbientMixerEngine.toggle() },
            subtitle = "صوت مطر هادئ وضوضاء بنية أثناء القراءة بلا إنترنت",
        )
        GlassSwitchRow(
            "مسطرة القراءة والتركيز",
            bs?.ruler == true,
            { v -> rb.updateB { it.copy(ruler = v) } },
            subtitle = "تُبرز السطور التي تقرؤها وتخفّت ما حولها",
        )
        GlassSwitchRow(
            "الضوء الدافئ المريح للعين",
            bs?.warm == "on",
            { v -> rb.updateB { it.copy(warm = if (v) "on" else "off") } },
            subtitle = "مرشّح دافئ يقلل إجهاد العين في القراءة الطويلة",
        )
        GlassSwitchRow(
            "التمرير التلقائي للرواية",
            rb.b.autoScroll.value,
            { on -> if (on != rb.b.autoScroll.value) rb.toggleAutoScroll() },
            subtitle = "يمرّر الصفحات تلقائياً بالسرعة التي تفضلها",
        )
        GlassSwitchRow(
            "قفل شاشة القراءة الكامل",
            h.ui.screenLocked.value,
            { on -> if (on != h.ui.screenLocked.value) h.toggleScreenLock() },
            subtitle = "يخفي القوائم ويمنع اللمسات الجانبية أثناء القراءة",
        )
    }
}

@Composable
private fun FooterDivider(strong: Boolean) = androidx.compose.material3.HorizontalDivider(
    thickness = 1.dp,
    color = if (strong) Glass.colors.text.copy(alpha = 0.28f) else Glass.colors.separator,
)

@Composable
private fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    val c = Glass.colors
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = Glass.type.subhead, color = c.text)
        GlassBarIcon(onClick = minus, contentDescription = "−") { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.RemoveCircleOutline, null, tint = c.text) }
        Text(value, Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center, style = Glass.type.subhead, color = c.text)
        GlassBarIcon(onClick = plus, contentDescription = "+") { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.AddCircleOutline, null, tint = c.text) }
    }
}
