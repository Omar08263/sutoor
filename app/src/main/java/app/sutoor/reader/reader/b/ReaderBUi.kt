package app.sutoor.reader.reader.b

import app.sutoor.reader.integration.QuoteTagsRow
import app.sutoor.reader.modes.ModeController

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.sutoor.reader.R
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.reader.ReaderThemes
import app.sutoor.reader.ui.glass.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Track-B layer drawn inside the reader overlay (one hook in ReaderOverlay): comfort filters (warm light, reading
 * ruler), auto-scroll controls, footnote popup, image/table viewer, PDF selection & pen bars, thumbnails, mobile view,
 * export, quote cards, camera quotes, password prompts, and the Sutoor tools sheet.
 */
@Composable
fun ReaderBLayer(h: ReaderHost) {
    val rb = (h as? ReaderBHost)?.readerB ?: return
    val b = rb.b
    val s by rb.bSettings.collectAsState()
    val rs by h.settings.collectAsState()

    // ---------------------------------------------------------------- comfort filters (never intercept touches)
    var warm by remember { mutableFloatStateOf(0f) }
    val modeFlags by ModeController.flags.collectAsState() // [integrator] Track E modes: bedtime warm light, focus line
    LaunchedEffect(s.warm, s.warmFrom, s.warmTo, s.warmSun, s.warmStrength, modeFlags.warmLight) { while (true) { warm = maxOf(rb.warmLevel(), modeFlags.warmLight); delay(60_000) } }
    if (warm > 0f) Box(Modifier.fillMaxSize().background(Color(0xFFFF8F00).copy(alpha = (warm * 0.55f).coerceIn(0f, 0.6f))))
    if ((s.ruler || modeFlags.focusLine) && !h.ui.controls.value) ReadingRuler(rb, s, rs.fontSize, rs.lineHeight)

    if (b.autoScroll.value) AutoScrollBar(rb, s)
    if (b.inkMode.value) InkBar(rb)
    b.pdfTextHit.value?.let { PdfSelectionBar(rb, it) }
    b.busy.value?.let { BusyPill(it) }

    // ---------------------------------------------------------------- dialogs & full-screen panels
    b.footnote.value?.let { FootnoteDialog(rb, it) }
    b.viewer.value?.let { ContentViewer(it) { b.viewer.value = null } }
    if (b.thumbnails.value) ThumbnailsScreen(rb)
    if (b.reflow.value) ReflowScreen(rb, h)
    if (b.exportOpen.value) ExportDialog(rb)
    b.quoteCard.value?.let { QuoteCardDialog(rb, it, h.ui.title.value, h.ui.author.value) }
    b.cameraText.value?.let { CameraQuoteDialog(rb, it) }
    b.password.value?.let { PasswordDialog(it) }
    if (b.sheet.value) ToolsSheet(rb, h)
    if (b.fontStudio.value) app.sutoor.reader.reader.fonts.FontStudioSheet(rb, h) { b.fontStudio.value = false }
}

// ==================================================================================================== comfort
@Composable
private fun ReadingRuler(rb: ReaderBActions, s: ReaderBSettings, fontSize: Double, lineHeight: Double) {
    val density = LocalDensity.current
    var hPx by remember { mutableFloatStateOf(0f) }
    val lineH = with(density) { (19.sp * fontSize.toFloat()).toPx() } * lineHeight.toFloat().coerceAtLeast(1.2f)
    val band = lineH * s.rulerLines.coerceIn(1, 6) + with(density) { 8.dp.toPx() }
    var y by remember(s.rulerY) { mutableFloatStateOf(s.rulerY) }
    val cd = stringResource(R.string.b_ruler)
    Box(Modifier.fillMaxSize().onSizeChanged { hPx = it.height.toFloat() }) {
        Canvas(Modifier.fillMaxSize()) {
            val top = (y * size.height - band / 2).coerceIn(0f, size.height - band)
            val veil = Color.Black.copy(alpha = 0.55f)
            drawRect(veil, Offset.Zero, Size(size.width, top))
            drawRect(veil, Offset(0f, top + band), Size(size.width, size.height - top - band))
            drawRect(Color(0xFFFFC107).copy(alpha = 0.9f), Offset(0f, top + band - 3f), Size(size.width, 3f))
        }
        if (hPx > 0f) {
            val top = (y * hPx - band / 2).coerceIn(0f, hPx - band)
            // drag handle (only this small pill takes touches, the page underneath stays tappable)
            Box(
                Modifier.align(Alignment.TopEnd).offset { androidx.compose.ui.unit.IntOffset(0, (top + band / 2).roundToInt() - with(density) { 18.dp.roundToPx() }) }
                    .padding(end = 6.dp).size(36.dp).clip(CircleShape).background(Color(0xFFFFC107).copy(alpha = 0.92f))
                    .semantics { contentDescription = cd }
                    .pointerInput(Unit) {
                        detectDragGestures(onDragEnd = { rb.updateB { it.copy(rulerY = y) } }) { ch, d -> ch.consume(); y = (y + d.y / hPx).coerceIn(0.05f, 0.95f) }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.UnfoldMore, null, tint = Color(0xFF231A00)) }
        }
    }
}

@Composable
private fun AutoScrollBar(rb: ReaderBActions, s: ReaderBSettings) {
    val b = rb.b
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 18.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.glass(RoundedCornerShape(50), tint = Glass.colors.tintStrong, elevation = 12.dp).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val c = Glass.colors
            GlassBarIcon(onClick = { rb.setAutoScrollSpeed(s.autoScrollSpeed - 1) }, contentDescription = stringResource(R.string.b_slower)) { Icon(Icons.Default.Remove, null, tint = c.text) }
            Text(stringResource(R.string.b_speed_n, s.autoScrollSpeed), style = Glass.type.subhead, color = c.text, modifier = Modifier.widthIn(min = 72.dp), textAlign = TextAlign.Center)
            GlassBarIcon(onClick = { rb.setAutoScrollSpeed(s.autoScrollSpeed + 1) }, contentDescription = stringResource(R.string.b_faster)) { Icon(Icons.Default.Add, null, tint = c.text) }
            GlassBarIcon(onClick = { b.autoScrollPaused.value = !b.autoScrollPaused.value; if (!b.autoScrollPaused.value) rb.setAutoScrollSpeed(s.autoScrollSpeed) },
                contentDescription = stringResource(if (b.autoScrollPaused.value) R.string.b_resume else R.string.b_pause)) {
                Icon(if (b.autoScrollPaused.value) Icons.Default.PlayArrow else Icons.Default.Pause, null, tint = c.accent)
            }
            GlassBarIcon(onClick = { rb.toggleAutoScroll() }, contentDescription = stringResource(R.string.b_stop)) { Icon(Icons.Default.Close, null, tint = c.text) }
        }
    }
}

@Composable
private fun BusyPill(text: String) {
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 70.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.glass(RoundedCornerShape(50), tint = Glass.colors.tintStrong, elevation = 10.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Glass.colors.accent)
            Spacer(Modifier.width(10.dp))
            Text(text, style = Glass.type.subhead, color = Glass.colors.text)
        }
    }
}

// ==================================================================================================== PDF bars
@Composable
private fun PdfSelectionBar(rb: ReaderBActions, text: String) {
    val c = Glass.colors
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 16.dp, start = 10.dp, end = 10.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.glass(RoundedCornerShape(GlassTokens.radiusM), tint = c.tintStrong, elevation = 14.dp).padding(8.dp)) {
            Text("«$text»", style = Glass.type.footnote, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BChip(true, { rb.copyPdfSelection("ai") }, "✨ ذكاء سطور")
                listOf(
                    "copy" to R.string.copy, "quote" to R.string.quote, "note" to R.string.note, "translate" to R.string.translate,
                    "dictionary" to R.string.dictionary, "web" to R.string.web_search, "share" to R.string.share,
                ).forEach { (k, label) -> BChip(false, { rb.copyPdfSelection(k) }, stringResource(label)) }
            }
        }
    }
}

@Composable
private fun InkBar(rb: ReaderBActions) {
    val b = rb.b
    val c = Glass.colors
    val colors = listOf(0xFF1565C0.toInt(), 0xFFD32F2F.toInt(), 0xFF2E7D32.toInt(), 0xFF111111.toInt(), 0xFFFFC107.toInt())
    Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp, start = 8.dp, end = 8.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.glass(RoundedCornerShape(50), tint = c.tintStrong, elevation = 12.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            colors.forEach { col -> ColorDot(Color(col), b.inkColor.intValue == col, { rb.setInkPen(col, b.inkWidth.floatValue) }, 26.dp); Spacer(Modifier.width(6.dp)) }
            listOf(2f, 3.5f, 6f).forEach { w ->
                Box(Modifier.size(30.dp).clip(CircleShape).clickable { rb.setInkPen(b.inkColor.intValue, w) }
                    .background(if (b.inkWidth.floatValue == w) c.accent.copy(alpha = 0.25f) else Color.Transparent), contentAlignment = Alignment.Center) {
                    Box(Modifier.size((w * 2.4f).dp).clip(CircleShape).background(c.text))
                }
            }
            GlassBarIcon(onClick = { rb.undoInk() }, contentDescription = stringResource(R.string.b_undo)) { Icon(Icons.AutoMirrored.Filled.Undo, null, tint = c.text) }
            GlassBarIcon(onClick = { rb.saveInkToFile() }, contentDescription = stringResource(R.string.b_ink_save)) {
                Icon(Icons.Default.SaveAlt, null, tint = if (b.inkUnsaved.intValue > 0) c.accent else c.textTertiary)
            }
            GlassBarIcon(onClick = { rb.setInkMode(false) }, contentDescription = stringResource(R.string.b_done)) { Icon(Icons.Default.Check, null, tint = c.text) }
        }
    }
}

// ==================================================================================================== footnote & viewer
@Composable
private fun FootnoteDialog(rb: ReaderBActions, text: String) {
    GlassDialog(onDismiss = { rb.b.footnote.value = null }, title = stringResource(R.string.b_footnote),
        confirm = { GlassTextAction(stringResource(R.string.b_close), { rb.b.footnote.value = null }) },
        dismiss = { GlassTextAction(stringResource(R.string.b_go_to_note), { rb.followFootnote() }, Glass.colors.textSecondary) }) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Text(text, style = Glass.type.body.copy(fontFamily = FontFamily.Serif, lineHeight = 28.sp), color = Glass.colors.text)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ContentViewer(item: ViewerItem, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            when (item) {
                is ViewerItem.Picture -> {
                    var scale by remember { mutableFloatStateOf(1f) }
                    var off by remember { mutableStateOf(Offset.Zero) }
                    Image(
                        item.bitmap.asImageBitmap(), item.alt, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                            .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 6f); off = if (scale <= 1f) Offset.Zero else off + pan } }
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = off.x; translationY = off.y },
                    )
                    item.alt?.let { Text(it, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), color = Color.White.copy(alpha = 0.85f), style = Glass.type.footnote) }
                }
                is ViewerItem.Table -> AndroidView(factory = { ctx ->
                    WebView(ctx).apply {
                        settings.builtInZoomControls = true; settings.displayZoomControls = false; settings.useWideViewPort = true; settings.loadWithOverviewMode = false
                        settings.javaScriptEnabled = false
                        setBackgroundColor(android.graphics.Color.WHITE)
                        val html = "<!doctype html><html><head><meta name='viewport' content='width=device-width, initial-scale=1, maximum-scale=6'>" +
                            "<style>body{margin:16px;font-family:serif;color:#111;background:#fff}table{border-collapse:collapse}td,th{border:1px solid #bbb;padding:6px 10px;white-space:nowrap}" +
                            "img,svg{max-width:none}</style></head><body dir='auto'>${item.html}</body></html>"
                        loadDataWithBaseURL(item.baseUrl, html, "text/html", "utf-8", null)
                    }
                }, modifier = Modifier.fillMaxSize().statusBarsPadding())
            }
            GlassIconButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp), contentDescription = stringResource(R.string.b_close)) {
                Icon(Icons.Default.Close, null, tint = Glass.colors.text)
            }
        }
    }
}

// ==================================================================================================== thumbnails (#37)
@Composable
private fun ThumbnailsScreen(rb: ReaderBActions) {
    val b = rb.b
    val c = Glass.colors
    Dialog(onDismissRequest = { b.thumbnails.value = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(c.tintStrong.copy(alpha = 1f)).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassBarIcon(onClick = { b.thumbnails.value = false }, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = c.text) }
                Text(stringResource(R.string.b_thumbnails), style = Glass.type.headline, color = c.text, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.b_pages_n, b.pdfPages.intValue), style = Glass.type.caption, color = c.textSecondary, modifier = Modifier.padding(end = 16.dp))
            }
            LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items((0 until b.pdfPages.intValue).toList()) { p -> Thumb(rb, p, p == b.pdfPage.intValue) }
            }
        }
    }
}

@Composable
private fun Thumb(rb: ReaderBActions, page: Int, current: Boolean) {
    val c = Glass.colors
    var bmp by remember(page) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(page) { bmp = rb.pdfThumbnail(page, 220) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { rb.pdfGoTo(page) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(8.dp)).background(Color.White)
            .border(if (current) 3.dp else 1.dp, if (current) c.accent else c.separator, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
        }
        Text("${page + 1}", style = Glass.type.caption, color = if (current) c.accent else c.textSecondary, modifier = Modifier.padding(top = 4.dp))
    }
}

// ==================================================================================================== mobile view / reflow (#43 #45)
@Composable
private fun ReflowScreen(rb: ReaderBActions, h: ReaderHost) {
    val b = rb.b
    val rs by h.settings.collectAsState()
    val bs by rb.bSettings.collectAsState()
    val t = ReaderThemes.byId(rs.themeId)
    val fg = Color(t.fg); val bg = Color(t.bg)
    var size by remember { mutableFloatStateOf((18 * rs.fontSize).toFloat()) }
    // read aloud the reflowed text + apply ANY of the 108+ user/bundled fonts directly to PDF Reflow!
    val ctx = LocalContext.current
    val activeFont = remember(bs.userFont, rs.fontId) {
        app.sutoor.reader.reader.fonts.SutoorFontLibrary.resolveComposeFont(ctx, bs.userFont, rs.fontId)
    }
    var speaking by remember { mutableStateOf(false) }
    val tts = remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { tts.value?.stop(); tts.value?.shutdown() } }
    fun speak() {
        val paras = b.reflowPages.value.flatMap { it.paragraphs }
        if (paras.isEmpty()) return
        val start: (android.speech.tts.TextToSpeech) -> Unit = { e ->
            val ar = paras.first().any { it in '\u0600'..'\u06FF' }
            e.language = if (ar) java.util.Locale.forLanguageTag("ar") else java.util.Locale.ENGLISH
            e.setSpeechRate(rs.ttsRate)
            paras.forEachIndexed { i, p -> e.speak(p, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "r$i") }
            speaking = true
        }
        tts.value?.let(start) ?: run {
            var engine: android.speech.tts.TextToSpeech? = null
            engine = android.speech.tts.TextToSpeech(ctx) { st -> if (st == android.speech.tts.TextToSpeech.SUCCESS) engine?.let(start) }
            tts.value = engine
        }
    }
    Dialog(onDismissRequest = { b.reflow.value = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(bg).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassBarIcon(onClick = { b.reflow.value = false }, contentDescription = stringResource(R.string.back)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = fg) }
                Text(stringResource(R.string.b_mobile_view), style = Glass.type.headline, color = fg, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                GlassBarIcon(onClick = { rb.openFontStudio() }, contentDescription = "مكتبة الـ 108 خط") {
                    Icon(Icons.Default.FontDownload, null, tint = fg)
                }
                GlassBarIcon(onClick = {
                    val sample = b.reflowPages.value.firstOrNull()?.paragraphs?.joinToString("\n")?.take(1600).orEmpty()
                    if (sample.isNotBlank()) {
                        b.reflow.value = false
                        rb.openPdfSelectionInAi(sample)
                    }
                }, contentDescription = stringResource(R.string.translate)) {
                    Icon(Icons.Default.Translate, null, tint = fg)
                }
                GlassBarIcon(onClick = { if (speaking) { tts.value?.stop(); speaking = false } else speak() }, contentDescription = stringResource(R.string.read_aloud)) {
                    Icon(if (speaking) Icons.Default.Stop else Icons.Default.RecordVoiceOver, null, tint = fg)
                }
                GlassBarIcon(onClick = { size = (size - 1f).coerceAtLeast(12f) }, contentDescription = "A−") { Text("A−", color = fg, fontWeight = FontWeight.Bold) }
                GlassBarIcon(onClick = { size = (size + 1f).coerceAtMost(40f) }, contentDescription = "A+") { Text("A+", color = fg, fontWeight = FontWeight.Bold) }
            }
            if (b.reflowPages.value.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    if (b.reflowLoading.value) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = fg)
                            Text("جارٍ استخراج النص وتنسيقه بالخط المختار…", style = Glass.type.footnote, color = fg.copy(alpha = 0.78f))
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.DocumentScanner, null, tint = fg.copy(alpha = 0.85f), modifier = Modifier.size(44.dp))
                            Text("هذا الملف مصوّر ولا يحتوي طبقة نص مدمجة", style = Glass.type.headline, color = fg, textAlign = TextAlign.Center)
                            Text("شغّل التعرّف الضوئي OCR الآن لاستخراج النص وقراءته بأي من خطوط سطور الـ 108!", style = Glass.type.footnote, color = fg.copy(alpha = 0.72f), textAlign = TextAlign.Center)
                            GlassButton(onClick = {
                                val cur = b.pdfPage.intValue
                                val end = (cur + 4).coerceAtMost((b.pdfPages.intValue - 1).coerceAtLeast(cur))
                                b.reflow.value = false
                                rb.pdfOcr(cur..end)
                            }, prominent = true) { Text("تشغيل OCR لـ 5 صفحات الآن ✨") }
                        }
                    }
                }
            }
            LazyColumn(contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp)) {
                b.reflowPages.value.forEach { pg ->
                    item(key = "h${pg.page}") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp).clickable { b.reflow.value = false; rb.pdfGoTo(pg.page) }) {
                            Box(Modifier.weight(1f).height(1.dp).background(fg.copy(alpha = 0.18f)))
                            Text("  " + stringResource(R.string.b_page_n, pg.page + 1) + (if (pg.source == "ocr") " · OCR" else "") + "  ", style = Glass.type.caption, color = fg.copy(alpha = 0.6f))
                            Box(Modifier.weight(1f).height(1.dp).background(fg.copy(alpha = 0.18f)))
                        }
                    }
                    items(pg.paragraphs) { para ->
                        if (b.bionicMode.value) {
                            val parts = remember(para) { app.sutoor.reader.v2.BionicEngine.transform(para) }
                            Text(
                                text = androidx.compose.ui.text.buildAnnotatedString {
                                    parts.forEach { p ->
                                        append(androidx.compose.ui.text.AnnotatedString(p.boldPrefix, androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.ExtraBold)))
                                        append(p.rest)
                                        append(" ")
                                    }
                                },
                                color = fg, fontSize = size.sp, lineHeight = (size * rs.lineHeight.toFloat()).sp, fontFamily = activeFont,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = TextAlign.Start,
                            )
                        } else {
                            Text(para, color = fg, fontSize = size.sp, lineHeight = (size * rs.lineHeight.toFloat()).sp, fontFamily = activeFont,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = TextAlign.Start)
                        }
                    }
                }
            }
        }
    }
}

// ==================================================================================================== export (#88 #89)
@Composable
private fun ExportDialog(rb: ReaderBActions) {
    val c = Glass.colors
    val labels = mapOf(
        NotesExport.Format.TXT to R.string.b_fmt_txt, NotesExport.Format.MD to R.string.b_fmt_md, NotesExport.Format.HTML to R.string.b_fmt_html,
        NotesExport.Format.PDF to R.string.b_fmt_pdf, NotesExport.Format.DOCX to R.string.b_fmt_docx, NotesExport.Format.OBSIDIAN to R.string.b_fmt_obsidian,
        NotesExport.Format.NOTION to R.string.b_fmt_notion, NotesExport.Format.ANKI to R.string.b_fmt_anki,
    )
    GlassDialog(onDismiss = { rb.b.exportOpen.value = false }, title = stringResource(R.string.b_export_title),
        confirm = { GlassTextAction(stringResource(R.string.b_close), { rb.b.exportOpen.value = false }) }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            NotesExport.Format.entries.forEach { f ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { rb.export(f) }.padding(vertical = 10.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (f == NotesExport.Format.ANKI) Icons.Outlined.Style else Icons.Outlined.Description, null, tint = c.text.copy(alpha = 0.8f))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(labels.getValue(f)), style = Glass.type.body, color = c.text, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ==================================================================================================== quote card (#85)
@Composable
private fun QuoteCardDialog(rb: ReaderBActions, q: Annotation, title: String, author: String) {
    val ctx = LocalContext.current
    var tpl by remember { mutableStateOf(QuoteCard.templates.first()) }
    val bmp = remember(tpl, q.id) { QuoteCard.render(ctx, tpl, q.text.orEmpty(), title, author, 720) }
    val ar = app.sutoor.reader.ui.isArabic()
    GlassDialog(onDismiss = { rb.b.quoteCard.value = null }, title = stringResource(R.string.b_quote_card),
        confirm = { GlassTextAction(stringResource(R.string.share), { rb.shareQuoteCard(QuoteCard.render(ctx, tpl, q.text.orEmpty(), title, author, 1080)) }) },
        dismiss = { GlassTextAction(stringResource(R.string.b_close), { rb.b.quoteCard.value = null }, Glass.colors.textSecondary) }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(bmp.asImageBitmap(), stringResource(R.string.b_quote_card), Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuoteCard.templates.forEach { t ->
                    BChip(t.id == tpl.id, { tpl = t }, if (ar) t.nameAr else t.nameEn)
                }
            }
        }
    }
}

/** Extra row inside the quote actions dialog: highlight style (#87) and the quote card (#85). */
@Composable
fun QuoteExtras(h: ReaderHost, q: Annotation) {
    val rb = (h as? ReaderBHost)?.readerB ?: return
    val c = Glass.colors
    var style by remember(q.id) { mutableStateOf(rb.styleOf(q)) }
    val names = mapOf("highlight" to R.string.b_hl_highlight, "underline" to R.string.b_hl_underline, "squiggly" to R.string.b_hl_squiggly, "strike" to R.string.b_hl_strike)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HlPalette.styles.forEach { st -> BChip(st == style, { style = st; rb.setStyle(q, st) }, stringResource(names.getValue(st))) }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { h.ui.quote.value = null; rb.b.quoteCard.value = q }.padding(vertical = 9.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Image, null, tint = c.text.copy(alpha = 0.8f)); Spacer(Modifier.width(14.dp)); Text(stringResource(R.string.b_quote_card), style = Glass.type.body, color = c.text)
        }
        QuoteTagsRow(q.id) // [integrator] Track A #10 tags on quotes
    }
}

// ==================================================================================================== camera quote (#86)
@Composable
private fun CameraQuoteDialog(rb: ReaderBActions, text: String) {
    var t by remember(text) { mutableStateOf(text) }
    var note by remember { mutableStateOf("") }
    GlassDialog(onDismiss = { rb.b.cameraText.value = null }, title = stringResource(R.string.b_camera_quote),
        confirm = { GlassTextAction(stringResource(R.string.save), { rb.saveCameraQuote(t, note) }) },
        dismiss = { GlassTextAction(stringResource(R.string.b_close), { rb.b.cameraText.value = null }, Glass.colors.textSecondary) }) {
        CameraQuoteBody(t, { t = it }, note, { note = it })
    }
}

/** Body of the camera-quote dialog (also rendered inline by screenshot tests). */
@Composable
fun CameraQuoteBody(text: String, onText: (String) -> Unit, note: String, onNote: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.b_camera_check), style = Glass.type.footnote, color = Glass.colors.textSecondary)
        OutlinedTextField(text, onText, Modifier.fillMaxWidth().heightIn(min = 120.dp), shape = RoundedCornerShape(14.dp))
        OutlinedTextField(note, onNote, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.write_note)) }, shape = RoundedCornerShape(14.dp))
    }
}

// ==================================================================================================== password (#38)
@Composable
private fun PasswordDialog(req: PasswordRequest) {
    var pw by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(false) }
    GlassDialog(onDismiss = { req.onResult(null, false) }, title = stringResource(R.string.b_pdf_password),
        confirm = { GlassTextAction(stringResource(R.string.b_open), { req.onResult(pw, remember) }) },
        dismiss = { GlassTextAction(stringResource(R.string.b_cancel), { req.onResult(null, false) }, Glass.colors.textSecondary) }) {
        PasswordBody(req, pw, { pw = it }, remember, { remember = it })
    }
}

/** Body of the PDF password dialog (also rendered inline by screenshot tests). */
@Composable
fun PasswordBody(req: PasswordRequest, pw: String, onPw: (String) -> Unit, remember: Boolean, onRemember: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("\u2068" + req.fileName + "\u2069", style = Glass.type.footnote, color = Glass.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (req.wrong) Text(stringResource(R.string.b_wrong_password), style = Glass.type.footnote, color = Color(0xFFFF8A80))
        OutlinedTextField(pw, onPw, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(14.dp))
        GlassSwitchRow(stringResource(R.string.b_remember_password), remember, onRemember, subtitle = stringResource(R.string.b_remember_password_sub))
    }
}
