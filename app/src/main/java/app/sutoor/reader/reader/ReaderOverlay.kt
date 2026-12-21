package app.sutoor.reader.reader

import app.sutoor.reader.integration.ReaderGLayer

import androidx.compose.animation.AnimatedVisibility
import app.sutoor.reader.i18n.localDigits // [track-c]
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sutoor.reader.R
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.ui.ChoiceDialog
import app.sutoor.reader.ui.CollectionsDialog
import app.sutoor.reader.ui.ReviewDialog
import app.sutoor.reader.ui.glass.*
import app.sutoor.reader.reader.b.QuoteExtras
import app.sutoor.reader.reader.b.ReaderBHost
import app.sutoor.reader.reader.b.ReaderBLayer
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

enum class ReaderPanel { NONE, SETTINGS, NAV, SEARCH }

/**
 * Reader chrome in ReadEra's structure (docs/READERA_TEARDOWN.md §2.4), drawn with the glass system:
 * top bar ← · 🔊 · 🔍 · ☰ · ⚙ · ⋮ over Title / Author / "Section n - page x/y", brightness strip, bottom bar
 * ▦ go-to-page · "x of y" · ⟳ orientation · 📌 history with a chapter-ticked slider, page-history chips,
 * drop-down reading-settings card, Contents/Bookmarks/Quotes screen, search bar, TTS player, coach marks.
 */
@Composable
fun ReaderOverlay(h: ReaderHost, initialPanel: ReaderPanel = ReaderPanel.NONE, initialNavTab: Int = 0) {
    val ui = h.ui
    val s by h.settings.collectAsState()
    var panel by remember { mutableStateOf(initialPanel) }
    var navTab by remember { mutableIntStateOf(initialNavTab) }
    var dialog by remember { mutableStateOf<String?>(null) } // goto | orientation | review | collections
    var stripOpen by remember { mutableStateOf(true) }
    val theme = ReaderThemes.byId(if (ui.isFixed.value) s.pdfThemeId else s.themeId)
    val pageFg = Color(theme.fg)
    val gc = Glass.colors
    val tealBars = gc.barTint.isSpecified
    // perf-reading-2026-12: chrome over the page is SOLID. A 94 % tint + film grain let the text underneath bleed through
    // and read as noise; nothing on the reading screen may blur, refract or grain the book content.
    val chromeTint = if (tealBars) gc.bar.copy(alpha = 1f) else Color(theme.bg).copy(alpha = 1f)
    val fg = if (tealBars) Color.White else pageFg
    val chromeColors = gc.copy(text = fg, textSecondary = fg.copy(alpha = 0.72f), textTertiary = fg.copy(alpha = 0.5f), noiseAlpha = 0f, tintStrong = gc.tintStrong.copy(alpha = 1f))
    var topH by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current

    LaunchedEffect(ui.openNavTab.intValue) { val t = ui.openNavTab.intValue; if (t >= 0) { navTab = t; panel = ReaderPanel.NAV; ui.openNavTab.intValue = -1 } }

    Box(Modifier.fillMaxSize()) { CompositionLocalProvider(LocalGlassHaze provides null) { // no backdrop blur on the reading screen
        if (!ui.ready.value) Box(Modifier.fillMaxSize().background(Color(theme.bg)), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = pageFg) }

        // below-minimum brightness veil (only when user explicitly dims in dark/night reading; never turns Day mode grey!)
        val veil = if (theme.dark) Brightness.veilAlpha(s.brightness) else 0f
        if (veil > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = veil)))

        if (ui.ready.value && !ui.controls.value && panel == ReaderPanel.NONE && !ui.screenLocked.value) {
            PageFooter(h, pageFg, Modifier.align(Alignment.BottomCenter))
            if (ui.bookmarked.value) Icon(Icons.Filled.Bookmark, stringResource(R.string.bookmark), tint = ReadEra.Link,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 14.dp).size(30.dp))
        }

        // ReadEra-style floating "|↔| قفل" Horizontal Pan & Zoom Lock button for PDFs (matches ReadEra screenshot!)
        if (ui.isPdf.value && ui.controls.value && panel == ReaderPanel.NONE) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            PdfPanLockButton(
                locked = s.pdfLockZoom,
                accent = gc.accent,
                onClick = {
                    val next = !s.pdfLockZoom
                    h.updateSettings { it.copy(pdfLockZoom = next) }
                    android.widget.Toast.makeText(
                        ctx,
                        if (next) "تم قفل التحريك" else "تم فك قفل التحريك",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 104.dp),
            )
        }

        // v4.0 Distraction-Free Novel Reading Screen Lock badge (long-press or double-tap to unlock)
        if (ui.screenLocked.value) {
            ScreenLockPill(
                fg = pageFg,
                accent = gc.accent,
                onUnlock = { h.toggleScreenLock() },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 14.dp, bottom = 14.dp),
            )
        }

        CompositionLocalProvider(LocalGlassColors provides chromeColors) {
            // ---------------------------------------------------------------- top chrome
            AnimatedVisibility(!ui.screenLocked.value && ui.controls.value && panel != ReaderPanel.SEARCH && panel != ReaderPanel.NAV, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).onSizeChanged { topH = with(density) { it.height.toDp() } }) {
                Column {
                    ReaderTopBar(h, chromeTint,
                        onSearch = { panel = ReaderPanel.SEARCH },
                        onNav = { navTab = 0; panel = ReaderPanel.NAV },
                        onSettings = { panel = if (panel == ReaderPanel.SETTINGS) ReaderPanel.NONE else ReaderPanel.SETTINGS },
                        onDialog = { dialog = it })
                    BrightnessStrip(h, chromeTint, stripOpen) { stripOpen = it }
                }
            }
            // ---------------------------------------------------------------- bottom chrome
            AnimatedVisibility(!ui.screenLocked.value && ui.controls.value && panel == ReaderPanel.NONE, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                Column {
                    HistoryChips(h)
                    ReaderBottomBar(h, chromeTint, onGoto = { dialog = "goto" }, onOrientation = { dialog = "orientation" })
                }
            }
            if (ui.ttsActive.value && panel == ReaderPanel.NONE) TtsPlayer(h, chromeTint, Modifier.align(Alignment.BottomCenter).padding(bottom = if (ui.controls.value) 140.dp else 0.dp))
        }

        if (panel == ReaderPanel.SETTINGS) {
            Box(Modifier.fillMaxSize().padding(top = topH).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { panel = ReaderPanel.NONE })
            // v1.1 (Omar recording 2026-12-14): the card was cut off by the navigation bar on tablets. It now stays inside the
            // safe area (nav bar + cutout) with a bottom margin; its body scrolls (ReaderSettingsCard) when taller.
            ReaderSettingsCard(h, Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                .padding(top = (topH - 4.dp).coerceAtLeast(0.dp), end = 8.dp, start = 40.dp, bottom = 12.dp)) { panel = ReaderPanel.NONE; h.openGeneralSettings() }
        }
        if (panel == ReaderPanel.SEARCH) CompositionLocalProvider(LocalGlassColors provides chromeColors) { SearchPanel(h, chromeTint) { panel = ReaderPanel.NONE; h.clearSearch() } }
        if (panel == ReaderPanel.NAV) NavScreen(h, navTab, onTab = { navTab = it }) { panel = ReaderPanel.NONE }
        ReaderBLayer(h) // [track-b] comfort filters, auto-scroll, viewers, PDF bars, tools sheet
        ReaderGLayer(h) // [integrator] letter from the past, finish celebration

        if (ui.hintStep.intValue >= 0 && ui.ready.value) HintsOverlay(ui.hintStep.intValue, onNext = { if (ui.hintStep.intValue >= 2) h.hintsDone() else ui.hintStep.intValue++ })
    } }

    when (dialog) {
        "goto" -> GoToPageDialog(ui.totalPositions.intValue, ui.position.intValue, { dialog = null }) { h.goToPosition(it) }
        "orientation" -> ChoiceDialog(stringResource(R.string.screen_orientation), orientationOptions(), s.orientation, { dialog = null }) { h.setOrientation(it) }
        "review" -> ui.book.value?.let { b -> ReviewDialog(b) { dialog = null } }
        "collections" -> ui.book.value?.let { b -> CollectionsDialog(listOf(b)) { dialog = null } }
    }
    ui.editing.value?.let { ann -> NoteDialog(h, ann) }
    ui.quote.value?.let { q -> QuoteActionsDialog(h, q, onAllQuotes = { navTab = 2; panel = ReaderPanel.NAV }) }
}

@Composable
private fun orientationOptions() = listOf(
    "auto" to stringResource(R.string.or_auto), "portrait" to stringResource(R.string.or_portrait), "landscape" to stringResource(R.string.or_landscape),
    "rev_portrait" to stringResource(R.string.or_rev_portrait), "rev_landscape" to stringResource(R.string.or_rev_landscape), "sensor" to stringResource(R.string.or_sensor),
)

// ------------------------------------------------------------------------------------ top bar
@Composable
private fun ReaderTopBar(h: ReaderHost, tint: Color, onSearch: () -> Unit, onNav: () -> Unit, onSettings: () -> Unit, onDialog: (String) -> Unit) {
    val ui = h.ui
    val c = Glass.colors
    var menu by remember { mutableStateOf(false) }
    val info = Chapters.info(ui.positionHrefs.value, ui.position.intValue)
    GlassToolbar(tint = tint, blur = false) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBarIcon(onClick = { h.close() }, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) }
            Spacer(Modifier.weight(1f))
            (h as? ReaderBHost)?.readerB?.let { rb ->
                GlassBarIcon(onClick = { rb.openFontStudio() }, contentDescription = "مكتبة الـ 108 خط") {
                    Icon(Icons.Default.FontDownload, null, tint = c.text)
                }
            }
            if (app.sutoor.reader.stats.TrackD.prefs(androidx.compose.ui.platform.LocalContext.current).aiEnabled) {
                GlassBarIcon(onClick = { h.trackD("ai") }, contentDescription = stringResource(R.string.d_ai)) {
                    Icon(Icons.Default.AutoAwesome, null, tint = c.accent)
                }
            }
            if (ui.ttsAvailable.value) GlassBarIcon(onClick = { if (ui.ttsActive.value) h.ttsToggle() else h.ttsStart() }, contentDescription = stringResource(R.string.read_aloud)) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = if (ui.ttsActive.value) c.accent else c.text)
            }
            if (!ui.isPdf.value || (h as? ReaderBHost)?.readerB?.b?.pdfEngine?.value == true) GlassBarIcon(onClick = onSearch, contentDescription = stringResource(R.string.text_search)) { Icon(Icons.Default.Search, null, tint = c.text) }
            GlassBarIcon(onClick = onNav, contentDescription = stringResource(R.string.contents_bookmarks_quotes)) { Icon(Icons.AutoMirrored.Filled.Toc, null, tint = c.text) }
            GlassBarIcon(onClick = onSettings, contentDescription = stringResource(R.string.reading_settings)) { Icon(Icons.Outlined.Settings, null, tint = c.text) }
            Box {
                GlassBarIcon(onClick = { menu = true }, contentDescription = stringResource(R.string.more)) { Icon(Icons.Default.MoreVert, null, tint = c.text) }
                ReaderMenu(h, menu, { menu = false }, onDialog)
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
            Text(ui.title.value, style = Glass.type.headline.copy(fontWeight = FontWeight.Bold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (ui.author.value.isNotBlank()) Text(ui.author.value, style = Glass.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val section = when {
                info != null -> stringResource(R.string.section_line, info.index, info.page, info.pages)
                ui.chapter.value.isNotBlank() -> ui.chapter.value
                else -> ""
            }
            if (section.isNotBlank()) Text(localDigits(section) + (if (info != null && ui.chapter.value.isNotBlank()) " · ${ui.chapter.value}" else ""), /* [track-c] digits */ style = Glass.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReaderMenu(h: ReaderHost, open: Boolean, dismiss: () -> Unit, onDialog: (String) -> Unit) {
    val b = h.ui.book.value
    GlassMenu(open, dismiss) {
        GlassMenuItem(stringResource(R.string.my_review), { dismiss(); onDialog("review") })
        GlassMenuItem(stringResource(R.string.share_file), { dismiss(); h.shareFile() })
        GlassMenuItem(stringResource(R.string.add_to_favorites), { dismiss(); h.setFlag("favorite", b?.favorite != true) }, checked = b?.favorite == true)
        GlassMenuItem(stringResource(R.string.add_to_to_read), { dismiss(); h.setFlag("to_read", b?.toRead != true) }, checked = b?.toRead == true)
        GlassMenuItem(stringResource(R.string.add_to_have_read), { dismiss(); h.setFlag("have_read", b?.haveRead != true) }, checked = b?.haveRead == true)
        GlassMenuItem(stringResource(R.string.sec_collections), { dismiss(); onDialog("collections") })
        GlassMenuItem(stringResource(R.string.about_document), { dismiss(); h.openAboutDocument() })
        val rb = (h as? ReaderBHost)?.readerB // [track-b]
        if (rb != null) GlassMenuItem(stringResource(R.string.b_tools), { dismiss(); rb.b.sheet.value = true })
        GlassMenuItem(stringResource(R.string.export_notes), { dismiss(); rb?.let { it.b.exportOpen.value = true } ?: h.exportNotes() })
        if (app.sutoor.reader.stats.TrackD.prefs(androidx.compose.ui.platform.LocalContext.current).aiEnabled) GlassMenuItem(stringResource(R.string.d_menu_ai), { dismiss(); h.trackD("ai") }) // [track-d]
        GlassMenuItem(stringResource(R.string.d_menu_listen), { dismiss(); h.trackD("listen") }) // [track-d]
        GlassMenuItem(stringResource(R.string.d_menu_stats), { dismiss(); h.trackD("stats") }) // [track-d]
        GlassMenuItem(stringResource(R.string.day_night), { dismiss(); h.toggleDayNight() })
        GlassMenuItem(stringResource(R.string.move_to_trash), { dismiss(); h.moveToTrash() })
        GlassMenuItem(stringResource(R.string.exit_reading), { dismiss(); h.close() })
    }
}

// ------------------------------------------------------------------------------------ brightness strip
@Composable
private fun BrightnessStrip(h: ReaderHost, tint: Color, open: Boolean, setOpen: (Boolean) -> Unit) {
    val s by h.settings.collectAsState()
    val c = Glass.colors
    Box(Modifier.fillMaxWidth().background(tint)) { // solid (was 82 % of the bar tint → page text showed through)
        if (open) Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBarIcon(onClick = { h.updateSettings { it.copy(brightness = if (it.brightness < 0) 0.5f else -1f) } }, contentDescription = stringResource(R.string.brightness_system)) {
                Icon(if (s.brightness < 0) Icons.Default.BrightnessAuto else Icons.Default.BrightnessMedium, null, tint = if (s.brightness < 0) c.accent else c.text)
            }
            GlassSlider(if (s.brightness < 0) 0.5f else s.brightness, { v -> h.updateSettings { it.copy(brightness = v) } }, Modifier.weight(1f).padding(horizontal = 8.dp), trackTint = c.text.copy(alpha = 0.18f))
            GlassBarIcon(onClick = { setOpen(false) }, contentDescription = stringResource(R.string.collapse)) { Icon(Icons.Default.ExpandLess, null, tint = c.text) }
        } else Box(Modifier.fillMaxWidth().height(24.dp).clickable { setOpen(true) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.ExpandMore, stringResource(R.string.brightness_settings), tint = c.textSecondary, modifier = Modifier.size(20.dp))
        }
    }
}

// ------------------------------------------------------------------------------------ bottom bar
@Composable
private fun ReaderBottomBar(h: ReaderHost, tint: Color, onGoto: () -> Unit, onOrientation: () -> Unit) {
    val ui = h.ui
    val c = Glass.colors
    var drag by remember { mutableStateOf<Float?>(null) }
    val of = stringResource(R.string.of)
    GlassToolbar(tint = tint, blur = false, statusBar = false, navigationBar = true) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassBarIcon(onClick = onGoto, contentDescription = stringResource(R.string.go_to_page)) { Icon(Icons.Default.GridView, null, tint = c.text) }
            Spacer(Modifier.weight(1f))
            val label = drag?.let { d -> if (ui.totalPositions.intValue > 0) "${(d * ui.totalPositions.intValue).toInt().coerceAtLeast(1)} $of ${ui.totalPositions.intValue}" else PageIndicator.percent(d.toDouble()) }
                ?: PageIndicator.label("page", ui.position.intValue, ui.totalPositions.intValue, ui.progression.value, of)
            Text(localDigits(label) /* [track-c] digits */, style = Glass.type.headline, color = c.text, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onGoto).padding(horizontal = 10.dp, vertical = 4.dp))
            Spacer(Modifier.weight(1f))
            GlassBarIcon(onClick = onOrientation, contentDescription = stringResource(R.string.screen_orientation)) { Icon(Icons.Default.ScreenRotation, null, tint = c.text) }
            GlassBarIcon(onClick = { h.pinHistory() }, contentDescription = stringResource(R.string.add_to_history)) { Icon(Icons.Outlined.PushPin, null, tint = c.text) }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 6.dp)) {
            TickMarks(ui.ticks.value, Modifier.matchParentSize())
            GlassSlider(drag ?: ui.progression.value.toFloat(), { drag = it }, Modifier.fillMaxWidth(),
                onValueChangeFinished = { drag?.let { h.goToProgression(it.toDouble()) }; drag = null }, trackTint = c.text.copy(alpha = 0.2f))
        }
    }
}

@Composable
private fun TickMarks(ticks: List<Float>, modifier: Modifier) {
    val c = Glass.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val thumb = 30.dp.toPx(); val travel = size.width - thumb
        val y0 = size.height / 2 - 6.dp.toPx(); val y1 = size.height / 2 + 6.dp.toPx()
        ticks.forEach { t ->
            val x = thumb / 2 + travel * (if (rtl) 1f - t else t)
            drawLine(c.text.copy(alpha = 0.45f), Offset(x, y0), Offset(x, y1), strokeWidth = 1.5.dp.toPx())
        }
    }
}

@Composable
private fun HistoryChips(h: ReaderHost) {
    val ui = h.ui
    if (!ui.canBack.value && !ui.canForward.value) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (ui.canBack.value) GlassChip(false, { h.historyBack() }, "‹ " + stringResource(R.string.to_page, ui.backPage.intValue))
        Spacer(Modifier.weight(1f))
        if (ui.canForward.value) GlassChip(false, { h.historyForward() }, stringResource(R.string.to_page, ui.forwardPage.intValue) + " ›")
    }
}

// ------------------------------------------------------------------------------------ footer page indicator
@Composable
private fun PageFooter(h: ReaderHost, fg: Color, modifier: Modifier) {
    val ui = h.ui
    val s by h.settings.collectAsState()
    val vertical = if (ui.isFixed.value) s.pdfScroll else s.scroll
    val style = if (vertical) s.indicatorVer else s.indicatorHor
    val of = stringResource(R.string.of)
    val text = localDigits(PageIndicator.label(style, ui.position.intValue, ui.totalPositions.intValue, ui.progression.value, of)) // [track-c] digits
    if (style == "none" && !s.showClock) return
    val col = fg.copy(alpha = 0.55f)
    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (style == "dot_line") {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val p = ui.progression.value.toFloat().coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val y = size.height / 2; val x = if (rtl) size.width * (1 - p) else size.width * p
                drawLine(fg.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                drawCircle(fg.copy(alpha = 0.55f), 3.5.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (s.showClock) Text(ui.chapter.value, color = col, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (style != "none") Text(text, color = col, fontSize = 12.sp)
            if (s.showClock) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { Clock(col) } else Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Clock(color: Color) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(20_000) } }
    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(now), color = color, fontSize = 11.sp)
}

// ------------------------------------------------------------------------------------ search bar
@Composable
private fun SearchPanel(h: ReaderHost, tint: Color, close: () -> Unit) {
    val ui = h.ui
    val c = Glass.colors
    var q by remember { mutableStateOf("") }
    var list by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        GlassToolbar(tint = tint, blur = false) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassBarIcon(onClick = close, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) }
                GlassSearchField(q, { q = it }, stringResource(R.string.search_in_book), Modifier.weight(1f), onSearch = { h.search(q); list = true }, autoFocus = true)
                GlassBarIcon(onClick = { h.searchStep(-1); list = false }, contentDescription = stringResource(R.string.previous)) { Icon(Icons.Default.KeyboardArrowUp, null, tint = c.text) }
                GlassBarIcon(onClick = { h.searchStep(1); list = false }, contentDescription = stringResource(R.string.next)) { Icon(Icons.Default.KeyboardArrowDown, null, tint = c.text) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val n = ui.searchResults.value.size
                Text(if (ui.searchIndex.intValue >= 0) "${ui.searchIndex.intValue + 1} / $n" else stringResource(R.string.search_results_n, n), style = Glass.type.caption, color = c.textSecondary, modifier = Modifier.weight(1f))
                if (n > 0) GlassTextAction(stringResource(if (list) R.string.hide_list else R.string.show_list), { list = !list })
            }
            if (ui.searching.value) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = c.accent, trackColor = Color.Transparent)
        }
        if (list && ui.searchResults.value.isNotEmpty()) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f).background(Glass.colors.tintStrong.copy(alpha = 1f))) {
                itemsIndexed(ui.searchResults.value) { i, loc ->
                    val t = loc.text
                    Column(Modifier.fillMaxWidth().clickable { ui.searchIndex.intValue = i - 1; h.searchStep(1); list = false }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        loc.title?.let { Text(it, style = Glass.type.caption, color = c.textSecondary, maxLines = 1) }
                        Text("…${t.before?.takeLast(40).orEmpty()}${t.highlight.orEmpty()}${t.after?.take(40).orEmpty()}…", style = Glass.type.subhead, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = c.separator)
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ TTS player
@Composable
private fun TtsPlayer(h: ReaderHost, tint: Color, modifier: Modifier) {
    val ui = h.ui
    val s by h.settings.collectAsState()
    val c = Glass.colors
    var timerMenu by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.ttsEndAt.longValue) { while (ui.ttsEndAt.longValue > 0) { now = System.currentTimeMillis(); delay(1000) } }
    GlassSurface(modifier.fillMaxWidth().navigationBarsPadding().padding(10.dp), shape = RoundedCornerShape(GlassTokens.radiusM), tint = tint, elevation = 12.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Transport controls keep LTR order in RTL (Material bidi guidance for media); the rest of the bar mirrors.
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassBarIcon(onClick = { h.ttsPrev() }, contentDescription = stringResource(R.string.previous)) { Icon(Icons.Default.SkipPrevious, null, tint = c.text) }
                    GlassBarIcon(onClick = { h.ttsToggle() }, contentDescription = stringResource(R.string.play_pause)) { Icon(if (ui.ttsPlaying.value) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = c.accent) }
                    GlassBarIcon(onClick = { h.ttsNext() }, contentDescription = stringResource(R.string.next)) { Icon(Icons.Default.SkipNext, null, tint = c.text) }
                }
            }
            GlassBarIcon(onClick = { h.ttsStop() }, contentDescription = stringResource(R.string.stop)) { Icon(Icons.Default.Stop, null, tint = c.text) }
            Spacer(Modifier.weight(1f))
            GlassTextAction(app.sutoor.reader.tts.TtsSpeeds.label(s.ttsRate), { // [track-d] 0.5×…3× (#90)
                val nx = app.sutoor.reader.tts.TtsSpeeds.next(s.ttsRate)
                h.updateSettings { it.copy(ttsRate = nx) }
            }, c.text)
            GlassBarIcon(onClick = { h.trackD("listen") }, contentDescription = stringResource(R.string.d_menu_listen)) { Icon(Icons.Default.Tune, null, tint = c.text) } // [track-d]
            Box {
                Row(Modifier.clip(RoundedCornerShape(50)).clickable { timerMenu = true }.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Timer, stringResource(R.string.tts_timer), tint = if (ui.ttsEndAt.longValue > 0) c.accent else c.text)
                    if (ui.ttsEndAt.longValue > 0) Text(" " + SleepTimer.remainingLabel(ui.ttsEndAt.longValue, now), style = Glass.type.caption, color = c.accent)
                }
                GlassMenu(timerMenu, { timerMenu = false }) {
                    SleepTimer.options.forEach { m -> GlassMenuItem(if (m == 0) stringResource(R.string.timer_off) else androidx.compose.ui.res.pluralStringResource(R.plurals.c_minutes, m, m) /* [track-c] plural */, { timerMenu = false; h.ttsTimer(m) }) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ coach marks (own art)
@Composable
private fun HintsOverlay(step: Int, onNext: () -> Unit) {
    val c = Glass.colors
    Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onNext)) {
        if (step == 0) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(84.dp).clip(CircleShape).background(ReadEra.Link.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(ReadEra.Link))
                }
                Spacer(Modifier.height(18.dp))
                GlassSurface(shape = RoundedCornerShape(GlassTokens.radiusM), tint = ReadEra.Bar.copy(alpha = 0.95f), elevation = 12.dp) {
                    Text(stringResource(R.string.hint_center), Modifier.padding(18.dp), style = Glass.type.headline, color = Color.White, textAlign = TextAlign.Center)
                }
            }
        } else {
            val left = step == 1
            // A teal glass curtain falling from the top with a glowing dot in the corner the hint is about.
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.52f).clip(RoundedCornerShape(bottomStart = 48.dp, bottomEnd = 48.dp)).glass(RoundedCornerShape(bottomStart = 48.dp, bottomEnd = 48.dp), tint = ReadEra.Bar.copy(alpha = 0.96f), elevation = 18.dp)) {
                CornerDot(if (left) Alignment.TopStart else Alignment.TopEnd, left)
                Column(Modifier.align(Alignment.Center).padding(horizontal = 36.dp)) {
                    Text(stringResource(if (left) R.string.hint_daynight_title else R.string.hint_bookmark_title), style = Glass.type.title2, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(if (left) R.string.hint_daynight_body else R.string.hint_bookmark_body), style = Glass.type.body, color = Color.White.copy(alpha = 0.9f))
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.hint_tap_continue), style = Glass.type.caption, color = c.accent)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.CornerDot(align: Alignment, physicalLeft: Boolean) {
    // Physical corners (ReadEra does not mirror them in RTL): force LTR placement.
    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.align(if (physicalLeft) Alignment.TopStart else Alignment.TopEnd).offset(x = if (physicalLeft) (-30).dp else 30.dp, y = (-30).dp).size(110.dp).clip(CircleShape).background(ReadEra.Link.copy(alpha = 0.55f)))
            Box(Modifier.align(if (physicalLeft) Alignment.TopStart else Alignment.TopEnd).statusBarsPadding().padding(18.dp).size(16.dp).clip(CircleShape).background(Color.White))
        }
    }
}

// ------------------------------------------------------------------------------------ dialogs
@Composable
private fun GoToPageDialog(total: Int, current: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var v by remember { mutableStateOf(if (current > 0) current.toString() else "") }
    GlassDialog(onDismiss = onDismiss, title = stringResource(R.string.go_to_page),
        confirm = { GlassTextAction(stringResource(R.string.go), { v.toIntOrNull()?.let { onGo(it.coerceIn(1, total.coerceAtLeast(1))) }; onDismiss() }) },
        dismiss = { GlassTextAction(stringResource(R.string.cancel), onDismiss, Glass.colors.textSecondary) }) {
        Column {
            OutlinedTextField(v, { v = it.filter(Char::isDigit).take(6) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { v.toIntOrNull()?.let { onGo(it.coerceIn(1, total.coerceAtLeast(1))) }; onDismiss() }))
            if (total > 0) Text(stringResource(R.string.pages_total, total), style = Glass.type.caption, color = Glass.colors.textSecondary)
        }
    }
}

@Composable
fun NoteDialog(h: ReaderHost, ann: Annotation) {
    var note by remember(ann.id) { mutableStateOf(ann.note.orEmpty()) }
    var color by remember(ann.id) { mutableIntStateOf(ann.color) }
    GlassDialog(onDismiss = { h.ui.editing.value = null }, title = stringResource(R.string.note),
        confirm = { GlassTextAction(stringResource(R.string.save), { h.saveNote(ann, note, color) }) },
        dismiss = { GlassTextAction(stringResource(R.string.delete), { h.deleteAnnotation(ann) }, Color(0xFFFF8A80)) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ann.text?.let { Text("«${it.trim()}»", maxLines = 5, overflow = TextOverflow.Ellipsis, fontSize = 14.sp) }
            QuoteColors(color) { color = it }
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text(stringResource(R.string.write_note)) }, shape = RoundedCornerShape(14.dp))
        }
    }
}

@Composable
fun QuoteColors(selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Highlights.colors.forEach { col -> ColorDot(Color(col), col == selected, { onPick(col) }) }
        if (selected !in Highlights.colors && selected != 0) ColorDot(Color(selected), true, {})
    }
}

/** Tapping an existing quote (ReadEra): Copy · Share · Add note · colour dots · Translate · All quotes · Delete. */
@Composable
private fun QuoteActionsDialog(h: ReaderHost, q: Annotation, onAllQuotes: () -> Unit) {
    val c = Glass.colors
    val text = q.text.orEmpty()
    val dismiss = { h.ui.quote.value = null }
    GlassDialog(onDismiss = dismiss, title = stringResource(R.string.quote), confirm = { GlassTextAction(stringResource(R.string.done), dismiss) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("«${text.trim()}»", maxLines = 5, overflow = TextOverflow.Ellipsis, style = Glass.type.subhead, color = c.text)
            q.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = Glass.type.footnote, color = c.textSecondary) }
            QuoteColors(q.color) { h.setQuoteColor(q, it) }
            QuoteExtras(h, q) // [track-b] highlight style + quote card
            @Composable fun act(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, f: () -> Unit) =
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { f() }.padding(vertical = 9.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = c.text.copy(alpha = 0.8f)); Spacer(Modifier.width(14.dp)); Text(stringResource(label), style = Glass.type.body, color = c.text)
                }
            act(Icons.Default.ContentCopy, R.string.copy) { h.copyText(text); dismiss() }
            act(Icons.Default.Share, R.string.share) { h.shareText(TextActions.quoteText(text, h.ui.title.value, h.ui.author.value, q.note)); dismiss() }
            act(Icons.Outlined.EditNote, R.string.add_note) { h.ui.quote.value = null; h.ui.editing.value = q }
            act(Icons.Default.Translate, R.string.translate) { h.translate(text); dismiss() }
            act(Icons.Default.FormatQuote, R.string.all_quotes) { dismiss(); onAllQuotes() }
            act(Icons.Outlined.DeleteOutline, R.string.delete) { h.deleteAnnotation(q) }
        }
    }
}

/** ReadEra-style floating "|↔| قفل" button for locking horizontal pan & zoom on PDF pages. */
@Composable
private fun PdfPanLockButton(locked: Boolean, accent: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (locked) accent else Color.White.copy(alpha = 0.94f))
            .border(1.4.dp, if (locked) accent else Color(0xFF005C75), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("|↔|", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = if (locked) Color(0xFF1A1300) else Color(0xFF005C75))
        Text(if (locked) "مقفول" else "قفل", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (locked) Color(0xFF1A1300) else Color(0xFF005C75))
    }
}

/** v4.0 Minimal unobtrusive translucent unlock chip shown only while Novel Screen Lock is engaged. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScreenLockPill(fg: Color, accent: Color, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.56f))
            .border(0.9.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
            .combinedClickable(
                onClick = { android.widget.Toast.makeText(ctx, "اضغط مطوّلاً أو نقرتين لفك قفل الشاشة 🔓", android.widget.Toast.LENGTH_SHORT).show() },
                onLongClick = onUnlock,
                onDoubleClick = onUnlock,
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Default.Lock, "قفل الشاشة", tint = accent, modifier = Modifier.size(14.dp))
        Text("مقفول · اضغط مطوّلاً للفك", style = Glass.type.caption, color = Color.White.copy(alpha = 0.92f))
    }
}

/** Shared helper so other files can size things like the reader bars. */
val ReaderBarHeight: Dp = 52.dp
