package app.sutoor.reader.reader.b

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.sutoor.reader.R
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.ui.glass.*
import kotlin.math.roundToInt

/**
 * "Sutoor tools" sheet: every Track-B option grouped in four pages (reading, PDF, notes, accessibility & comfort),
 * opened from ⋮ and from the reading-settings card.
 */
@Composable
fun ToolsSheet(rb: ReaderBActions, h: ReaderHost, inline: Boolean = false) {
    val b = rb.b
    val close = { b.sheet.value = false; b.sheetPage.value = BPage.ROOT }
    val body: @Composable ColumnScope.() -> Unit = {
        when (b.sheetPage.value) {
            BPage.ROOT -> RootPage(rb, h)
            BPage.READING -> ReadingPage(rb)
            BPage.PDF -> PdfPage(rb, h)
            BPage.NOTES -> NotesPage(rb, h)
            BPage.ACCESS -> AccessPage(rb)
        }
        Spacer(Modifier.height(18.dp).navigationBarsPadding())
    }
    if (inline) Column(Modifier.fillMaxWidth(), content = body)
    else GlassSheet(onDismiss = close, skipPartiallyExpanded = true, content = body)
}

@Composable
private fun PageHeader(rb: ReaderBActions, title: Int) {
    val c = Glass.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassBarIcon(onClick = { rb.b.sheetPage.value = BPage.ROOT }, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) }
        Text(stringResource(title), style = Glass.type.title3, color = c.text)
    }
}

@Composable
private fun NavRow(icon: ImageVector, title: Int, sub: Int, onClick: () -> Unit) {
    val c = Glass.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = Glass.type.headline, color = c.text)
            Text(stringResource(sub), style = Glass.type.footnote, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (rtl) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.textTertiary)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, sub: String? = null, onClick: () -> Unit) {
    val c = Glass.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.text.copy(alpha = 0.85f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Glass.type.body, color = c.text)
            sub?.let { Text(it, style = Glass.type.footnote, color = c.textSecondary) }
        }
    }
}

@Composable
private fun RootPage(rb: ReaderBActions, h: ReaderHost) {
    val c = Glass.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val locked = h.ui.screenLocked.value
    Text(stringResource(R.string.b_tools), style = Glass.type.title2, color = c.text, modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp))
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        // v4.0 Direct Working Power Tools — visible immediately right inside "أدوات سطور"!
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BChip(locked, {
                rb.b.sheet.value = false
                h.toggleScreenLock()
            }, if (locked) "🔓 فك قفل الشاشة" else "🔒 قفل شاشة الرواية", Modifier.weight(1f))
            BChip(false, {
                rb.b.sheet.value = false
                rb.openFontStudio()
            }, "🔤 108+ خط", Modifier.weight(1f))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BChip(false, {
                rb.b.sheet.value = false
                h.trackD("ai")
            }, "✨ الذكاء الاصطناعي", Modifier.weight(1f))
            BChip(h.ui.ttsActive.value, {
                rb.b.sheet.value = false
                if (h.ui.ttsActive.value) h.ttsStop() else h.ttsStart()
            }, if (h.ui.ttsActive.value) "⏹ إيقاف الصوت" else "🔊 قراءة صوتية", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        NavRow(Icons.Outlined.AutoStories, R.string.b_page_reading, R.string.b_page_reading_sub) { rb.b.sheetPage.value = BPage.READING }
        if (h.ui.isPdf.value) NavRow(Icons.Outlined.PictureAsPdf, R.string.b_page_pdf, R.string.b_page_pdf_sub) { rb.b.sheetPage.value = BPage.PDF }
        NavRow(Icons.Outlined.FormatQuote, R.string.b_page_notes, R.string.b_page_notes_sub) { rb.b.sheetPage.value = BPage.NOTES }
        NavRow(Icons.Outlined.Accessibility, R.string.b_page_access, R.string.b_page_access_sub) { rb.b.sheetPage.value = BPage.ACCESS }
        Spacer(Modifier.height(4.dp))
        // Direct gateways to Sutoor Advanced Study Lab, Format Toolkits, and Live Encrypted Community Chat
        ActionRow(Icons.Default.Bolt, "مختبر القراءة السريعة والدراسة (RSVP · Bionic · SM-2 · الأصوات المحيطية)", "أدوات الدراسة والتركيز ومزج الأصوات مباشرة") {
            rb.b.sheet.value = false
            runCatching { ctx.startActivity(app.sutoor.reader.v2.SutoorV2Activity.intent(ctx, 0)) }
        }
        ActionRow(Icons.Outlined.Layers, "أدوات الصيغ المتخصصة (+65 صيغة)", "أدوات مخصصة لكل نوع ملف: PDF، EPUB، مانجا، أوفيس، أكواد وترجمات") {
            rb.b.sheet.value = false
            runCatching { ctx.startActivity(app.sutoor.reader.v2.SutoorV2Activity.intent(ctx, 1)) }
        }
        ActionRow(Icons.Outlined.Forum, "مجتمع سطور والدردشة المشفّرة", "ناقش الكتاب في غرف القراءة أو أرسله لصديق") {
            rb.b.sheet.value = false
            runCatching { ctx.startActivity(app.sutoor.reader.community.CommunityActivity.intent(ctx, 1)) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- reading
@Composable
private fun ReadingPage(rb: ReaderBActions) {
    val s by rb.bSettings.collectAsState()
    val b = rb.b
    PageHeader(rb, R.string.b_page_reading)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassBox(null) {
            ActionRow(Icons.Default.PlayCircleOutline, stringResource(if (b.autoScroll.value) R.string.b_autoscroll_stop else R.string.b_autoscroll), stringResource(R.string.b_autoscroll_sub)) { rb.toggleAutoScroll() }
            Stepperish(stringResource(R.string.b_speed), s.autoScrollSpeed.toString(), { rb.setAutoScrollSpeed(s.autoScrollSpeed - 1) }, { rb.setAutoScrollSpeed(s.autoScrollSpeed + 1) })
        }
        val spreads = listOf("auto", "never", "always")
        val spreadLabels = mapOf("auto" to stringResource(R.string.b_spread_auto), "never" to stringResource(R.string.b_spread_never), "always" to stringResource(R.string.b_spread_always))
        GlassDropdown(stringResource(R.string.b_spread), s.spread, spreads, { spreadLabels.getValue(it) }, { v -> rb.updateB { it.copy(spread = v) } })
        val notes = listOf("popup", "follow")
        val noteLabels = mapOf("popup" to stringResource(R.string.b_fn_popup), "follow" to stringResource(R.string.b_fn_follow))
        GlassDropdown(stringResource(R.string.b_footnotes), s.footnotes, notes, { noteLabels.getValue(it) }, { v -> rb.updateB { it.copy(footnotes = v) } })
        val anims = listOf("slide", "fade", "curl", "none")
        val animLabels = mapOf("slide" to stringResource(R.string.b_anim_slide), "fade" to stringResource(R.string.b_anim_fade), "curl" to stringResource(R.string.b_anim_curl), "none" to stringResource(R.string.b_anim_none))
        GlassDropdown(stringResource(R.string.b_page_anim), s.pageAnim, anims, { animLabels.getValue(it) }, { v -> rb.updateB { it.copy(pageAnim = v) } })
        GlassBox(null) {
            GlassSwitchRow(stringResource(R.string.b_key_flip), s.keyFlip, { v -> rb.updateB { it.copy(keyFlip = v) } }, subtitle = stringResource(R.string.b_key_flip_sub))
            GlassSwitchRow(stringResource(R.string.b_image_viewer), s.imageViewer, { v -> rb.updateB { it.copy(imageViewer = v) } }, subtitle = stringResource(R.string.b_image_viewer_sub))
            GlassSwitchRow(stringResource(R.string.b_per_book), s.perBook, { v -> rb.updateB { it.copy(perBook = v) } }, subtitle = stringResource(R.string.b_per_book_sub))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BChip(false, { rb.makeStyleDefault() }, stringResource(R.string.b_make_default))
            BChip(false, { rb.resetBookStyle() }, stringResource(R.string.b_reset_book_style))
        }
        GlassBox(stringResource(R.string.b_my_fonts)) {
            if (b.userFonts.value.isEmpty()) Text(stringResource(R.string.b_my_fonts_empty), style = Glass.type.footnote, color = Glass.colors.textSecondary)
            b.userFonts.value.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { rb.useUserFont(if (s.userFont == f) "" else f) }.padding(vertical = 6.dp)) {
                    Icon(if (s.userFont == f) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked, null, tint = Glass.colors.accent)
                    Spacer(Modifier.width(10.dp))
                    Text(f, style = Glass.type.body, color = Glass.colors.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GlassBarIcon(onClick = { rb.removeUserFont(f) }, contentDescription = stringResource(R.string.delete)) { Icon(Icons.Outlined.DeleteOutline, null, tint = Glass.colors.textSecondary) }
                }
            }
            ActionRow(Icons.Default.Add, stringResource(R.string.b_add_font), stringResource(R.string.b_add_font_sub)) { rb.pickUserFont() }
        }
    }
}

@Composable
private fun Stepperish(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    val c = Glass.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(label, Modifier.weight(1f), style = Glass.type.subhead, color = c.text)
        GlassBarIcon(onClick = minus, contentDescription = "−") { Icon(Icons.Default.RemoveCircleOutline, null, tint = c.text) }
        Text(value, Modifier.widthIn(min = 48.dp), style = Glass.type.subhead, color = c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        GlassBarIcon(onClick = plus, contentDescription = "+") { Icon(Icons.Default.AddCircleOutline, null, tint = c.text) }
    }
}

// ---------------------------------------------------------------------------------------------------- PDF
@Composable
private fun PdfPage(rb: ReaderBActions, h: ReaderHost) {
    val s by rb.bSettings.collectAsState()
    val rs by h.settings.collectAsState()
    val b = rb.b
    PageHeader(rb, R.string.b_page_pdf)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val engines = listOf("sutoor", "readium")
        val engineLabels = mapOf("sutoor" to stringResource(R.string.b_engine_sutoor), "readium" to stringResource(R.string.b_engine_basic))
        GlassDropdown(stringResource(R.string.b_pdf_engine), s.pdfEngine, engines, { engineLabels.getValue(it) }, { v -> rb.updateB { it.copy(pdfEngine = v) } })
        if (s.pdfEngine != "sutoor") Text(stringResource(R.string.b_engine_reopen), style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(horizontal = 8.dp))
        if (b.pdfEngine.value) {
            GlassBox(null) {
                GlassSwitchRow(stringResource(R.string.pdf_smart_crop), rs.pdfSmartCrop, { v -> h.updateSettings { it.copy(pdfSmartCrop = v) } }, subtitle = stringResource(R.string.b_crop_sub))
                if (rs.pdfSmartCrop) Row(Modifier.padding(start = 8.dp, bottom = 4.dp)) { BChip(false, { rb.pdfResetCrop() }, stringResource(R.string.b_crop_again)) }
                GlassSwitchRow(stringResource(R.string.pdf_smart_split), rs.pdfSmartSplit, { v -> h.updateSettings { it.copy(pdfSmartSplit = v) } }, subtitle = stringResource(R.string.b_split_sub))
                GlassSwitchRow(stringResource(R.string.pdf_two_pages), rs.pdfTwoPages, { v -> h.updateSettings { it.copy(pdfTwoPages = v) } }, subtitle = stringResource(R.string.b_two_pages_sub))
                GlassSwitchRow(stringResource(R.string.pdf_lock_zoom), rs.pdfLockZoom, { v -> h.updateSettings { it.copy(pdfLockZoom = v) } }, subtitle = stringResource(R.string.b_lock_zoom_sub, (s.pdfZoom * 100).roundToInt()))
                GlassSwitchRow(stringResource(R.string.b_enhance), s.pdfEnhance, { v -> rb.updateB { it.copy(pdfEnhance = v) } }, subtitle = stringResource(R.string.b_enhance_sub))
            }
            GlassBox(null) {
                ActionRow(Icons.Outlined.GridView, stringResource(R.string.b_thumbnails), stringResource(R.string.b_thumbnails_sub)) {
                    b.sheet.value = false; b.thumbnails.value = true
                }
                ActionRow(Icons.AutoMirrored.Outlined.ChromeReaderMode, stringResource(R.string.b_mobile_view), stringResource(if (b.pdfHasText.value) R.string.b_mobile_view_sub else R.string.b_reflow_scanned)) {
                    b.sheet.value = false; rb.openReflow()
                }
                ActionRow(Icons.Outlined.DocumentScanner, stringResource(R.string.b_ocr_page), stringResource(R.string.b_ocr_sub)) {
                    b.sheet.value = false; rb.pdfOcr(b.pdfPage.intValue..b.pdfPage.intValue)
                }
                ActionRow(Icons.AutoMirrored.Outlined.LibraryBooks, stringResource(R.string.b_ocr_book), stringResource(R.string.b_ocr_book_sub)) {
                    b.sheet.value = false; rb.pdfOcr(0 until b.pdfPages.intValue)
                }
                ActionRow(Icons.Outlined.Draw, stringResource(R.string.b_ink), stringResource(R.string.b_ink_sub)) { rb.setInkMode(true) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- notes
@Composable
private fun NotesPage(rb: ReaderBActions, h: ReaderHost) {
    val s by rb.bSettings.collectAsState()
    val b = rb.b
    PageHeader(rb, R.string.b_page_notes)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val names = mapOf("highlight" to R.string.b_hl_highlight, "underline" to R.string.b_hl_underline, "squiggly" to R.string.b_hl_squiggly, "strike" to R.string.b_hl_strike)
        GlassDropdown(stringResource(R.string.b_hl_default), s.hlStyle, HlPalette.styles, { stringResource(names.getValue(it)) }, { v -> rb.updateB { it.copy(hlStyle = v) } })
        GlassBox(null) {
            GlassSwitchRow(stringResource(R.string.b_safe_palette), s.safePalette, { v -> rb.updateB { it.copy(safePalette = v) } }, subtitle = stringResource(R.string.b_safe_palette_sub))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(8.dp)) {
                HlPalette.readEra.forEachIndexed { i, col ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ColorDot(androidx.compose.ui.graphics.Color(HlPalette.display(col, s.safePalette)), false, {}, 26.dp)
                        Text(HlPalette.symbols[i], style = Glass.type.caption, color = Glass.colors.textSecondary)
                    }
                }
            }
        }
        GlassBox(null) {
            ActionRow(Icons.Outlined.IosShare, stringResource(R.string.b_export_title), stringResource(R.string.b_export_sub)) { b.sheet.value = false; b.exportOpen.value = true }
            ActionRow(Icons.Outlined.PhotoCamera, stringResource(R.string.b_camera_quote), stringResource(R.string.b_camera_quote_sub)) { b.sheet.value = false; rb.cameraQuote() }
            ActionRow(Icons.Outlined.Image, stringResource(R.string.b_quote_card), stringResource(R.string.b_quote_card_sub)) {
                val q = h.ui.annotations.value.lastOrNull { it.kind != app.sutoor.reader.data.AnnKind.BOOKMARK && !it.text.isNullOrBlank() }
                b.sheet.value = false
                if (q != null) b.quoteCard.value = q else h.ui.openNavTab.intValue = 2
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- accessibility & comfort
@Composable
private fun AccessPage(rb: ReaderBActions) {
    val s by rb.bSettings.collectAsState()
    PageHeader(rb, R.string.b_page_access)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassBox(null) {
            GlassSwitchRow(stringResource(R.string.b_a11y_preset), s.a11yPreset, { v -> rb.accessibilityPreset(v) }, subtitle = stringResource(R.string.b_a11y_preset_sub))
            GlassSwitchRow(stringResource(R.string.b_high_contrast), s.highContrast, { v -> rb.updateB { it.copy(highContrast = v) } }, subtitle = stringResource(R.string.b_high_contrast_sub))
        }
        GlassBox(stringResource(R.string.b_ruler)) {
            GlassSwitchRow(stringResource(R.string.b_ruler_on), s.ruler, { v -> rb.updateB { it.copy(ruler = v) } }, subtitle = stringResource(R.string.b_ruler_sub))
            if (s.ruler) Stepperish(stringResource(R.string.b_ruler_lines), s.rulerLines.toString(), { rb.updateB { it.copy(rulerLines = (it.rulerLines - 1).coerceAtLeast(1)) } }, { rb.updateB { it.copy(rulerLines = (it.rulerLines + 1).coerceAtMost(6)) } })
        }
        GlassBox(stringResource(R.string.b_warm)) {
            val modes = listOf("off", "on", "schedule")
            val labels = listOf(stringResource(R.string.b_warm_off), stringResource(R.string.b_warm_on), stringResource(R.string.b_warm_schedule))
            BChoice(labels, modes.indexOf(s.warm).coerceAtLeast(0), { i -> rb.updateB { it.copy(warm = modes[i]) } }, Modifier.fillMaxWidth().padding(4.dp))
            if (s.warm == "schedule") {
                GlassSwitchRow(stringResource(R.string.b_warm_sun), s.warmSun, { v -> rb.updateB { it.copy(warmSun = v) } }, subtitle = stringResource(R.string.b_warm_sun_sub))
                if (!s.warmSun) {
                    Stepperish(stringResource(R.string.b_warm_from), hm(s.warmFrom), { rb.updateB { it.copy(warmFrom = (it.warmFrom - 30).mod(1440)) } }, { rb.updateB { it.copy(warmFrom = (it.warmFrom + 30).mod(1440)) } })
                    Stepperish(stringResource(R.string.b_warm_to), hm(s.warmTo), { rb.updateB { it.copy(warmTo = (it.warmTo - 30).mod(1440)) } }, { rb.updateB { it.copy(warmTo = (it.warmTo + 30).mod(1440)) } })
                }
            }
            if (s.warm != "off") {
                Text(stringResource(R.string.b_warm_strength), style = Glass.type.subhead, color = Glass.colors.text, modifier = Modifier.padding(horizontal = 8.dp))
                GlassSlider(((s.warmStrength - 0.1f) / 0.6f).coerceIn(0f, 1f), { v -> rb.updateB { it.copy(warmStrength = 0.1f + v * 0.6f) } }, Modifier.padding(horizontal = 8.dp))
            }
        }
        GlassBox(stringResource(R.string.b_dyslexia)) {
            GlassSwitchRow(stringResource(R.string.b_dyslexic_font), s.dyslexic, { v -> rb.updateB { it.copy(dyslexic = v, userFont = if (v) "" else it.userFont) } }, subtitle = stringResource(R.string.b_dyslexic_font_sub))
            Text(stringResource(R.string.b_letter_spacing, (s.letterSpacing * 100).roundToInt()), style = Glass.type.subhead, color = Glass.colors.text, modifier = Modifier.padding(horizontal = 8.dp))
            GlassSlider((s.letterSpacing / 0.5).toFloat().coerceIn(0f, 1f), { v -> rb.updateB { it.copy(letterSpacing = ((v * 0.5) * 100).roundToInt() / 100.0) } }, Modifier.padding(horizontal = 8.dp))
            Text(stringResource(R.string.b_word_spacing, (s.wordSpacing * 100).roundToInt()), style = Glass.type.subhead, color = Glass.colors.text, modifier = Modifier.padding(horizontal = 8.dp))
            GlassSlider((s.wordSpacing / 1.0).toFloat().coerceIn(0f, 1f), { v -> rb.updateB { it.copy(wordSpacing = (v * 100).roundToInt() / 100.0) } }, Modifier.padding(horizontal = 8.dp))
            Text(stringResource(R.string.b_arabic_spacing_note), style = Glass.type.footnote, color = Glass.colors.textSecondary, modifier = Modifier.padding(8.dp))
        }
        val motions = listOf("system", "on", "off")
        val mLabels = mapOf("system" to stringResource(R.string.b_motion_system), "on" to stringResource(R.string.b_motion_on), "off" to stringResource(R.string.b_motion_off))
        GlassDropdown(stringResource(R.string.b_reduce_motion), s.reduceMotion, motions, { mLabels.getValue(it) }, { v -> rb.updateB { it.copy(reduceMotion = v) } })
    }
}

private fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

/** Chip that grows with the text (large font scales up to 200 % never clip it, #127). */
@Composable
fun BChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    val c = Glass.colors
    val bg = if (selected) c.accent.copy(alpha = if (c.dark) 0.62f else 0.86f) else c.tintThin
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = Glass.type.subhead, color = if (selected) c.onAccent else c.text) }
}

/** Segmented choice whose height follows the text size. */
@Composable
fun BChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Glass.colors
    Row(modifier.clip(RoundedCornerShape(50)).background(c.tintThin).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (i == selected) c.accent.copy(alpha = if (c.dark) 0.62f else 0.86f) else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = androidx.compose.ui.semantics.Role.Tab) { onSelect(i) }.heightIn(min = 34.dp).padding(vertical = 6.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) { Text(o, style = Glass.type.subhead, color = if (i == selected) c.onAccent else c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}
