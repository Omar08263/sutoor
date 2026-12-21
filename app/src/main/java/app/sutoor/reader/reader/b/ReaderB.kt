package app.sutoor.reader.reader.b

import app.sutoor.reader.modes.ModeController

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.drawToBitmap
import androidx.fragment.app.FragmentFactory
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.BuildConfig
import app.sutoor.reader.R
import app.sutoor.reader.app
import app.sutoor.reader.data.AnnKind
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.reader.ReaderHost
import app.sutoor.reader.reader.pdf.FRect
import app.sutoor.reader.reader.pdf.PdfBox
import app.sutoor.reader.reader.pdf.PdfDoc
import app.sutoor.reader.reader.pdf.PdfPageView
import app.sutoor.reader.reader.pdf.PdfTextLogic
import app.sutoor.reader.reader.pdf.ScanImage
import app.sutoor.reader.reader.pdf.SutoorPdfFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.VisualNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.LocalizedString
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Track B controller living beside the reader activity: EPUB extras (#25-#32), the Sutoor PDF engine (#33-#45), notes
 * (#85-#89) and accessibility (#123-#127). The activity only forwards a few calls into it (hooks marked // [track-b]).
 */
@OptIn(ExperimentalReadiumApi::class)
class ReaderB(
    private val act: AppCompatActivity,
    private val host: ReaderHost,
    private val navigator: () -> VisualNavigator?,
    private val publication: () -> Publication?,
    private val book: () -> Book,
) : ReaderBActions, SutoorPdfFragment.Callbacks {

    override val b = ReaderBState()
    private val prefs by lazy { act.prefsB } // lazy: created with the activity, before its context is attached
    override val bSettings: StateFlow<ReaderBSettings> get() = prefs.settings
    private val repo get() = act.app.repo
    private val shared get() = act.app.prefs
    private val scope get() = act.lifecycleScope
    private val db by lazy { BDb.get(act) }

    /** Set by the activity: re-applies highlight decorations after a style change. */
    var refreshAnnotations: () -> Unit = {}

    // ------------------------------------------------------------------ activity results (registered at construction)
    private val fontPicker = act.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importFont(it) } }
    private var photoFile: File? = null
    private val camera = act.registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photoFile?.let { recogniseCamera(it) } }

    private fun toast(res: Int) = Toast.makeText(act, res, Toast.LENGTH_SHORT).show()

    override fun updateB(f: (ReaderBSettings) -> ReaderBSettings) {
        val before = prefs.settings.value
        prefs.update(f)
        val after = prefs.settings.value
        if (before.hlStyle != after.hlStyle || before.safePalette != after.safePalette) refreshAnnotations()
        if (before.pdfEnhance != after.pdfEnhance || before.pageAnim != after.pageAnim) pdfFragment()?.applyConfig()
        if (before.letterSpacing != after.letterSpacing || before.wordSpacing != after.wordSpacing || before.dyslexic != after.dyslexic ||
            before.spread != after.spread || before.highContrast != after.highContrast || before.userFont != after.userFont) resubmit()
        if (before.userFont != after.userFont) { injectedFor = null; injectUserFont() }
    }

    /** Set by the activity: re-submits the navigator preferences (EPUB extras changed). */
    var resubmitPrefs: () -> Unit = {}
    private fun resubmit() = resubmitPrefs()

    // ================================================================== lifecycle
    private var opened = false

    fun onOpened(isEpub: Boolean) {
        opened = true
        refreshUserFonts()
        if (prefs.settings.value.perBook) applyBookStyle()
        // remember typography per book (#31)
        scope.launch {
            var last = shared.reader.value
            shared.reader.collect { s ->
                if (prefs.settings.value.perBook && BookStyle.differs(last, s)) prefs.setBookStyle(book().id, BookStyle.of(s).encode())
                last = s
                pdfFragment()?.applyConfig()
            }
        }
        if (isEpub) scope.launch { navigator()?.currentLocator?.collect { loc -> onLocator(loc) } }
    }

    private fun applyBookStyle() {
        val cur = shared.reader.value
        val base = BookStyle.decode(prefs.defaultStyle, BookStyle.of(cur))
        val style = prefs.bookStyle(book().id)?.let { BookStyle.decode(it, base) } ?: base
        if (style != BookStyle.of(cur)) shared.setReader(style.applyTo(cur))
    }

    override fun makeStyleDefault() { prefs.defaultStyle = BookStyle.of(shared.reader.value).encode(); toast(R.string.b_style_default_done) }

    override fun resetBookStyle() {
        prefs.setBookStyle(book().id, null)
        val cur = shared.reader.value
        shared.setReader(BookStyle.decode(prefs.defaultStyle, BookStyle.of(cur)).applyTo(cur))
        toast(R.string.b_style_reset_done)
    }

    // ================================================================== EPUB preferences (#26 #27 #124 #126)
    fun epub(p: EpubPreferences): EpubPreferences {
        val s = prefs.settings.value
        var out = p.copy(
            spread = when (s.spread) { "never" -> Spread.NEVER; "always" -> Spread.ALWAYS; else -> Spread.AUTO },
            letterSpacing = s.letterSpacing.takeIf { it > 0 },
            wordSpacing = s.wordSpacing.takeIf { it > 0 },
        )
        if (s.userFont.isNotBlank() && File(fontsDir(), s.userFont).exists()) out = out.copy(fontFamily = FontFamily(USER_FAMILY))
        if (s.dyslexic) out = out.copy(fontFamily = FontFamily.OPEN_DYSLEXIC)
        if (s.highContrast) out = out.copy(theme = Theme.DARK, backgroundColor = Color(0xFF000000.toInt()), textColor = Color(0xFFFFFFFF.toInt()), fontWeight = maxOf(p.fontWeight ?: 1.0, 1.25))
        if (s.letterSpacing > 0 || s.wordSpacing > 0) out = out.copy(publisherStyles = false)
        return out
    }

    /** Highlight styles (#87) for EPUB. */
    fun configure(c: EpubNavigatorFragment.Configuration) { c.decorationTemplates = HlStyles.templates() }

    /** Decoration style of an annotation: its own style (or the default), colour-blind-safe palette when enabled. */
    fun decorationStyle(a: Annotation): Decoration.Style {
        val s = prefs.settings.value
        val style = db.styleOf(a.id) ?: "highlight"
        return HlStyles.style(style, HlPalette.display(a.color, s.safePalette), !a.note.isNullOrBlank())
    }

    /** A quote was just created: give it the current default style. */
    fun onAnnotationCreated(id: Long) { val st = prefs.settings.value.hlStyle; if (st != "highlight") db.setStyle(id, st) }

    override fun setStyle(a: Annotation, style: String) { db.setStyle(a.id, HlPalette.normalise(style)); refreshAnnotations() }
    override fun styleOf(a: Annotation): String = db.styleOf(a.id) ?: "highlight"

    // ================================================================== footnotes (#25)
    private var pendingNote: Link? = null

    /** Readium asks before following an internal link; footnotes open in a popup instead. */
    fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean {
        val fc = context as? HyperlinkNavigator.FootnoteContext ?: return true
        if (prefs.settings.value.footnotes != "popup") return true
        val text = runCatching { Jsoup.parse(fc.noteContent).let { d -> d.select("br").append("\\n"); d.select("p,li,div").prepend("\\n"); d.text().replace("\\n", "\n").trim() } }.getOrNull()
        if (text.isNullOrBlank()) return true
        pendingNote = link
        b.footnote.value = text.replace(Regex("\n{3,}"), "\n\n")
        return false
    }

    override fun followFootnote() { val l = pendingNote ?: return; b.footnote.value = null; host.go(l) }

    // ================================================================== taps, keys, flips (#29 #30 #32 #28)
    private var lastTapAt = 0L
    private var lastTapX = 0f; private var lastTapY = 0f

    /** First look at every tap (before the activity's zones). Returns true when Track B consumed it. */
    fun onTap(event: TapEvent): Boolean {
        if (b.autoScroll.value) { b.autoScrollPaused.value = !b.autoScrollPaused.value; if (!b.autoScrollPaused.value) runAutoScroll(); return true }
        val now = System.currentTimeMillis()
        val dbl = now - lastTapAt < 350 && abs(event.point.x - lastTapX) < 60 && abs(event.point.y - lastTapY) < 60
        lastTapAt = if (dbl) 0 else now; lastTapX = event.point.x; lastTapY = event.point.y
        if (dbl && prefs.settings.value.imageViewer && navigator() is EpubNavigatorFragment) { openContentAt(event); return true }
        return false
    }

    /** Side taps when Track B animates the flip itself (fade / curl). */
    fun tapFlip(x: Float, w: Float, vertical: Boolean, byTouch: Boolean): Boolean {
        if (vertical || !byTouch || w <= 0f) return false
        val anim = effectiveAnim()
        if (anim != "fade" && anim != "curl") return false
        val rtl = isRtl()
        val dir = when { x < w * 0.3f -> if (rtl) 1 else -1; x > w * 0.7f -> if (rtl) -1 else 1; else -> return false }
        flip(dir); return true
    }

    fun reduceMotion(): Boolean {
        val scale = runCatching { Settings.Global.getFloat(act.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f)
        return Motion.reduce(prefs.settings.value.reduceMotion, scale)
    }

    private fun effectiveAnim(): String {
        val chosen = prefs.settings.value.pageAnim
        val base = if (!shared.reader.value.flipAnimation && chosen == "slide") "none" else chosen
        if (!ModeController.flags.value.pageTurnAnimations) return "none" // [integrator] Track E: Quran-respect mode
        return Motion.pageAnim(base, reduceMotion())
    }

    private fun isRtl(): Boolean = (navigator() as? OverflowableNavigator)?.overflow?.value?.readingProgression == ReadingProgression.RTL

    /** Turns one page with the chosen animation. Returns false at the book's edge. */
    fun flip(dir: Int): Boolean {
        val nav = navigator() as? OverflowableNavigator ?: return false
        val view = (navigator() as? androidx.fragment.app.Fragment)?.view
        return when (val anim = effectiveAnim()) {
            "fade" -> {
                if (view == null) return go(nav, dir, false)
                view.animate().alpha(0f).setDuration(90).withEndAction { go(nav, dir, false); view.animate().alpha(1f).setDuration(150).start() }.start(); true
            }
            "curl" -> {
                val snap = view?.takeIf { it.width > 0 }?.let { runCatching { it.drawToBitmap() }.getOrNull() }
                val ok = go(nav, dir, false)
                if (ok && snap != null) CurlOverlay.play(act, view, snap, forward = (dir > 0) != isRtl())
                ok
            }
            else -> go(nav, dir, anim == "slide")
        }
    }

    private fun go(nav: OverflowableNavigator, dir: Int, animated: Boolean) = if (dir > 0) nav.goForward(animated) else nav.goBackward(animated)

    /** #29 keyboard & Bluetooth page turners (arrows, PageUp/Down, Space, media and headset keys). */
    fun onKey(e: KeyEvent): Boolean {
        if (!prefs.settings.value.keyFlip || host.ui.controls.value || b.sheet.value || navigator() == null) return false
        val dir = KeyFlip.direction(e.keyCode, isRtl(), e.isShiftPressed)
        if (dir == 0) return false
        if (e.action == KeyEvent.ACTION_DOWN) flip(dir)
        return true
    }

    // ------------------------------------------------------------------ image & table viewer (#32)
    private fun openContentAt(e: TapEvent) {
        val nav = navigator() as? EpubNavigatorFragment ?: return
        val d = act.resources.displayMetrics.density
        val js = """(function(){var e=document.elementFromPoint(${e.point.x / d},${e.point.y / d});if(!e)return null;
            var t=e.closest('table');if(t)return JSON.stringify({k:'table',h:t.outerHTML,b:document.baseURI});
            var i=e.closest('img,image,svg');if(!i)return null;
            if(i.tagName.toLowerCase()=='img')return JSON.stringify({k:'img',s:i.currentSrc||i.src,a:i.alt||''});
            if(i.tagName.toLowerCase()=='image'){var h=i.getAttribute('href')||i.getAttribute('xlink:href');return JSON.stringify({k:'img',s:new URL(h,document.baseURI).href,a:''});}
            return JSON.stringify({k:'table',h:i.outerHTML,b:document.baseURI});})()"""
        scope.launch {
            val raw = runCatching { nav.evaluateJavascript(js) }.getOrNull()
            val json = raw?.takeIf { it != "null" }?.let { runCatching { org.json.JSONObject(org.json.JSONTokener(it).nextValue() as String) }.getOrNull() } ?: return@launch
            when (json.optString("k")) {
                "table" -> { host.setControls(false); b.viewer.value = ViewerItem.Table(json.optString("h"), json.optString("b").ifBlank { null }) }
                "img" -> {
                    val bmp = loadImage(json.optString("s")) ?: return@launch
                    host.setControls(false); b.viewer.value = ViewerItem.Picture(bmp, json.optString("a").ifBlank { null })
                }
            }
        }
    }

    private suspend fun loadImage(src: String): Bitmap? = withContext(Dispatchers.IO) {
        val pub = publication() ?: return@withContext null
        // Readium serves the publication under https://readium/publication/<href>
        val path = src.substringAfter("/publication/", src).substringBefore('#').substringBefore('?')
        val url = Url(Uri.decode(path).let { Uri.encode(it, "/") }) ?: return@withContext null
        val bytes = runCatching { pub.get(url)?.read()?.getOrNull() }.getOrNull() ?: return@withContext null
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    // ------------------------------------------------------------------ auto-scroll (#28)
    private var autoJob: Job? = null
    private var scrollBefore: Boolean? = null

    override fun toggleAutoScroll() {
        if (b.autoScroll.value) { stopAutoScroll(); return }
        b.autoScroll.value = true; b.autoScrollPaused.value = false
        host.setControls(false); b.sheet.value = false
        if (navigator() is EpubNavigatorFragment) {
            val s = shared.reader.value
            if (!s.scroll) { scrollBefore = false; shared.setReader(s.copy(scroll = true)) }
        }
        runAutoScroll()
    }

    override fun setAutoScrollSpeed(level: Int) { updateB { it.copy(autoScrollSpeed = level.coerceIn(1, 10)) }; if (b.autoScroll.value && !b.autoScrollPaused.value) runAutoScroll() }

    private fun runAutoScroll() {
        autoJob?.cancel()
        autoJob = scope.launch {
            delay(350)
            var carry = 0f; var ends = 0; var dwell = 0
            while (isActive && b.autoScroll.value && !b.autoScrollPaused.value) {
                val level = prefs.settings.value.autoScrollSpeed
                when (val nav = navigator()) {
                    is EpubNavigatorFragment -> {
                        val (px, c) = AutoScroll.step(level, 50, carry); carry = c
                        val r = runCatching { nav.evaluateJavascript("(function(){var s=document.scrollingElement||document.documentElement;s.scrollTop+=$px;return (s.scrollTop+window.innerHeight>=s.scrollHeight-2)?'end':'go'})()") }.getOrNull()
                        if (r?.contains("end") == true) { if (++ends >= 20) { ends = 0; if (!nav.goForward(false)) { stopAutoScroll(); break }; delay(500) } } else ends = 0
                        delay(50)
                    }
                    is SutoorPdfFragment -> {
                        val d = act.resources.displayMetrics.density
                        val (px, c) = AutoScroll.step(level, 16, carry); carry = c
                        if (px > 0 && !nav.pageView.nudge(px * d)) {
                            if (nav.pageView.config.vertical) { stopAutoScroll(); break }
                            // fixed pages: turn after a dwell that shortens with the speed (level 1 = 30 s … 10 = 6 s)
                            dwell += 16
                            if (dwell >= (32 - level * 2.6f) * 1000) { dwell = 0; if (!flip(1)) { stopAutoScroll(); break } }
                        }
                        delay(16)
                    }
                    else -> { stopAutoScroll(); break }
                }
            }
        }
    }

    private fun stopAutoScroll() {
        autoJob?.cancel(); b.autoScroll.value = false; b.autoScrollPaused.value = false
        if (scrollBefore == false) { shared.setReader(shared.reader.value.copy(scroll = false)); scrollBefore = null }
    }

    // ------------------------------------------------------------------ my fonts (#27)
    private fun fontsDir() = File(act.filesDir, "user_fonts").apply { mkdirs() }
    private fun refreshUserFonts() { b.userFonts.value = fontsDir().listFiles()?.filter { it.extension.lowercase() in setOf("ttf", "otf") }?.map { it.name }?.sorted().orEmpty() }

    override fun pickUserFont() {
        runCatching { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream")) }
    }

    private fun importFont(uri: Uri) = scope.launch {
        val name = withContext(Dispatchers.IO) {
            runCatching {
                val display = act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "font.ttf"
                val safe = display.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").let { if (it.lowercase().endsWith(".ttf") || it.lowercase().endsWith(".otf")) it else "$it.ttf" }
                val out = File(fontsDir(), safe)
                act.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                if (out.length() !in 1..(8L shl 20)) { out.delete(); return@runCatching null }
                Typeface.createFromFile(out) // throws for broken files
                safe
            }.getOrNull()
        }
        if (name == null) { toast(R.string.b_font_invalid); return@launch }
        refreshUserFonts(); useUserFont(name)
    }

    override fun useUserFont(name: String) { updateB { it.copy(userFont = name, dyslexic = false) } }
    override fun removeUserFont(name: String) { File(fontsDir(), name).delete(); if (prefs.settings.value.userFont == name) updateB { it.copy(userFont = "") }; refreshUserFonts() }

    private var injectedFor: String? = null
    private var fontCss: Pair<String, String>? = null

    private fun onLocator(loc: Locator) {
        val href = loc.href.toString().substringBefore('#')
        if (href != injectedFor) { injectedFor = href; injectUserFont() }
    }

    /** Readium only serves app assets, so a user font is injected into each resource as a data: URL @font-face. */
    private fun injectUserFont() {
        val name = prefs.settings.value.userFont
        val nav = navigator() as? EpubNavigatorFragment ?: return
        if (name.isBlank()) return
        scope.launch {
            val css = fontCss?.takeIf { it.first == name }?.second ?: withContext(Dispatchers.IO) {
                val f = File(fontsDir(), name); if (!f.exists()) return@withContext null
                val mime = if (name.lowercase().endsWith(".otf")) "font/otf" else "font/ttf"
                "@font-face{font-family:'$USER_FAMILY';src:url(data:$mime;base64,${Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)});}"
            }?.also { fontCss = name to it } ?: return@launch
            val js = "(function(){var s=document.getElementById('sutoor-uf');if(!s){s=document.createElement('style');s.id='sutoor-uf';document.head.appendChild(s);}s.textContent=${org.json.JSONObject.quote(css)};return 1})()"
            runCatching { nav.evaluateJavascript(js) }
        }
    }

    // ================================================================== notes (#85-#89)
    private fun doc(): NotesExport.Doc {
        val bk = book()
        return NotesExport.Doc(bk.id, bk.title, bk.author, repo.annotations(bk.id), runCatching { repo.words().filter { it.bookId == bk.id } }.getOrDefault(emptyList()))
    }

    /** Export headings in the UI language (b_nx_* in all 17 locales), not just Arabic/English. */
    private fun exportLabels(): NotesExport.Labels {
        val r = act.resources
        val loc = r.configuration.locales[0]
        return NotesExport.Labels(
            lang = loc.toLanguageTag(),
            rtl = r.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL,
            bookmarks = r.getString(R.string.b_nx_bookmarks), note = r.getString(R.string.b_nx_note),
            author = r.getString(R.string.b_nx_author), openIn = r.getString(R.string.b_nx_open), page = r.getString(R.string.b_nx_page),
        )
    }

    override fun export(format: NotesExport.Format) {
        b.exportOpen.value = false
        scope.launch {
            val l = exportLabels()
            val d = doc()
            val file = File(act.filesDir, "exports/" + NotesExport.fileName(d.title, format))
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    file.parentFile?.mkdirs()
                    when (format) {
                        NotesExport.Format.PDF -> NotesPdf.write(act, d, l, file)
                        NotesExport.Format.DOCX -> file.writeBytes(NotesExport.docx(d, l))
                        else -> file.writeText(NotesExport.text(format, d, l).orEmpty())
                    }
                    true
                }.getOrDefault(false)
            }
            if (!ok) { toast(R.string.b_export_failed); return@launch }
            shareFile(file, format.mime, d.title)
        }
    }

    private fun shareFile(f: File, mime: String, subject: String) {
        val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, subject).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { act.startActivity(Intent.createChooser(i, subject)) }
    }

    override fun shareQuoteCard(bitmap: Bitmap) {
        scope.launch {
            val f = File(act.filesDir, "exports/quote-${System.currentTimeMillis()}.png")
            withContext(Dispatchers.IO) { f.parentFile?.mkdirs(); f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            b.quoteCard.value = null
            shareFile(f, "image/png", book().title)
        }
    }

    override fun cameraQuote() {
        if (!Ocr.available(act)) { toast(R.string.b_ocr_missing); return }
        val f = File(act.filesDir, "exports/camera.jpg").apply { parentFile?.mkdirs() }
        photoFile = f
        runCatching { camera.launch(FileProvider.getUriForFile(act, act.packageName + ".files", f)) }.onFailure { toast(R.string.b_no_camera) }
    }

    private fun recogniseCamera(f: File) = scope.launch {
        b.busy.value = act.getString(R.string.b_ocr_running)
        val text = withContext(Dispatchers.Default) {
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            val raw = BitmapFactory.decodeFile(f.absolutePath, opts) ?: return@withContext null
            val scale = 2200f / maxOf(raw.width, raw.height)
            val bmp = if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true) else raw
            val px = PdfDoc.pixels(bmp)
            val clean = PdfDoc.fromPixels(ScanImage.enhance(px, bmp.width, bmp.height, deskew = true), bmp.width, bmp.height)
            Ocr.text(act, clean)
        }
        b.busy.value = null
        if (text.isNullOrBlank()) toast(R.string.b_ocr_nothing) else b.cameraText.value = text.replace('\n', ' ').replace(Regex("\\s+"), " ")
    }

    override fun saveCameraQuote(text: String, note: String?) {
        val loc = host.ui.locator.value
        val color = app.sutoor.reader.reader.Highlights.at(shared.reader.value.quoteColor)
        val id = repo.addAnnotation(book().id, AnnKind.HIGHLIGHT, loc?.toJSON()?.toString() ?: "{}", text.trim(), note?.ifBlank { null } ?: "📷", color, host.ui.chapter.value, loc?.locations?.totalProgression ?: host.ui.progression.value)
        onAnnotationCreated(id)
        b.cameraText.value = null
        toast(R.string.b_camera_saved)
    }

    // ================================================================== PDF engine (#33-#45)
    private var pdf: PdfDoc? = null
    private var pdfUri: Uri? = null
    private var pdfPassword: String? = null
    private val texts = HashMap<Int, PageText?>()
    private val extracting = HashSet<Int>()
    private var extractedAll = false

    val pdfEngineOn: Boolean get() = prefs.settings.value.pdfEngine == "sutoor"
    val pdfEngineActive: Boolean get() = b.pdfEngine.value
    private fun bookKey() = book().key
    private fun pdfFragment(): SutoorPdfFragment? = navigator() as? SutoorPdfFragment

    /**
     * Opens the PDF with PDFium before Readium does. Protected files (#38) prompt for the password (optionally
     * remembered with the Android Keystore).
     *
     * v1.1 (Omar recording 2026-12-14, slow/blank PDF open): every PDF the Sutoor engine can open gets the same minimal
     * publication. Before, an unprotected PDF was opened three times (PDFium here → null → Readium's full parse, which
     * walks every page for positions → PDFium again in [pdfFactory]). Positions now come from [pdfGoTo]/the page count,
     * the TOC from [PdfDoc.outline], title/author from the PDF's info dictionary and the library cover from page 1
     * ([savePdfCover]). Returns null (Readium opens the book) only when the engine is off or PDFium cannot open it.
     */
    suspend fun openPdf(bk: Book): Publication? {
        if (bk.format != BookFormat.PDF || !pdfEngineOn) return null
        val uri = Uri.parse(bk.uri)
        pdfUri = uri
        var pw: String? = PdfPasswords.get(act, bk.key)
        var wrong = false
        while (true) {
            try {
                pdf = withContext(Dispatchers.IO) { PdfDoc.open(act, uri, pw) }
                pdfPassword = pw
                break
            } catch (e: PdfDoc.PasswordNeeded) {
                if (pw != null) PdfPasswords.forget(act, bk.key)
                val (entered, remember) = askPassword(bk.fileName, wrong || e.wrong) ?: return null.also { act.finish() }
                pw = entered; wrong = true
                if (remember) rememberPw = entered
            } catch (t: Throwable) { return null }
        }
        rememberPw?.let { PdfPasswords.put(act, bk.key, it) }
        val (metaTitle, metaAuthor) = withContext(Dispatchers.IO) { pdf?.meta() ?: (null to null) }
        val href = Url(Uri.encode(bk.fileName.ifBlank { "book.pdf" })) ?: Url("book.pdf")!!
        return Publication(Manifest(
            metadata = Metadata(
                conformsTo = setOf(Publication.Profile.PDF),
                localizedTitle = LocalizedString(metaTitle?.takeIf { it.isNotBlank() } ?: bk.title),
                authors = listOfNotNull(metaAuthor?.takeIf { it.isNotBlank() }?.let { org.readium.r2.shared.publication.Contributor(name = it) }),
            ),
            readingOrder = listOf(Link(href = href, mediaType = MediaType.PDF)),
        ))
    }

    /** Library cover for a PDF opened without Readium: page 1 rendered small (v1.1). Call off the main thread. */
    fun savePdfCover(bookId: Long): String? = runCatching {
        val d = pdf ?: return@runCatching null
        val bmp = d.renderPage(0, 420) ?: return@runCatching null
        val f = java.io.File(act.filesDir, "covers/$bookId.jpg"); f.parentFile?.mkdirs()
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
        f.absolutePath
    }.getOrNull()

    private var rememberPw: String? = null

    private suspend fun askPassword(name: String, wrong: Boolean): Pair<String, Boolean>? = suspendCancellableCoroutine { k ->
        b.password.value = PasswordRequest(name, wrong) { pw, remember -> b.password.value = null; k.resume(pw?.let { it to remember }) }
    }

    /** The fragment factory for the Sutoor engine, or null to use Readium's PDFium navigator. */
    fun pdfFactory(pub: Publication, initial: Locator?): Pair<FragmentFactory, Class<out androidx.fragment.app.Fragment>>? {
        if (!pdfEngineOn) return null
        val d = pdf ?: runCatching { PdfDoc.open(act, Uri.parse(book().uri), null) }.getOrNull()?.also { pdf = it } ?: return null
        pdfUri = Uri.parse(book().uri)
        val link = pub.readingOrder.firstOrNull() ?: return null
        val toc = flattenToc(pub.tableOfContents).ifEmpty { d.outline().map { it.page to it.title } }.sortedBy { it.first }
        val titles: (Int) -> String? = { p -> toc.lastOrNull { it.first <= p }?.second }
        val start = initial?.let { SutoorPdfFragment.pageOf(it) } ?: 0
        b.pdfEngine.value = true; b.pdfPages.intValue = d.pageCount
        val f = SutoorPdfFragment.factory { SutoorPdfFragment(d, link.url(), titles, start, this) }
        return f to SutoorPdfFragment::class.java
    }

    private fun flattenToc(l: List<Link>): List<Pair<Int, String>> = l.flatMap { link ->
        val p = Regex("page=(\\d+)").find(link.url().toString())?.groupValues?.get(1)?.toIntOrNull()?.minus(1)
        listOfNotNull(p?.let { it to (link.title ?: "") }) + flattenToc(link.children)
    }

    /** The activity's TOC/positions for protected PDFs opened without Readium. */
    fun pdfTocLinks(): List<Pair<Int, Link>> {
        val d = pdf ?: return emptyList()
        val href = publication()?.readingOrder?.firstOrNull()?.url()?.toString() ?: return emptyList()
        return d.outline().mapNotNull { o -> Url("$href#page=${o.page + 1}")?.let { o.depth to Link(href = it, title = o.title) } }
    }

    override fun config(): PdfPageView.Config {
        val s = shared.reader.value; val bs = prefs.settings.value
        val lang = book().language ?: ""
        val rtl = s.direction == "rtl" || (s.direction == "auto" && (lang.startsWith("ar") || lang.startsWith("fa") || lang.startsWith("ur") || lang.startsWith("he")))
        return PdfPageView.Config(
            vertical = s.pdfScroll, fitPage = s.pdfFit == "page", twoUp = s.pdfTwoPages, rtl = rtl,
            crop = if (s.pdfSmartCrop) prefs.pdfCrop(bookKey())?.let { PdfTextLogic.decodeRects(it).firstOrNull() } else null,
            split = s.pdfSmartSplit, lockZoom = s.pdfLockZoom, lockedZoom = bs.pdfZoom, enhance = bs.pdfEnhance,
            pageAnim = effectiveAnim(),
        )
    }

    override fun onViewReady(view: PdfPageView) {
        reloadInk()
        val s = shared.reader.value
        if (s.pdfSmartCrop && prefs.pdfCrop(bookKey()) == null) pdfAnalyseCrop()
        // TOC & page count for protected PDFs (no Readium positions)
        if (host.ui.toc.value.isEmpty()) host.ui.toc.value = pdfTocLinks()
        if (host.ui.totalPositions.intValue == 0) host.ui.totalPositions.intValue = pdf?.pageCount ?: 0
        scope.launch {
            val hasText = withContext(Dispatchers.IO) { pdfUri?.let { PdfBox.hasTextLayer(act, it, pdfPassword) } ?: true }
            b.pdfHasText.value = hasText
            b.ocrPages.value = withContext(Dispatchers.IO) { db.hasText(bookKey()) }
        }
        // a smart-crop switch turned on later analyses the book once
        scope.launch {
            shared.reader.collect { st -> if (st.pdfSmartCrop && prefs.pdfCrop(bookKey()) == null && b.busy.value == null) pdfAnalyseCrop() }
        }
    }

    override fun onPage(page: Int) {
        b.pdfPage.intValue = page
        pdfFragment()?.pageView?.contentDescription = act.getString(R.string.b_pdf_page_cd, page + 1, pdf?.pageCount ?: 0) +
            (texts[page]?.text?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
        // prefetch text layers around the current page for selection, TalkBack and search
        for (p in page - 1..page + 2) if (p >= 0) textOf(p)
    }

    override fun textOf(page: Int): PageText? {
        if (texts.containsKey(page)) return texts[page]
        if (!extracting.add(page)) return null
        val key = bookKey()
        scope.launch {
            val t = withContext(Dispatchers.IO) {
                db.pageText(key, page) ?: run {
                    val u = pdfUri ?: return@run null
                    runCatching { PdfBox.extract(act, u, pdfPassword, key, page..page) }
                    db.pageText(key, page)
                }
            }
            texts[page] = t?.takeIf { it.text.isNotBlank() }
            extracting.remove(page)
            pdfFragment()?.pageView?.invalidate()
        }
        return null
    }

    override fun onSelection(page: Int, range: IntRange?) {
        if (page < 0 || range == null) {
            b.pdfTextHit.value = null
            if (page >= 0 && range == null && texts[page] == null) {
                // long press on a page without text → offer OCR
                b.pdfHasText.value = false
                Toast.makeText(act, R.string.b_no_text_layer, Toast.LENGTH_LONG).show()
            }
            return
        }
        val t = texts[page] ?: return
        b.pdfTextHit.value = t.text.substring(range.first, (range.last + 1).coerceAtMost(t.text.length)).replace('\n', ' ').trim()
    }

    override fun copyPdfSelection(action: String) {
        val f = pdfFragment() ?: return
        scope.launch {
            val sel = f.currentSelection() ?: return@launch
            val text = sel.locator.text.highlight.orEmpty()
            when (action) {
                "copy" -> host.copyText(text)
                "share" -> host.shareText(text)
                "translate" -> host.translate(text)
                "dictionary" -> host.dictionary(text)
                "web" -> host.webSearch(text)
                "ai" -> openPdfSelectionInAi(text)
                "quote", "note" -> {
                    val color = app.sutoor.reader.reader.Highlights.at(shared.reader.value.quoteColor)
                    val id = repo.addAnnotation(book().id, AnnKind.HIGHLIGHT, sel.locator.toJSON().toString(), text, null, color, sel.locator.title ?: host.ui.chapter.value, sel.locator.locations.totalProgression ?: 0.0)
                    onAnnotationCreated(id)
                    if (action == "note") host.ui.editing.value = repo.annotations(book().id).firstOrNull { it.id == id }
                }
            }
            f.clearSelection(); b.pdfTextHit.value = null
        }
    }

    override fun onLink(uri: String) { runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) } }

    override fun onZoom(zoom: Float) { if (!shared.reader.value.pdfLockZoom) prefs.update { it.copy(pdfZoom = zoom) } }

    override fun pdfAnalyseCrop() {
        val d = pdf ?: return
        b.busy.value = act.getString(R.string.b_crop_analysing)
        scope.launch {
            val box = withContext(Dispatchers.Default) {
                val n = d.pageCount
                val sample = if (n <= 8) (0 until n).toList() else (0 until 8).map { 1 + it * (n - 2) / 7 }.distinct()
                ScanImage.unionBoxes(sample.map { p -> d.renderPage(p, 320)?.let { bm -> ScanImage.contentBox(PdfDoc.pixels(bm), bm.width, bm.height) } })
            }
            b.busy.value = null
            prefs.setPdfCrop(bookKey(), PdfTextLogic.encodeRects(listOf(box ?: FRect.FULL)))
            pdfFragment()?.applyConfig()
        }
    }

    override fun pdfResetCrop() { prefs.setPdfCrop(bookKey(), null); pdfAnalyseCrop() }

    override fun pdfGoTo(page: Int) { val f = pdfFragment() ?: return; f.go(f.locatorFor(page)); b.thumbnails.value = false }

    override suspend fun pdfThumbnail(page: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) { pdf?.renderPage(page, widthPx) }

    /** Search in the PDF text layers (embedded or OCR), Arabic-insensitive, results carry their rectangles. */
    suspend fun searchPdf(query: String): List<Locator> {
        val f = pdfFragment() ?: return emptyList()
        val d = pdf ?: return emptyList()
        val key = bookKey()
        if (!extractedAll) withContext(Dispatchers.IO) {
            val have = db.hasText(key)
            val missing = (0 until d.pageCount).filter { it !in have }
            if (missing.isNotEmpty()) runCatching { pdfUri?.let { PdfBox.extract(act, it, pdfPassword, key, missing.first()..missing.last()) } }
            extractedAll = true
        }
        return withContext(Dispatchers.Default) {
            val out = ArrayList<Locator>()
            for (p in 0 until d.pageCount) {
                val t = texts[p] ?: db.pageText(key, p)?.also { texts[p] = it } ?: continue
                for (r in PdfTextLogic.find(t.text, query)) {
                    val (before, match, after) = PdfTextLogic.snippet(t.text, r)
                    out += f.locatorFor(p, null, PdfTextLogic.encodeRects(PdfTextLogic.lineRects(t, r))).copy(text = Locator.Text(before = before, highlight = match, after = after))
                    if (out.size >= 500) return@withContext out
                }
            }
            out
        }
    }

    override fun pdfOcr(pages: IntRange) {
        val d = pdf ?: return
        if (!Ocr.available(act)) { toast(R.string.b_ocr_missing); return }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val left = OcrQuota.remaining(prefs.ocrUsed(day))
        val list = pages.filter { it in 0 until d.pageCount }.take(left)
        scope.launch {
            var done = 0
            for (p in list) {
                b.busy.value = act.getString(R.string.b_ocr_progress, done + 1, list.size)
                val t = withContext(Dispatchers.Default) {
                    val bmp = d.renderPage(p, 2000) ?: return@withContext null
                    val px = ScanImage.enhance(PdfDoc.pixels(bmp), bmp.width, bmp.height, deskew = false)
                    Ocr.recognise(act, PdfDoc.fromPixels(px, bmp.width, bmp.height), p)
                }
                if (t != null) { withContext(Dispatchers.IO) { db.savePageText(bookKey(), t) }; texts[p] = t; prefs.addOcrUse(day) }
                done++
            }
            b.busy.value = null
            b.ocrPages.value = db.hasText(bookKey())
            pdfFragment()?.pageView?.invalidate()
            Toast.makeText(act, act.getString(R.string.b_ocr_done, done), Toast.LENGTH_SHORT).show()
        }
    }

    override fun openReflow() {
        val d = pdf ?: return
        b.reflow.value = true
        b.reflowPages.value = emptyList()
        b.reflowLoading.value = true
        val key = bookKey()
        scope.launch {
            try {
                val start = b.pdfPage.intValue.coerceIn(0, (d.pageCount - 1).coerceAtLeast(0))
                val batchEnd = (start + 6).coerceAtMost((d.pageCount - 1).coerceAtLeast(start))
                // Fast single-open batch extraction for current page + next 6 pages (< 0.5s even on 463-page novels!)
                val acc = ArrayList<ReflowPage>()
                withContext(Dispatchers.IO) {
                    val missing = (start..batchEnd).filter { texts[it] == null && db.pageText(key, it) == null }
                    if (missing.isNotEmpty()) {
                        pdfUri?.let { u -> runCatching { PdfBox.extract(act, u, pdfPassword, key, missing.first()..missing.last()) } }
                    }
                    for (p in start..batchEnd) {
                        val t = texts[p] ?: db.pageText(key, p)?.also { texts[p] = it }
                        if (t != null && t.text.isNotBlank()) acc += ReflowPage(p, PdfTextLogic.paragraphs(t), t.source)
                    }
                }
                if (acc.isNotEmpty()) {
                    b.reflowPages.value = acc.sortedBy { it.page }
                    b.reflowLoading.value = false
                }
            } finally {
                b.reflowLoading.value = false
            }
        }
    }

    // ------------------------------------------------------------------ v4.0.1 PDF Google Neural TTS Read-Aloud & AI hook
    private var pdfTts: android.speech.tts.TextToSpeech? = null
    private var pdfCloudPlayer: android.media.MediaPlayer? = null
    private var pdfCloudJob: Job? = null
    private var pdfTtsActive = false
    private var pdfTtsCb: ((Boolean, Boolean) -> Unit)? = null
    var onPdfAiSelection: (String) -> Unit = {}

    override fun openFontStudio() {
        b.sheet.value = false
        b.fontStudio.value = true
    }

    override fun openPdfSelectionInAi(text: String) {
        if (text.isNotBlank()) onPdfAiSelection(text)
    }

    override fun speakPdfPage(onState: (active: Boolean, playing: Boolean) -> Unit) {
        pdfTtsCb = onState
        stopPdfTts()
        val page = b.pdfPage.intValue
        val key = bookKey()
        scope.launch {
            val pt = withContext(Dispatchers.IO) {
                texts[page] ?: db.pageText(key, page) ?: run {
                    pdfUri?.let { u -> runCatching { PdfBox.extract(act, u, pdfPassword, key, page..page) } }
                    db.pageText(key, page)
                }
            }
            val rawText = pt?.text?.trim().orEmpty()
            if (rawText.isBlank()) {
                Toast.makeText(act, "هذه الصفحة مصوّرة بدون طبقة نص — اضغط OCR في أدوات سطور لاستخراج النص أولاً", Toast.LENGTH_LONG).show()
                onState(false, false)
                return@launch
            }
            val lines = rawText.lines().map { it.trim() }.filter { it.length > 2 }
            val body = if (lines.size > 4) {
                lines.filterIndexed { i, l -> !((i == 0 || i == lines.lastIndex) && l.length <= 16 && l.any(Char::isDigit)) }
            } else lines
            val fullText = body.joinToString("\n").replace(Regex("""[*_#`~]+"""), " ")
            val isAr = fullText.any { it in '\u0600'..'\u06FF' }
            val langTag = if (isAr) "ar" else "en"
            val rate = shared.reader.value.ttsRate

            fun startCloudGoogleNeural() {
                pdfCloudJob?.cancel()
                pdfTtsActive = true
                onState(true, true)
                Toast.makeText(act, "بدأت القراءة بصوت Google العصبي (صفحة ${page + 1}) 🔊", Toast.LENGTH_SHORT).show()
                pdfCloudJob = scope.launch {
                    val parts = app.sutoor.reader.tts.GoogleNeuralTts.splitForCloud(fullText)
                    for (part in parts) {
                        if (!isActive || !pdfTtsActive) break
                        app.sutoor.reader.tts.GoogleNeuralTts.speakCloudChunk(act, part, langTag, rate) { pdfCloudPlayer = it }
                    }
                    if (pdfTtsActive) {
                        pdfTtsActive = false
                        onState(false, false)
                    }
                }
            }

            val startLocal: (android.speech.tts.TextToSpeech) -> Unit = { e ->
                val ok = app.sutoor.reader.tts.GoogleNeuralTts.selectBestVoice(e, langTag)
                if (!ok) {
                    // Device has no local Arabic/English voice pack → stream Google Neural TTS automatically!
                    startCloudGoogleNeural()
                } else {
                    val chunks = app.sutoor.reader.reader.TtsText.split(fullText)
                    e.setSpeechRate(rate)
                    e.setPitch(shared.reader.value.ttsPitch)
                    e.stop()
                    chunks.forEachIndexed { idx, s -> e.speak(s, android.speech.tts.TextToSpeech.QUEUE_ADD, null, "pdf_${page}_$idx") }
                    pdfTtsActive = true
                    onState(true, true)
                    Toast.makeText(act, "بدأت القراءة الصوتية للصفحة ${page + 1} 🔊", Toast.LENGTH_SHORT).show()
                }
            }

            pdfTts?.let(startLocal) ?: run {
                var engine: android.speech.tts.TextToSpeech? = null
                engine = app.sutoor.reader.tts.GoogleNeuralTts.createEngine(act) { st ->
                    if (st == android.speech.tts.TextToSpeech.SUCCESS) act.runOnUiThread { engine?.let(startLocal) }
                    else act.runOnUiThread { startCloudGoogleNeural() }
                }
                pdfTts = engine
            }
        }
    }

    override fun togglePdfTts() {
        if (pdfTtsActive) stopPdfTts() else speakPdfPage(pdfTtsCb ?: { _, _ -> })
    }

    override fun stopPdfTts() {
        pdfTtsActive = false
        pdfCloudJob?.cancel()
        pdfCloudJob = null
        runCatching { pdfCloudPlayer?.stop(); pdfCloudPlayer?.release() }
        pdfCloudPlayer = null
        runCatching { pdfTts?.stop() }
        pdfTtsCb?.invoke(false, false)
    }

    // ------------------------------------------------------------------ ink (#41)
    private fun reloadInk() {
        val rows = db.ink(book().id).filter { !it.saved }
        b.inkUnsaved.intValue = rows.size
        pdfFragment()?.pageView?.setStrokes(rows.map { PdfPageView.Stroke(it.page, it.color, it.width, it.points, it.id) })
    }

    override fun setInkMode(on: Boolean) {
        b.inkMode.value = on
        pdfFragment()?.pageView?.let { it.inkMode = on; it.inkColor = b.inkColor.intValue; it.inkWidth = b.inkWidth.floatValue }
        if (on) { host.setControls(false); b.sheet.value = false }
    }

    override fun setInkPen(color: Int, width: Float) { b.inkColor.intValue = color; b.inkWidth.floatValue = width; pdfFragment()?.pageView?.let { it.inkColor = color; it.inkWidth = width } }

    override fun onStroke(stroke: PdfPageView.Stroke) { db.addInk(book().id, stroke.page, stroke.color, stroke.width, stroke.points); reloadInk() }

    override fun undoInk() { db.ink(book().id).lastOrNull { !it.saved }?.let { db.deleteInk(it.id) }; reloadInk() }

    override fun saveInkToFile() {
        val uri = pdfUri ?: return
        if (pdfPassword != null) { toast(R.string.b_ink_protected); return }
        val rows = db.ink(book().id).filter { !it.saved }
        if (rows.isEmpty()) return
        b.busy.value = act.getString(R.string.b_ink_saving)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(act.cacheDir, "ink-${System.currentTimeMillis()}.pdf")
                    if (!PdfBox.writeInk(act, uri, null, rows.groupBy { it.page }, tmp)) return@runCatching false
                    if (uri.scheme == "file" || uri.scheme == null) tmp.copyTo(File(uri.path!!), overwrite = true)
                    else act.contentResolver.openOutputStream(uri, "wt")?.use { o -> tmp.inputStream().use { it.copyTo(o) } } ?: return@runCatching false
                    tmp.delete(); true
                }.getOrDefault(false)
            }
            b.busy.value = null
            if (!ok) { toast(R.string.b_ink_failed); return@launch }
            db.markInkSaved(book().id)
            toast(R.string.b_ink_saved)
            host.ui.locator.value?.let { repo.saveProgress(book().id, it.toJSON().toString(), it.locations.totalProgression ?: 0.0) }
            act.recreate() // reopen the file so PDFium draws the new annotations
        }
    }

    // ================================================================== accessibility (#124)
    override fun accessibilityPreset(on: Boolean) {
        val cur = shared.reader.value
        if (on) {
            prefs.a11ySnapshot = BookStyle.of(cur).encode()
            shared.setReader(cur.copy(fontId = "scheherazade", fontSize = maxOf(cur.fontSize, 1.5), lineHeight = maxOf(cur.lineHeight, 2.1), fontWeight = maxOf(cur.fontWeight, 1.15), publisherStyles = false, align = "start", hyphenation = false))
            updateB { it.copy(a11yPreset = true, highContrast = true, wordSpacing = maxOf(it.wordSpacing, 0.15)) }
        } else {
            prefs.a11ySnapshot?.let { shared.setReader(BookStyle.decode(it, BookStyle.of(cur)).applyTo(shared.reader.value)) }
            updateB { it.copy(a11yPreset = false, highContrast = false) }
        }
    }

    /** #125 warm filter strength right now. */
    override fun warmLevel(): Float {
        val s = prefs.settings.value
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        var from = s.warmFrom; var to = s.warmTo
        if (s.warm == "schedule" && s.warmSun) {
            val tz = TimeZone.getDefault(); val off = tz.getOffset(cal.timeInMillis) / 3_600_000.0
            val (lon, lat) = WarmLight.approxLonLat(off, tz.id)
            val (rise, set) = WarmLight.sunTimes(cal.get(Calendar.DAY_OF_YEAR), lat, lon, off)
            from = set; to = rise
        }
        return WarmLight.level(s.warm, now, from, to, s.warmStrength)
    }

    companion object {
        const val USER_FAMILY = "SutoorUser"
    }
}

/** Snapshot used to undo the accessibility preset. */
var PrefsB.a11ySnapshot: String?
    get() = raw().getString("a11y_snapshot", null)
    set(v) { raw().edit().putString("a11y_snapshot", v).apply() }

