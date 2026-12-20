package app.sutoor.reader.reader.pdf

import android.graphics.PointF
import android.graphics.RectF
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import app.sutoor.reader.reader.b.PageText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.OverflowableNavigator
import org.readium.r2.navigator.SelectableNavigator
import org.readium.r2.navigator.Selection
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Axis
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import kotlin.reflect.KClass

/**
 * Sutoor's own PDF navigator (#33-#41): a Readium-compatible fragment ([OverflowableNavigator], [DecorableNavigator],
 * [SelectableNavigator]) drawn by [PdfPageView] over PDFium, so the reader activity, bars, bookmarks, quotes, history and
 * tap zones keep working unchanged while the engine adds crop, split, two pages, zoom lock, text selection and ink.
 */
@OptIn(ExperimentalReadiumApi::class)
class SutoorPdfFragment(
    private val doc: PdfDoc,
    private val href: Url,
    private val titles: (Int) -> String?,
    private val initialPage: Int,
    private val callbacks: Callbacks,
) : Fragment(), OverflowableNavigator, DecorableNavigator, SelectableNavigator {

    /** Engine ↔ Track-B controller. */
    interface Callbacks {
        fun config(): PdfPageView.Config
        fun textOf(page: Int): PageText?
        fun onSelection(page: Int, range: IntRange?)
        fun onStroke(stroke: PdfPageView.Stroke)
        fun onLink(uri: String)
        fun onZoom(zoom: Float)
        fun onPage(page: Int)
        fun onViewReady(view: PdfPageView)
    }

    lateinit var pageView: PdfPageView; private set
    private var configured = false
    private val inputListeners = mutableListOf<InputListener>()
    private val decoListeners = HashMap<String, MutableList<DecorableNavigator.Listener>>()
    private val groups = LinkedHashMap<String, List<Decoration>>()

    private val _locator = MutableStateFlow(locatorFor(initialPage))
    override val currentLocator: StateFlow<Locator> get() = _locator

    private val _overflow = MutableStateFlow<OverflowableNavigator.Overflow>(Ov(ReadingProgression.LTR, true))
    override val overflow: StateFlow<OverflowableNavigator.Overflow> get() = _overflow

    private data class Ov(override val readingProgression: ReadingProgression, override val scroll: Boolean) : OverflowableNavigator.Overflow {
        override val axis: Axis get() = if (scroll) Axis.VERTICAL else Axis.HORIZONTAL
    }

    fun locatorFor(page: Int, text: String? = null, rects: String? = null): Locator {
        val n = doc.pageCount.coerceAtLeast(1)
        val p = page.coerceIn(0, n - 1)
        return Locator(
            href = href, mediaType = MediaType.PDF, title = titles(p),
            locations = Locator.Locations(
                fragments = listOf("page=${p + 1}"), position = p + 1, progression = 0.0,
                totalProgression = p.toDouble() / n.toDouble(), // same as Readium's PDF positions
                otherLocations = if (rects != null) mapOf(RECTS to rects) else emptyMap(),
            ),
            text = Locator.Text(highlight = text),
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val v = PdfPageView(requireContext(), doc)
        pageView = v
        v.listener = object : PdfPageView.Listener {
            override fun onTap(viewX: Float, viewY: Float): Boolean = inputListeners.toList().any { it.onTap(TapEvent(PointF(viewX, viewY))) }
            override fun onPageChanged(page: Int) { _locator.value = locatorFor(page); callbacks.onPage(page) }
            override fun onMarkTapped(mark: PdfPageView.Mark, viewRect: RectF, point: PointF): Boolean {
                val d = groups[mark.group]?.firstOrNull { it.id == mark.id } ?: return false
                return decoListeners[mark.group].orEmpty().any { it.onDecorationActivated(DecorableNavigator.OnActivatedEvent(d, mark.group, viewRect, point)) }
            }
            override fun onLink(page: Int?, uri: String?) { if (page != null) go(locatorFor(page)) else if (uri != null) callbacks.onLink(uri) }
            override fun onSelection(page: Int, range: IntRange?) = callbacks.onSelection(page, range)
            override fun onStroke(stroke: PdfPageView.Stroke) = callbacks.onStroke(stroke)
            override fun onZoom(zoom: Float) = callbacks.onZoom(zoom)
            override fun textOf(page: Int): PageText? = callbacks.textOf(page)
        }
        return FrameLayout(requireContext()).apply { addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        applyConfig()
        pageView.post {
            pageView.goToPage(initialPage, false)
            pageView.invalidate()
            _locator.value = locatorFor(pageView.currentPhysicalPage())
        }
        callbacks.onViewReady(pageView)
    }

    /** Re-reads the engine configuration (settings changed). */
    fun applyConfig() {
        if (!::pageView.isInitialized) return
        val c = callbacks.config()
        if (!configured || c != pageView.config) {
            configured = true
            pageView.setup(c)
        }
        _overflow.value = Ov(if (c.rtl) ReadingProgression.RTL else ReadingProgression.LTR, c.vertical)
    }

    // ------------------------------------------------------------------ Navigator
    override fun go(locator: Locator, animated: Boolean): Boolean {
        val p = pageOf(locator) ?: return false
        if (!::pageView.isInitialized) return false
        pageView.goToPage(p, animated)
        _locator.value = locatorFor(p)
        return true
    }

    override fun go(link: Link, animated: Boolean): Boolean {
        val frag = link.url().toString().substringAfter('#', "")
        val p = Regex("page=(\\d+)").find(frag)?.groupValues?.get(1)?.toIntOrNull()?.minus(1) ?: 0
        return go(locatorFor(p), animated)
    }

    override val publicationView: View get() = requireView()
    override fun addInputListener(listener: InputListener) { inputListeners += listener }
    override fun removeInputListener(listener: InputListener) { inputListeners -= listener }
    override fun goForward(animated: Boolean): Boolean = ::pageView.isInitialized && pageView.forward(animated)
    override fun goBackward(animated: Boolean): Boolean = ::pageView.isInitialized && pageView.backward(animated)
    override suspend fun firstVisibleElementLocator(): Locator? = currentLocator.value

    // ------------------------------------------------------------------ decorations
    override suspend fun applyDecorations(decorations: List<Decoration>, group: String) {
        groups[group] = decorations
        if (::pageView.isInitialized) pageView.setMarks(buildMarks())
    }

    private fun buildMarks(): List<PdfPageView.Mark> = groups.flatMap { (g, list) ->
        list.mapNotNull { d ->
            val page = pageOf(d.locator) ?: return@mapNotNull null
            val rects = PdfTextLogic.decodeRects(d.locator.locations.otherLocations[RECTS] as? String)
            if (rects.isEmpty()) return@mapNotNull null
            val st = d.style
            val tint = (st as? Decoration.Style.Tinted)?.tint ?: 0xFFFFD54F.toInt()
            val active = (st as? Decoration.Style.Activable)?.isActive ?: false
            val name = when {
                d.id.startsWith("s") && g.contains("search") -> if (tint == 0xFFFF9800.toInt()) "search_current" else "search"
                st is Decoration.Style.Underline -> "underline"
                st::class.simpleName == "SquigglyStyle" -> "squiggly"
                st::class.simpleName == "StrikeStyle" -> "strike"
                else -> "highlight"
            }
            PdfPageView.Mark(d.id, g, page, rects, tint, name, active)
        }
    }

    override fun <T : Decoration.Style> supportsDecorationStyle(style: KClass<T>): Boolean = true
    override fun addDecorationListener(group: String, listener: DecorableNavigator.Listener) { decoListeners.getOrPut(group) { mutableListOf() } += listener }
    override fun removeDecorationListener(listener: DecorableNavigator.Listener) { decoListeners.values.forEach { it -= listener } }

    // ------------------------------------------------------------------ selection
    override suspend fun currentSelection(): Selection? {
        if (!::pageView.isInitialized) return null
        val (page, range) = pageView.selection() ?: return null
        val t = callbacks.textOf(page) ?: return null
        val text = t.text.substring(range.first, (range.last + 1).coerceAtMost(t.text.length)).replace('\n', ' ').trim()
        if (text.isEmpty()) return null
        val rects = PdfTextLogic.lineRects(t, range)
        val r = rects.firstOrNull()?.let { pageView.screenRectOf(page, it) }
        return Selection(locatorFor(page, text, PdfTextLogic.encodeRects(rects)), r)
    }

    override fun clearSelection() { if (::pageView.isInitialized) pageView.clearSelection() }

    companion object {
        const val RECTS = "sutoorRects"

        fun pageOf(l: Locator): Int? =
            l.locations.position?.minus(1)
                ?: l.locations.fragments.firstNotNullOfOrNull { Regex("page=(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull()?.minus(1) }

        fun factory(make: () -> SutoorPdfFragment): FragmentFactory = object : FragmentFactory() {
            override fun instantiate(classLoader: ClassLoader, className: String): Fragment =
                if (className == SutoorPdfFragment::class.java.name) make() else super.instantiate(classLoader, className)
        }
    }
}
