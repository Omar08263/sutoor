package app.sutoor.reader.reader

import app.sutoor.reader.integration.ReaderG
import app.sutoor.reader.integration.ReaderGHost
import app.sutoor.reader.integration.RootSearch
import app.sutoor.reader.modes.ModeController

import app.sutoor.reader.tts.TrackDReader // [track-d]
import app.sutoor.reader.stats.TrackD // [track-d]
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import app.sutoor.reader.R
import app.sutoor.reader.i18n.localizedName // [track-c]
import app.sutoor.reader.i18n.I18nReader // [track-c]
import app.sutoor.reader.i18n.Quran as I18nQuran // [track-c]
import app.sutoor.reader.app
import app.sutoor.reader.data.AnnKind
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.data.LibraryModel
import app.sutoor.reader.data.ReaderSettings
import app.sutoor.reader.ui.AboutDocActivity
import app.sutoor.reader.ui.SettingsActivity
import app.sutoor.reader.ui.SutoorTheme
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.adapter.pdfium.navigator.PdfiumEngineProvider
import org.readium.adapter.pdfium.navigator.PdfiumNavigatorFragment
import org.readium.adapter.pdfium.navigator.PdfiumPreferences
import app.sutoor.reader.reader.b.ReaderB
import app.sutoor.reader.reader.b.ReaderBActions
import app.sutoor.reader.reader.b.ReaderBHost
import app.sutoor.reader.reader.pdf.SutoorPdfFragment
import app.sutoor.reader.v2.SoundCue
import app.sutoor.reader.v2.SutoorSoundEngine
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.HyperlinkNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.VisualNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.epub.css.FontWeight
import org.readium.r2.navigator.image.ImageNavigatorFragment
import org.readium.r2.navigator.input.DragEvent
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.pdf.PdfNavigatorFactory
import org.readium.r2.navigator.pdf.PdfNavigatorFragment
import org.readium.r2.navigator.preferences.Axis
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.Fit
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.AbsoluteUrl

@OptIn(ExperimentalReadiumApi::class, FlowPreview::class)
class ReaderActivity : AppCompatActivity(), ReaderHost, ReaderBHost, ReaderGHost {

    companion object {
        private const val EXTRA_ID = "book_id"
        private const val EXTRA_LOCATOR = "locator"
        private const val EXTRA_AUTO_TTS = "auto_tts"
        private const val TAG = "nav"
        private const val GROUP = "sutoor-highlights"
        private const val GROUP_TTS = "sutoor-tts"
        private const val GROUP_SEARCH = "sutoor-search"
        fun intent(c: Context, id: Long, locator: String? = null, autoTts: Boolean = false) =
            Intent(c, ReaderActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_AUTO_TTS, autoTts)
                .also { i -> locator?.let { i.putExtra(EXTRA_LOCATOR, it) } }
    }

    enum class Kind { EPUB, PDF, IMAGE }

    private lateinit var book: Book
    private lateinit var publication: Publication
    private var navigator: VisualNavigator? = null
    private var kind = Kind.EPUB
    private lateinit var container: FragmentContainerView
    private var positions: List<Locator> = emptyList()
    private val history = PageHistory<Locator>()
    private var flipAdapter: DirectionalNavigationAdapter? = null
    private var flipKey: String? = null
    private var tts: ReaderTts? = null
    private var trackDr: TrackDReader? = null // [track-d]
    private var dragStartBrightness = 0.5f

    override val ui = ReaderUiState()
    // [track-b] EPUB extras, Sutoor PDF engine, notes & accessibility live in ReaderB; the activity only forwards hooks.
    private val rb = ReaderB(this, this, { navigator }, { if (::publication.isInitialized) publication else null }, { book })
    override val readerB: ReaderBActions get() = rb
    // [integrator] letter from the past, finish celebration, page-turn/bookmark haptics (integration/ReaderG.kt)
    override val readerG = ReaderG(this) { if (::book.isInitialized) ui.book.value ?: book else null }
    private val repo get() = app.repo
    private val prefs get() = app.prefs
    override val settings: StateFlow<ReaderSettings> get() = prefs.reader

    override fun onCreate(savedInstanceState: Bundle?) {
        // Never restore navigator fragments from a previous process: we re-open the book ourselves.
        supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        super.onCreate(null)
        enableEdgeToEdge()
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val b = repo.book(id) ?: run { finish(); return }
        book = b
        prefs.lastBookId = b.id
        ui.title.value = b.title; ui.author.value = b.author.orEmpty(); ui.book.value = b
        readerG.onOpened(b) // [integrator] #150 (b still carries the previous last-read time)

        // Auto-recover from accidental 0% brightness grey veil on Day mode
        val curR = prefs.reader.value
        val curTheme = ReaderThemes.byId(if (b.format == BookFormat.PDF) curR.pdfThemeId else curR.themeId)
        if (!curTheme.dark && curR.brightness in 0f..0.14f) prefs.setReader(curR.copy(brightness = -1f))
        val initTheme = curTheme
        window.decorView.setBackgroundColor(initTheme.bg.toInt())
        val root = FrameLayout(this).apply { setBackgroundColor(initTheme.bg.toInt()) }
        container = FragmentContainerView(this).apply { this.id = R.id.reader_container; setBackgroundColor(initTheme.bg.toInt()) }
        root.addView(container, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val overlay = ComposeView(this).apply {
            setContent {
                val at = app.prefs.app.value
                val teal = at.appTheme == "teal" || at.appTheme == "classic"
                SutoorTheme(appTheme = at.appTheme, accent = at.accent, forceDark = if (teal) null else ReaderThemes.byId(prefs.reader.value.themeId).dark) { ReaderOverlay(this@ReaderActivity) }
            }
        }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        applyWindow(prefs.reader.value)
        setControls(false)
        rb.refreshAnnotations = { refreshAnnotations() } // [track-b]
        rb.resubmitPrefs = { submit(prefs.reader.value) } // [track-b]
        rb.onPdfAiSelection = { text -> trackDr?.openAi(text) } // v4.0 PDF text selection → live Workers AI
        tts = ReaderTts(this, lifecycleScope, onSegment = ::onTtsSegment, onState = { a, p -> ui.ttsActive.value = a; ui.ttsPlaying.value = p; ui.ttsEndAt.longValue = tts?.endAt ?: 0L; if (!a) clearTtsDecoration() })

        lifecycleScope.launch {
            try {
                publication = rb.openPdf(book) ?: app.opener.open(book) // [track-b] protected PDFs (#38)
                onOpened()
            } catch (e: Exception) {
                Toast.makeText(this@ReaderActivity, getString(R.string.cannot_open) + "\n" + (e.message ?: ""), Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private suspend fun onOpened() {
        val pub = publication
        // v1.1 (Omar recording 2026-12-14): the title is shown at once from the library row; first-open metadata (cover
        // render + two library reloads) now runs on IO after the page is up instead of blocking the first frame.
        ui.title.value = book.title; ui.author.value = book.author.orEmpty(); ui.book.value = book
        lifecycleScope.launch {
            val fresh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    if (!repo.metaDone(book.id)) {
                        val cover = app.opener.saveCover(pub, book.id) ?: rb.savePdfCover(book.id) // v1.1: lightweight PDF publication has no cover service
                        val authors = pub.metadata.authors.joinToString("، ") { it.name }.ifBlank { null }
                        repo.updateMeta(book.id, pub.metadata.title, authors, cover)
                    }
                    if (!repo.meta2Done(book.id)) {
                        val m = pub.metadata
                        val series = m.belongsToSeries.firstOrNull()
                        repo.updateMeta2(book.id, series?.name, series?.position?.toInt() ?: 0, m.description, m.languages.firstOrNull(), m.subjects.joinToString("، ") { it.name }.ifBlank { null })
                    }
                    repo.book(book.id)
                }.getOrNull()
            }
            if (fresh != null) { book = fresh; ui.title.value = fresh.title; ui.author.value = fresh.author.orEmpty(); ui.book.value = fresh }
        }

        val initial = (intent.getStringExtra(EXTRA_LOCATOR) ?: book.locator)?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
        val s = prefs.reader.value
        kind = when {
            pub.conformsTo(Publication.Profile.PDF) -> Kind.PDF
            pub.conformsTo(Publication.Profile.EPUB) || pub.readingOrder.all { it.mediaType?.isHtml == true } -> Kind.EPUB
            else -> Kind.IMAGE
        }
        ui.isPdf.value = kind == Kind.PDF
        ui.isFixed.value = kind != Kind.EPUB
        val rbPdf = if (kind == Kind.PDF) rb.pdfFactory(pub, initial) else null // [track-b] Sutoor PDF engine
        val factory = when (kind) {
            Kind.EPUB -> EpubNavigatorFactory(pub).createFragmentFactory(
                initialLocator = initial,
                initialPreferences = epubPrefs(s),
                listener = object : EpubNavigatorFragment.Listener {
                    override fun onExternalLinkActivated(url: AbsoluteUrl) {
                        if (I18nQuran.handleLink(this@ReaderActivity, url.toString())) return // [track-c] verse references
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url.toString()))) }
                    }
                    override fun shouldFollowInternalLink(link: Link, context: HyperlinkNavigator.LinkContext?): Boolean = rb.shouldFollowInternalLink(link, context) // [track-b] #25
                },
                configuration = EpubNavigatorFragment.Configuration {
                    servedAssets = listOf("fonts/.*")
                    selectionActionModeCallback = selectionCallback
                    rb.configure(this) // [track-b] highlight styles #87
                    ReaderFonts.all.filter { it.files.isNotEmpty() }.forEach { f ->
                        addFontFamilyDeclaration(FontFamily(f.family!!)) {
                            f.files.forEach { (path, bold) ->
                                addFontFace {
                                    addSource(path)
                                    setFontStyle(FontStyle.NORMAL)
                                    if (path.contains("Cairo") || path.contains("Literata") || path.contains("NotoNaskh")) setFontWeight(200..900)
                                    else setFontWeight(if (bold) FontWeight.BOLD else FontWeight.NORMAL)
                                }
                            }
                        }
                    }
                },
            )
            Kind.PDF -> rbPdf?.first ?: PdfNavigatorFactory(pub, PdfiumEngineProvider()).createFragmentFactory(initialLocator = initial, initialPreferences = pdfPrefs(s))
            Kind.IMAGE -> ImageNavigatorFragment.createFactory(pub, initial, null)
        }
        supportFragmentManager.fragmentFactory = factory
        val cls = when (kind) { Kind.EPUB -> EpubNavigatorFragment::class.java; Kind.PDF -> rbPdf?.second ?: PdfiumNavigatorFragment::class.java; Kind.IMAGE -> ImageNavigatorFragment::class.java }
        supportFragmentManager.commitNow { replace(R.id.reader_container, cls, Bundle(), TAG) }
        val nav = supportFragmentManager.findFragmentByTag(TAG) as VisualNavigator
        navigator = nav
        if (nav is EpubNavigatorFragment) I18nReader.attach(this, lifecycleScope, nav, book, pub.metadata.languages.firstOrNull()) { prefs.reader.value.fontId == "original" } // [track-c] Arabic/i18n text layer
        applyThemeToContainer(s)
        // v1.1: fixed-layout pages (PDF/comics) keep clear of the status/navigation bars (and the cutout) instead of drawing
        // under them; Readium's EPUB navigator pads itself. In fullscreen only the cutout is kept clear, so the page does
        // not jump when the bars appear with the menu.
        if (kind != Kind.EPUB) {
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(container) { v, ins ->
                val fs = app.prefs.app.value.fullscreen != "off"
                val i = ins.getInsets(ReaderChrome.contentInsetTypes(fs))
                v.setPadding(i.left, i.top, i.right, i.bottom); ins
            }
            androidx.core.view.ViewCompat.requestApplyInsets(container)
        }

        // Taps (ReadEra): upper-left = Day⇄Night, upper-right = bookmark, centre = menu, sides = flip (adapter below).
        nav.addInputListener(cornerListener)
        installFlipAdapter(s)
        (nav as? DecorableNavigator)?.addDecorationListener(GROUP, object : DecorableNavigator.Listener {
            override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                val annId = event.decoration.id.toLongOrNull() ?: return false
                // v1.1: the annotations query runs off the main thread (it was a SQLite read on every highlight tap).
                lifecycleScope.launch {
                    val q = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { repo.annotations(book.id).firstOrNull { it.id == annId } }.getOrNull() }
                    if (q != null) ui.quote.value = q
                }
                return true
            }
        })

        // v1.1: PDFs opened by the Sutoor engine carry no Readium TOC; keep the PDF outline (onViewReady may have set it already)
        ui.toc.value = if (rb.pdfEngineActive && pub.tableOfContents.isEmpty()) rb.pdfTocLinks().ifEmpty { flatten(pub.readingOrder) } else flatten(pub.tableOfContents.ifEmpty { pub.readingOrder })
        ui.ready.value = true
        ui.ttsAvailable.value = kind == Kind.EPUB || kind == Kind.PDF // v4.0 TTS now works on BOTH EPUB and PDF!
        trackDr = TrackDReader(this, this, book, pub, kind != Kind.EPUB, tts, ui).also { it.attach(container.parent as ViewGroup) } // [track-d]
        if (!prefs.hintsShown) ui.hintStep.intValue = 0
        rb.onOpened(kind == Kind.EPUB) // [track-b]
        if (intent.getBooleanExtra(EXTRA_AUTO_TTS, false)) {
            lifecycleScope.launch { kotlinx.coroutines.delay(400); ttsStart() }
        }
        lifecycleScope.launch {
            positions = runCatching { pub.positions() }.getOrDefault(emptyList())
            if (positions.isNotEmpty() || !rb.pdfEngineActive) ui.totalPositions.intValue = positions.size // engine PDFs: page count set by onViewReady
            val hrefs = positions.map { it.href.toString().substringBefore('#') }
            ui.positionHrefs.value = hrefs
            ui.ticks.value = Chapters.ticks(hrefs, ui.toc.value.filter { it.first == 0 }.map { it.second.url().toString().substringBefore('#') })
        }

        lifecycleScope.launch {
            nav.currentLocator.collect { loc ->
                // v1.1 (Omar recording 2026-12-14): the top/bottom bars covered the text after a page turn; a page turn
                // (tap/swipe/volume key, not a jump from the TOC or slider) now hides them.
                val pos = loc.locations.position ?: -1
                if (ui.controls.value && lastTurnPos >= 0 && pos != lastTurnPos && ReaderChrome.hideOnTurn(android.os.SystemClock.uptimeMillis(), lastJumpAt)) setControls(false)
                lastTurnPos = pos
                ui.locator.value = loc
                trackDr?.onLocator(loc) // [track-d]
                readerG.onLocator(loc.locations.position ?: 0, loc.locations.totalProgression ?: 0.0, container) // [integrator] #141 #145
                ui.progression.value = loc.locations.totalProgression ?: 0.0
                ui.position.intValue = loc.locations.position ?: 0
                ui.chapter.value = loc.title ?: ui.toc.value.firstOrNull { it.second.url().toString().substringBefore('#') == loc.href.toString().substringBefore('#') }?.second?.title.orEmpty()
                refreshBookmarkState()
            }
        }
        lifecycleScope.launch {
            nav.currentLocator.debounce(800).collect { loc -> repo.saveProgress(book.id, loc.toJSON().toString(), loc.locations.totalProgression ?: 0.0) }
        }
        lifecycleScope.launch { repo.changes.collect { refreshAnnotations() } }
        lifecycleScope.launch { repo.books.collect { l -> l.firstOrNull { it.id == book.id }?.let { ui.book.value = it } } }
        lifecycleScope.launch { prefs.reader.collect { st -> submit(st); applyWindow(st); applyThemeToContainer(st); installFlipAdapter(st); tts?.rate = st.ttsRate; tts?.pitch = st.ttsPitch } }
    }

    private fun flatten(links: List<Link>, depth: Int = 0): List<Pair<Int, Link>> = links.flatMap { listOf(depth to it) + flatten(it.children, depth + 1) }

    // ------------------------------------------------------------------ input
    private val cornerListener = object : InputListener {
        override fun onTap(event: TapEvent): Boolean {
            val s = prefs.reader.value
            if (ui.hintStep.intValue >= 0) { advanceHint(); return true }
            val v = navigator?.publicationView ?: container
            val edgePx = 12f * resources.displayMetrics.density
            // v4.0 Palm dead-zone: ignore accidental palm/bezel edge touches on novels
            if (v.width > 0 && (event.point.x < edgePx || event.point.x > v.width - edgePx)) return true
            // v4.0 Novel Reading Screen Lock: block menus, corner shortcuts & side UI; allow ONLY clean page turning!
            if (ui.screenLocked.value) {
                val vertical = if (kind == Kind.EPUB) s.scroll else s.pdfScroll
                return when (TapZones.classify(event.point.x, event.point.y, v.width.toFloat(), v.height.toFloat(), vertical)) {
                    TapZone.TOP_LEFT, TapZone.TOP_RIGHT, TapZone.CENTER -> true
                    else -> if (rb.tapFlip(event.point.x, v.width.toFloat(), vertical, if (vertical) s.flipByTouchVer else s.flipByTouchHor)) true
                        else flipAdapter == null
                }
            }
            if (rb.onTap(event)) return true // [track-b] auto-scroll pause, image/table viewer
            if (ui.controls.value) { setControls(false); return true }
            // [integrator] Track E modes (kids / one-handed): only the bottom half of the page reacts to taps
            if (ModeController.flags.value.bottomHalfTapOnly && event.point.y < v.height / 2f) return true
            val vertical = if (kind == Kind.EPUB) s.scroll else s.pdfScroll
            return when (TapZones.classify(event.point.x, event.point.y, v.width.toFloat(), v.height.toFloat(), vertical)) {
                TapZone.TOP_LEFT -> if (s.dayNightByTouch) { toggleDayNight(); true } else { setControls(true); true }
                TapZone.TOP_RIGHT -> if (s.bookmarkByTouch) { toggleBookmark(); true } else { setControls(true); true }
                TapZone.CENTER -> { setControls(true); true }
                else -> if (rb.tapFlip(event.point.x, v.width.toFloat(), vertical, if (vertical) s.flipByTouchVer else s.flipByTouchHor)) true // [track-b] fade/curl
                    else if (flipAdapter != null) false else { setControls(true); true } // sides/bands → DirectionalNavigationAdapter
            }
        }

        override fun onDrag(event: DragEvent): Boolean {
            if (ui.screenLocked.value) return false // v4.0 Screen Lock blocks accidental brightness swipes
            val s = prefs.reader.value
            if (!s.brightnessSwipe) return false
            val v = navigator?.publicationView ?: container
            if (!TapZones.isBrightnessEdge(event.start.x, v.width.toFloat())) return false
            when (event.type) {
                DragEvent.Type.Start -> dragStartBrightness = if (s.brightness < 0) 0.5f else s.brightness
                DragEvent.Type.Move, DragEvent.Type.End -> {
                    val nb = (dragStartBrightness - event.offset.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    updateSettings { it.copy(brightness = nb) }
                }
            }
            return true
        }
    }

    private fun installFlipAdapter(s: ReaderSettings) {
        val nav = navigator ?: return
        val vertical = if (kind == Kind.EPUB) s.scroll else s.pdfScroll
        val byTouch = if (vertical) s.flipByTouchVer else s.flipByTouchHor
        val key = "$vertical-$byTouch-${s.flipAnimation}"
        if (key == flipKey) return
        flipKey = key
        flipAdapter?.let { nav.removeInputListener(it) }
        flipAdapter = null
        val o = nav as? OverflowableNavigator ?: return
        if (!byTouch) return
        flipAdapter = DirectionalNavigationAdapter(
            o,
            tapEdges = setOf(if (vertical) DirectionalNavigationAdapter.TapEdge.Vertical else DirectionalNavigationAdapter.TapEdge.Horizontal),
            handleTapsWhileScrolling = vertical,
            animatedTransition = s.flipAnimation && !rb.reduceMotion(), // [track-b] #127
        ).also { nav.addInputListener(it) }
    }

    private fun advanceHint() {
        val n = ui.hintStep.intValue + 1
        if (n > 2) hintsDone() else ui.hintStep.intValue = n
    }

    override fun hintsDone() { ui.hintStep.intValue = -1; prefs.hintsShown = true }

    // ------------------------------------------------------------------ preferences
    private fun modeId(s: ReaderSettings) = if (kind == Kind.EPUB) s.themeId else s.pdfThemeId

    private fun epubPrefs(s: ReaderSettings): EpubPreferences {
        val t = ReaderThemes.byId(s.themeId)
        val f = ReaderFonts.byId(s.fontId)
        val custom = !s.publisherStyles
        return rb.epub(EpubPreferences( // [track-b] spread, spacing, dyslexia font, my fonts, high contrast
            theme = if (t.dark) Theme.DARK else Theme.LIGHT,
            backgroundColor = Color(t.bg.toInt()),
            textColor = Color(t.fg.toInt()),
            fontFamily = f.family?.let { FontFamily(it) },
            fontSize = s.fontSize,
            fontWeight = if (custom) s.fontWeight else null,
            lineHeight = if (custom) s.lineHeight else null,
            pageMargins = if (s.marginsOn) s.pageMargins else 0.0,
            textAlign = if (!custom) null else when (s.align) { "justify" -> TextAlign.JUSTIFY; "center" -> TextAlign.CENTER; "end" -> TextAlign.END; "start" -> TextAlign.START; else -> null },
            hyphens = if (custom) I18nReader.hyphens(this, I18nReader.language(this, book, publication.metadata.languages.firstOrNull()), s.hyphenation) else null, // [track-c] off for ar/he/fa
            language = I18nReader.readiumLanguage(this, book, publication.metadata.languages.firstOrNull()), // [track-c]
            paragraphSpacing = if (custom && s.paragraphSpacing > 0) s.paragraphSpacing else null,
            paragraphIndent = if (custom && s.paragraphIndent >= 0) s.paragraphIndent else null,
            readingProgression = I18nReader.progression(I18nReader.direction(this, book, s.direction)), // [track-c] per-book direction
            verticalText = if (I18nReader.direction(this, book, s.direction) == "vertical") true else null,
            columnCount = if (s.twoColumns) ColumnCount.TWO else ColumnCount.ONE,
            publisherStyles = s.publisherStyles,
            scroll = s.scroll,
        ))
    }

    private fun pdfPrefs(s: ReaderSettings) = PdfiumPreferences(
        fit = if (s.pdfFit == "page") Fit.CONTAIN else Fit.WIDTH,
        scroll = s.pdfScroll, scrollAxis = if (s.pdfScroll) Axis.VERTICAL else Axis.HORIZONTAL, pageSpacing = 8.0,
    )

    private var lastEpubPrefs: EpubPreferences? = null

    private fun submit(s: ReaderSettings) {
        when (val n = navigator) {
            is EpubNavigatorFragment -> epubPrefs(s).let { p -> if (p != lastEpubPrefs) { lastEpubPrefs = p; n.submitPreferences(p) } } // only on change: a re-submit re-paginates the WebView
            is SutoorPdfFragment -> n.applyConfig() // [track-b]
            is PdfNavigatorFragment<*, *> -> (n as PdfiumNavigatorFragment).submitPreferences(pdfPrefs(s))
            else -> {}
        }
    }

    /** PDFs/comics have no text theming: apply the fixed-layout colour mode as a colour filter (invert for dark). */
    private fun applyThemeToContainer(s: ReaderSettings) {
        val t = ReaderThemes.byId(modeId(s))
        if (t.bg.toInt() != containerBg) { containerBg = t.bg.toInt(); container.setBackgroundColor(containerBg) }
        if (kind == Kind.EPUB) { if (containerFilterKey != null) { containerFilterKey = null; container.setLayerType(View.LAYER_TYPE_NONE, null) }; return }
        val m = when {
            t.dark && s.pdfInvertImages -> ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)).apply {
                val fg = t.fg.toInt(); val k = (((fg shr 16) and 0xFF) + ((fg shr 8) and 0xFF) + (fg and 0xFF)) / 765f
                postConcat(ColorMatrix().apply { setScale(k.coerceAtLeast(0.6f), k.coerceAtLeast(0.6f) * (if (t.id == "console") 1.2f else 1f), k.coerceAtLeast(0.6f) * (if (t.id == "console") 0.6f else 1f), 1f) })
            }
            t.id.startsWith("sepia") || t.id == "sand" || t.id == "paper" -> ColorMatrix(floatArrayOf(0.95f, 0f, 0f, 0f, 0f, 0f, 0.88f, 0f, 0f, 0f, 0f, 0f, 0.76f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            else -> null
        }
        // perf-reading-2026-12: this runs on EVERY reader-settings emission (e.g. each brightness-slider tick); re-setting
        // the layer re-created/invalidated the full-screen hardware layer each time → flicker. Only touch it on change.
        val key = m?.array?.contentToString()
        if (key == containerFilterKey) return
        containerFilterKey = key
        if (m == null) container.setLayerType(View.LAYER_TYPE_NONE, null)
        else container.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(m) })
    }
    private var containerFilterKey: String? = "unset"
    private var containerBg = 0

    private fun applyWindow(s: ReaderSettings) {
        if (s.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = Brightness.window(s.brightness) }
        val o = when (s.orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "rev_portrait" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            "rev_landscape" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            "sensor" -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != o) requestedOrientation = o
    }

    override fun setControls(show: Boolean) {
        val effectiveShow = show && !ui.screenLocked.value
        ui.controls.value = effectiveShow
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val fullscreen = app.prefs.app.value.fullscreen != "off" || ui.screenLocked.value
        if (effectiveShow || !fullscreen) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
        val dark = ReaderThemes.byId(modeId(prefs.reader.value)).dark
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val ic = WindowCompat.getInsetsController(window, window.decorView)
        ic.isAppearanceLightStatusBars = !effectiveShow && !dark
        ic.isAppearanceLightNavigationBars = !effectiveShow && !dark
    }

    override fun toggleScreenLock() {
        val next = !ui.screenLocked.value
        ui.screenLocked.value = next
        setControls(false)
        SutoorSoundEngine.play(this, SoundCue.LOCK)
        Toast.makeText(
            this,
            if (next) "تم قفل شاشة القراءة للرواية 🔒 — اضغط مطوّلاً على الرمز لفك القفل"
            else "تم فك قفل شاشة القراءة 🔓",
            Toast.LENGTH_SHORT,
        ).show()
    }

    override fun updateSettings(f: (ReaderSettings) -> ReaderSettings) = prefs.setReader(f(prefs.reader.value))
    override fun close() = finish()

    // ------------------------------------------------------------------ navigation (+ ReadEra page history)
    /** v1.1: uptime of the last deliberate jump (TOC, slider, go-to-page): those keep the bars; plain page turns hide them. */
    private var lastJumpAt = 0L
    private var lastTurnPos = -1
    private fun jumpFrom() { lastJumpAt = android.os.SystemClock.uptimeMillis(); readerG.onJump(); ui.locator.value?.let { history.jump(it) }; syncHistory() } // [integrator] jumps are not page turns
    private fun syncHistory() {
        ui.canBack.value = history.canBack; ui.canForward.value = history.canForward
        ui.backPage.intValue = history.backTop?.locations?.position ?: 0
        ui.forwardPage.intValue = history.forwardTop?.locations?.position ?: 0
    }

    override fun go(link: Link) { jumpFrom(); navigator?.go(link, animated = false); setControls(false) }
    override fun go(locator: Locator) { jumpFrom(); navigator?.go(locator, animated = false); setControls(false) }
    override fun goToProgression(p: Double) {
        jumpFrom()
        if (rb.pdfEngineActive && positions.isEmpty()) { // v1.1: engine PDFs have no Readium positions service
            val n = rb.b.pdfPages.intValue
            if (n > 0) rb.pdfGoTo((p.coerceIn(0.0, 1.0) * n).toInt().coerceIn(0, n - 1))
            return
        }
        lifecycleScope.launch { publication.locateProgression(p.coerceIn(0.0, 1.0))?.let { navigator?.go(it) } }
    }
    override fun goToPosition(n: Int) { positions.getOrNull(n - 1)?.let { go(it) } ?: run { if (rb.pdfEngineActive) { jumpFrom(); rb.pdfGoTo(n - 1) } } } // [track-b]
    override fun historyBack() { readerG.onJump(); val cur = ui.locator.value ?: return; history.goBack(cur)?.let { navigator?.go(it) }; syncHistory() }
    override fun historyForward() { readerG.onJump(); val cur = ui.locator.value ?: return; history.goForward(cur)?.let { navigator?.go(it) }; syncHistory() }
    override fun pinHistory() { ui.locator.value?.let { history.pin(it) }; syncHistory(); Toast.makeText(this, R.string.added_to_history, Toast.LENGTH_SHORT).show() }
    private fun next() { rb.flip(1) } // [track-b] page animations #30
    private fun prev() { rb.flip(-1) }

    // [track-b] #29 keyboard & Bluetooth page turners (before the WebView consumes arrows/space)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && rb.onKey(event)) || super.dispatchKeyEvent(event)

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (prefs.reader.value.volumeKeys && !ui.controls.value && navigator != null) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) { next(); return true }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) { prev(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ------------------------------------------------------------------ colour modes
    override fun toggleDayNight() {
        val s = prefs.reader.value
        val name: String
        if (kind == Kind.EPUB) {
            val (n, p) = ReaderThemes.toggle(s.themeId, s.themePrev); updateSettings { it.copy(themeId = n, themePrev = p) }; name = ReaderThemes.byId(n).localizedName(this) /* [track-c] */
        } else {
            val (n, p) = ReaderThemes.toggle(s.pdfThemeId, s.pdfThemePrev); updateSettings { it.copy(pdfThemeId = n, pdfThemePrev = p) }; name = ReaderThemes.byId(n).localizedName(this) /* [track-c] */
        }
        Toast.makeText(this, getString(R.string.color_mode_toast, name), Toast.LENGTH_SHORT).show()
    }
    private fun isAr() = resources.configuration.locales[0].language == "ar"

    // ------------------------------------------------------------------ bookmarks & quotes
    private fun refreshBookmarkState() {
        val p = ui.locator.value?.locations?.totalProgression ?: return
        ui.bookmarked.value = ui.annotations.value.any { it.kind == AnnKind.BOOKMARK && kotlin.math.abs(it.progression - p) < 0.0005 }
    }

    override fun toggleBookmark() {
        val loc = ui.locator.value ?: return
        val p = loc.locations.totalProgression ?: 0.0
        val existing = ui.annotations.value.firstOrNull { it.kind == AnnKind.BOOKMARK && kotlin.math.abs(it.progression - p) < 0.0005 }
        if (existing != null) { repo.deleteAnnotation(existing.id); Toast.makeText(this, R.string.bookmark_removed, Toast.LENGTH_SHORT).show() }
        else addBookmark()
    }

    override fun addBookmark() {
        val loc = ui.locator.value ?: return
        repo.addAnnotation(book.id, AnnKind.BOOKMARK, loc.toJSON().toString(), loc.text.highlight?.take(200), null, 0, ui.chapter.value, loc.locations.totalProgression ?: 0.0)
        readerG.onBookmark(container) // [integrator] #141
        Toast.makeText(this, R.string.bookmark_added, Toast.LENGTH_SHORT).show()
    }

    private fun refreshAnnotations() {
        val list = repo.annotations(book.id)
        ui.annotations.value = list
        refreshBookmarkState()
        val nav = navigator as? DecorableNavigator ?: return
        val decos = list.filter { it.kind != AnnKind.BOOKMARK }.mapNotNull { a ->
            val loc = runCatching { Locator.fromJSON(JSONObject(a.locator)) }.getOrNull() ?: return@mapNotNull null
            Decoration(id = a.id.toString(), locator = loc, style = rb.decorationStyle(a)) // [track-b] #87 styles
        }
        lifecycleScope.launch { nav.applyDecorations(decos, GROUP) }
    }

    /** Quote = highlight the selection in the last used colour; [withNote] opens the note editor. */
    private fun addQuote(withNote: Boolean) {
        val sel = navigator as? SelectableNavigator ?: return
        lifecycleScope.launch {
            val s = sel.currentSelection() ?: return@launch
            val loc = s.locator
            val color = Highlights.at(prefs.reader.value.quoteColor)
            val id = repo.addAnnotation(book.id, AnnKind.HIGHLIGHT, loc.toJSON().toString(), loc.text.highlight, null, color, ui.chapter.value, loc.locations.totalProgression ?: ui.progression.value)
            rb.onAnnotationCreated(id) // [track-b]
            readerG.onQuote(container) // [integrator] #141
            sel.clearSelection()
            if (withNote) ui.editing.value = repo.annotations(book.id).firstOrNull { it.id == id }
        }
    }

    override fun saveNote(a: Annotation, note: String?, color: Int?) { repo.updateAnnotation(a.id, note?.ifBlank { null }, color); color?.let { rememberColor(it) }; ui.editing.value = null }
    override fun deleteAnnotation(a: Annotation) { repo.deleteAnnotation(a.id); ui.editing.value = null; ui.quote.value = null }
    override fun renameBookmark(a: Annotation, name: String?) = repo.renameBookmark(a.id, name?.ifBlank { null })
    override fun deleteAll(bookmarks: Boolean) = repo.deleteAll(book.id, bookmarks)
    override fun setQuoteColor(a: Annotation, color: Int) { repo.setAnnotationColor(a.id, color); rememberColor(color); ui.quote.value = null }
    private fun rememberColor(color: Int) { val i = Highlights.colors.indexOf(color); if (i >= 0) updateSettings { it.copy(quoteColor = i) } }
    override fun exportNotes() = Export.share(this, book.title, ui.annotations.value)

    // ------------------------------------------------------------------ text actions
    override fun copyText(t: String) = TextActions.copy(this, t)
    override fun shareText(t: String) = TextActions.share(this, t, book.title)
    override fun translate(t: String) = TextActions.translate(this, t)
    override fun dictionary(t: String) = TextActions.dictionary(this, t, book.id, ui.chapter.value)
    override fun webSearch(t: String) = TextActions.webSearch(this, t)

    private fun withSelection(f: (String) -> Unit) {
        val sel = navigator as? SelectableNavigator ?: return
        lifecycleScope.launch {
            val text = sel.currentSelection()?.locator?.text?.highlight?.trim().orEmpty()
            sel.clearSelection()
            if (text.isNotEmpty()) f(text)
        }
    }

    /** ReadEra selection bar: Copy · Quote · Translate · Dictionary, and ⋮ More → Note · Web search · Share · Read aloud. */
    private val selectionCallback = object : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val ext = prefs.reader.value.selectionExtended
            fun add(id: Int, order: Int, title: Int, always: Boolean) {
                menu.add(Menu.NONE, id, order, title).setShowAsAction(if (always) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_NEVER)
            }
            add(1001, 0, R.string.copy, true)
            add(1002, 1, R.string.quote, true)
            add(1003, 2, R.string.translate, ext)
            add(1004, 3, R.string.dictionary, ext)
            add(1005, 4, R.string.note, false)
            add(1006, 5, R.string.web_search, false)
            add(1007, 6, R.string.share, false)
            add(1008, 7, R.string.read_aloud_selected, false)
            if (TrackD.prefs(this@ReaderActivity).aiEnabled) add(1009, 8, R.string.d_ai, false) // [track-d]
            return true
        }
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                1001 -> withSelection { copyText(it) }
                1002 -> addQuote(false)
                1003 -> withSelection { translate(it) }
                1004 -> withSelection { dictionary(it) }
                1005 -> addQuote(true)
                1006 -> withSelection { webSearch(it) }
                1007 -> withSelection { shareText(TextActions.quoteText(it, book.title, book.author, null)) }
                1009 -> withSelection { trackDr?.openAi(it) } // [track-d]
                1008 -> lifecycleScope.launch {
                    val sel = (navigator as? SelectableNavigator)?.currentSelection()
                    (navigator as? SelectableNavigator)?.clearSelection()
                    startTtsAt(sel?.locator)
                }
                else -> return false
            }
            mode.finish(); return true
        }
        override fun onDestroyActionMode(mode: ActionMode) {}
    }

    // ------------------------------------------------------------------ search (results highlighted, back/forth)
    private var searchJob: Job? = null
    override fun search(query: String) {
        searchJob?.cancel()
        ui.searchResults.value = emptyList(); ui.searchIndex.intValue = -1
        if (query.isBlank()) return
        ui.searching.value = true
        searchJob = lifecycleScope.launch {
            try {
                if (rb.pdfEngineActive) { ui.searchResults.value = rb.searchPdf(query); decorateSearch(); return@launch } // [track-b] #39
                val it = publication.search(query, org.readium.r2.shared.publication.services.search.SearchService.Options(caseSensitive = false, diacriticSensitive = false)) /* [track-c] #57 */ ?: run { ui.searching.value = false; return@launch }
                val acc = mutableListOf<Locator>()
                while (acc.size < 500) {
                    val page = it.next().getOrNull() ?: break
                    acc += page.locators
                    ui.searchResults.value = acc.toList()
                }
                it.close()
                // [integrator] Track C #56: one Arabic word also finds its root family (الكتاب، يكتبون، مكتوب…)
                if (kind == Kind.EPUB && RootSearch.eligible(query))
                    ui.searchResults.value = RootSearch.merge(acc, RootSearch.search(publication, query))
                decorateSearch()
            } finally { ui.searching.value = false }
        }
    }

    override fun searchStep(delta: Int) {
        val r = ui.searchResults.value
        if (r.isEmpty()) return
        val i = ((ui.searchIndex.intValue + delta) % r.size + r.size) % r.size
        ui.searchIndex.intValue = i
        readerG.onJump(); navigator?.go(r[i], animated = false) // [integrator]
        decorateSearch()
    }

    override fun clearSearch() {
        searchJob?.cancel(); ui.searchResults.value = emptyList(); ui.searchIndex.intValue = -1
        lifecycleScope.launch { (navigator as? DecorableNavigator)?.applyDecorations(emptyList(), GROUP_SEARCH) }
    }

    private fun decorateSearch() {
        val nav = navigator as? DecorableNavigator ?: return
        val cur = ui.searchIndex.intValue
        val decos = ui.searchResults.value.take(300).mapIndexed { i, l -> Decoration("s$i", l, Decoration.Style.Highlight(tint = if (i == cur) 0xFFFF9800.toInt() else 0xFFFFEB3B.toInt())) }
        lifecycleScope.launch { nav.applyDecorations(decos, GROUP_SEARCH) }
    }

    // ------------------------------------------------------------------ screen
    override fun setOrientation(o: String) = updateSettings { it.copy(orientation = o) }

    // ------------------------------------------------------------------ TTS (EPUB + PDF v4.0)
    override fun ttsStart() {
        if (kind == Kind.PDF) {
            setControls(false)
            rb.speakPdfPage { a, p -> ui.ttsActive.value = a; ui.ttsPlaying.value = p }
            return
        }
        lifecycleScope.launch { startTtsAt(navigator?.firstVisibleElementLocator() ?: ui.locator.value) }
    }
    private fun startTtsAt(from: Locator?) {
        val t = tts ?: return
        t.rate = prefs.reader.value.ttsRate; t.pitch = prefs.reader.value.ttsPitch
        val lang = I18nReader.language(this, book, publication.metadata.languages.firstOrNull()) ?: LibraryModel.guessLanguage(book.title) // [track-c]
        if (!t.start(publication, from, lang)) { Toast.makeText(this, R.string.tts_unavailable, Toast.LENGTH_LONG).show(); return }
        prefs.reader.value.ttsTimerMin.takeIf { it > 0 }?.let { t.setTimer(it); ui.ttsEndAt.longValue = t.endAt }
        setControls(false)
    }
    override fun ttsToggle() { if (kind == Kind.PDF) rb.togglePdfTts() else tts?.toggle() }
    override fun ttsStop() { if (kind == Kind.PDF) rb.stopPdfTts() else tts?.stop() }
    override fun ttsPrev() { if (kind == Kind.PDF) { prev(); rb.speakPdfPage { a, p -> ui.ttsActive.value = a; ui.ttsPlaying.value = p } } else tts?.prev() }
    override fun ttsNext() { if (kind == Kind.PDF) { next(); rb.speakPdfPage { a, p -> ui.ttsActive.value = a; ui.ttsPlaying.value = p } } else tts?.next() }
    override fun ttsTimer(minutes: Int) { tts?.setTimer(minutes); ui.ttsEndAt.longValue = tts?.endAt ?: 0; updateSettings { it.copy(ttsTimerMin = minutes) } }

    private fun onTtsSegment(loc: Locator) {
        val nav = navigator ?: return
        nav.go(loc, animated = false)
        lifecycleScope.launch { (nav as? DecorableNavigator)?.applyDecorations(listOf(Decoration("tts", loc, Decoration.Style.Underline(tint = 0xFF1A95D3.toInt()))), GROUP_TTS) }
    }
    private fun clearTtsDecoration() { lifecycleScope.launch { (navigator as? DecorableNavigator)?.applyDecorations(emptyList(), GROUP_TTS) } }

    override fun onPause() { super.onPause(); if (trackDr?.keepPlaying() != true) { tts?.pause(); if (kind == Kind.PDF) rb.stopPdfTts() }; trackDr?.onPause() } // read-aloud keeps going in the background when that setting is on (every feature is free) [track-d]
    override fun onResume() { super.onResume(); trackDr?.onResume() } // [track-d]
    override fun trackD(action: String) { trackDr?.open(action) } // [track-d]
    override fun onDestroy() { rb.stopPdfTts(); trackDr?.close(); tts?.shutdown(); super.onDestroy() }

    // ------------------------------------------------------------------ book & app
    override fun openGeneralSettings() { startActivity(SettingsActivity.intent(this)) }
    override fun openAboutDocument() {
        startActivity(Intent(this, AboutDocActivity::class.java).putExtra("id", book.id))
    }
    override fun shareFile() {
        val u = runCatching { app.library.shareUri(book) }.getOrNull() ?: return
        val i = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, u).setType(app.library.mimeOf(book)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        TextActions.start(this, Intent.createChooser(i, getString(R.string.share_file)))
    }
    override fun moveToTrash() { repo.trash(listOf(book.id)); finish() }
    override fun setFlag(column: String, value: Boolean) = repo.setFlag(book.id, column, value)
    override fun setReview(rating: Int, text: String?) = repo.setReview(book.id, rating, text)
}
