package app.sutoor.reader.reader.pdf

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import app.sutoor.reader.reader.b.PageText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The page surface of Sutoor's PDF engine: continuous vertical scroll or horizontal page-by-page flipping, fit width /
 * fit page, two pages side by side (RTL-aware spreads), smart crop & split (virtual pages), pinch zoom with an optional
 * zoom lock, sharp re-rendering of the visible region when zoomed, and overlays for highlights, search hits, the text
 * selection, links and pen strokes.
 */
@SuppressLint("ViewConstructor")
class PdfPageView(context: Context, private val doc: PdfDoc) : View(context) {

    // ------------------------------------------------------------------ configuration
    data class Config(
        val vertical: Boolean = true, val fitPage: Boolean = false, val twoUp: Boolean = false, val rtl: Boolean = false,
        val crop: FRect? = null, val split: Boolean = false, val lockZoom: Boolean = false, val lockedZoom: Float = 1f,
        val enhance: Boolean = false, val pageAnim: String = "slide",
    )

    /** A highlight or mark on a physical page, in page fractions. style: highlight | underline | squiggly | strike | search | search_current. */
    data class Mark(val id: String, val group: String, val page: Int, val rects: List<FRect>, val color: Int, val style: String, val active: Boolean = false)

    data class Stroke(val page: Int, val color: Int, val width: Float, val points: FloatArray, val id: Long = 0)

    interface Listener {
        fun onTap(viewX: Float, viewY: Float): Boolean
        fun onPageChanged(page: Int)
        fun onMarkTapped(mark: Mark, viewRect: RectF, point: PointF): Boolean
        fun onLink(page: Int?, uri: String?)
        fun onSelection(page: Int, range: IntRange?)
        fun onStroke(stroke: Stroke)
        fun onZoom(zoom: Float)
        fun textOf(page: Int): PageText?
    }

    var listener: Listener? = null
    var config = Config(); private set
    private var vpages: List<VirtualPage> = emptyList()
    private var spreads: List<List<Int>> = emptyList()

    // layout (unzoomed content coordinates, px)
    private val rowTop = ArrayList<Float>()
    private val rowHeight = ArrayList<Float>()
    private val slot = HashMap<Int, RectF>() // vpage index → rect inside its row (row-local x, y relative to row top)
    private var contentH = 0f
    private val gap get() = if (config.vertical) 10f * resources.displayMetrics.density else 0f

    // viewport
    private var zoom = 1f
    private var scrollX0 = 0f   // zoomed content offset
    private var scrollY0 = 0f
    private var spreadIndex = 0 // horizontal mode: current spread
    private var slide = 0f      // horizontal mode: drag offset in px (positive = content moved right)
    private var fade = 1f

    // rendering — priority queue so visible previews ALWAYS run before full-res & prefetches (zero blank-page stall!)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val renderDispatcher = Dispatchers.IO.limitedParallelism(1)
    private data class RenderTask(val vi: Int, val w: Int, val h: Int, val key: String, val enhance: Boolean, val gen: Int, val priority: Int, val seq: Long) : Comparable<RenderTask> {
        override fun compareTo(other: RenderTask): Int =
            if (priority != other.priority) priority.compareTo(other.priority) else seq.compareTo(other.seq)
    }
    private val queueLock = Any()
    private val renderQueue = java.util.PriorityQueue<RenderTask>()
    private var taskSeq = 0L
    private val wakeSignal = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var workerStarted = false
    private var lastLayoutW = 0
    private var lastTwoUp = false
    // LRU by bytes (PdfRenderMath.cacheBytes; resized to the screen in onSizeChanged). [widths] indexes what is cached
    // per virtual page so a frame can pick the sharpest fallback without copying the cache.
    private val widths = HashMap<Int, java.util.TreeSet<Int>>()
    private val cache = object : LruCache<String, Bitmap>(PdfRenderMath.cacheBytes(Runtime.getRuntime().maxMemory(), 0)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (newValue != null) return
            val parts = key.split('@'); val vi = parts[0].toIntOrNull() ?: return; val w = parts.getOrNull(1)?.toIntOrNull() ?: return
            widths[vi]?.let { it.remove(w); if (it.isEmpty()) widths.remove(vi) }
        }
    }
    private val pending = HashSet<String>()
    /** Virtual pages worth rendering right now (visible + the neighbours we prefetch); read by the render thread. */
    @Volatile private var wanted: Set<Int> = emptySet()
    /** True while a pinch or zoom animation runs: draw the best cached bitmap, render nothing new until it settles. */
    private var zooming = false
    /** Bumped whenever the layout/config changes, so an in-flight render of the old layout is dropped, not cached. */
    @Volatile private var gen = 0
    private var detail: Triple<Int, RectF, Bitmap>? = null // vpage, content rect it covers, bitmap
    private var detailJob: Job? = null

    // overlays
    private var marks: List<Mark> = emptyList()
    private var strokes: List<Stroke> = emptyList()
    var inkMode = false
        set(v) { field = v; current = null; invalidate() }
    var inkColor = 0xFF1565C0.toInt()
    var inkWidth = 3f
    private var current: MutableList<Float>? = null
    private var currentPage = -1
    private var selPage = -1
    private var selAnchor = -1
    private var selRange: IntRange? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint().apply { color = 0x22000000 }
    private val placeholder = Paint().apply { color = 0xFFFAF6EE.toInt() }
    private val placeholderLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8C857B.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 15f * resources.displayMetrics.density
    }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    private fun ensureRenderWorker() {
        if (workerStarted) return
        workerStarted = true
        scope.launch {
            while (true) {
                val task = synchronized(queueLock) {
                    while (renderQueue.isNotEmpty()) {
                        val t = renderQueue.poll()!!
                        if (t.gen == gen && t.vi in wanted && cache.get(t.key) == null) return@synchronized t
                        pending.remove(t.key)
                    }
                    null
                }
                if (task == null) {
                    wakeSignal.receive()
                    continue
                }
                val v = vpages.getOrNull(task.vi)
                if (v == null || task.gen != gen || task.vi !in wanted) {
                    synchronized(queueLock) { pending.remove(task.key) }
                    continue
                }
                val bmp = withContext(renderDispatcher) {
                    if (task.gen != gen || task.vi !in wanted) null
                    else doc.render(v.page, v.src, task.w, task.h, preferRgb565 = !task.enhance)?.let { b ->
                        if (task.enhance) enhanced(b) else b
                    }
                }
                synchronized(queueLock) { pending.remove(task.key) }
                if (task.gen != gen) continue
                if (bmp != null) {
                    cache.put(task.key, bmp)
                    widths.getOrPut(task.vi) { java.util.TreeSet() } += task.w
                    invalidate()
                }
            }
        }
    }

    private val scroller = OverScroller(context)
    private var flingAnim: ValueAnimator? = null

    // ------------------------------------------------------------------ public API
    fun setup(c: Config) {
        ensureRenderWorker()
        val keepPage = if (vpages.isEmpty()) -1 else currentPhysicalPage()
        config = c
        vpages = PdfLayout.virtualPages(doc.pageCount, c.crop, c.split, c.rtl) { p ->
            if (!c.split) false else runCatching { PdfLayout.looksDouble(doc.fastSize(p).first, doc.fastSize(p).second) }.getOrDefault(false)
        }
        lastTwoUp = PdfLayout.useTwoUp(c.twoUp, width, height)
        spreads = PdfLayout.spreads(vpages.size, lastTwoUp, c.rtl)
        synchronized(queueLock) { gen++; renderQueue.clear(); pending.clear() }
        cache.evictAll(); widths.clear(); detail = null
        zoom = if (c.lockZoom) PdfLayout.clampZoom(c.lockedZoom, true, c.lockedZoom) else 1f
        relayout()
        if (keepPage >= 0) goToPage(keepPage, false)
        invalidate()
    }

    fun setMarks(m: List<Mark>) { marks = m; invalidate() }
    fun setStrokes(s: List<Stroke>) { strokes = s; invalidate() }
    fun clearSelection() { selRange = null; selPage = -1; invalidate() }
    fun selection(): Pair<Int, IntRange>? = selRange?.let { selPage to it }
    val zoomLevel get() = zoom
    val pageCount get() = doc.pageCount

    fun currentPhysicalPage(): Int {
        if (vpages.isEmpty()) return 0
        val v = if (config.vertical) {
            val y = (scrollY0 + height * 0.3f) / zoom
            val row = rowAt(y)
            spreads.getOrNull(row)?.minOrNull() ?: 0
        } else spreads.getOrNull(spreadIndex)?.minOrNull() ?: 0
        return vpages.getOrNull(v)?.page ?: 0
    }

    fun goToPage(page: Int, animated: Boolean) {
        if (vpages.isEmpty()) return
        val v = PdfLayout.virtualIndexOf(vpages, page.coerceIn(0, doc.pageCount - 1))
        val row = PdfLayout.spreadOf(spreads, v)
        if (config.vertical) {
            scrollY0 = (rowTop.getOrElse(row) { 0f } * zoom).coerceIn(0f, maxScrollY())
        } else {
            if (animated && row != spreadIndex) animateTo(row) else { spreadIndex = row; scrollY0 = 0f }
        }
        // Kick off immediate priority render of the target spread + immediate neighbours BEFORE waiting for next frame
        if (width > 0) {
            val wSet = HashSet<Int>()
            for (r in (row - 1)..(row + 1)) spreads.getOrNull(r)?.let { wSet += it }
            wanted = wSet
            spreads.getOrNull(row)?.forEach { vi ->
                val s = slot[vi] ?: return@forEach
                val bw = baseWidth(s.width() * zoom)
                if (cache.get(key(vi, bw)) == null) {
                    if (widths[vi].isNullOrEmpty()) request(vi, PdfRenderMath.previewWidth(bw), priority = 0)
                    request(vi, bw, priority = 1)
                }
            }
        }
        notifyPage(); invalidate()
    }

    /** Auto-scroll (#28): moves the content up by [dy] px; horizontal mode turns the page when the bottom is reached. */
    fun nudge(dy: Float): Boolean {
        if (config.vertical) {
            if (scrollY0 >= maxScrollY() - 0.5f) return false
            scrollY0 = (scrollY0 + dy).coerceAtMost(maxScrollY()); notifyPage(); invalidate(); return true
        }
        if (scrollY0 < maxScrollY() - 0.5f) { scrollY0 = (scrollY0 + dy).coerceAtMost(maxScrollY()); invalidate(); return true }
        return false // horizontal page fully visible: the caller turns the page after a dwell time
    }

    /** Next screen: horizontal → next spread; vertical → scroll by 90 % of the viewport. */
    fun forward(animated: Boolean): Boolean = step(+1, animated)
    fun backward(animated: Boolean): Boolean = step(-1, animated)

    private fun step(dir: Int, animated: Boolean): Boolean {
        if (config.vertical) {
            val target = (scrollY0 + dir * height * 0.9f).coerceIn(0f, maxScrollY())
            if (abs(target - scrollY0) < 1f) return false
            if (animated && config.pageAnim != "none") smoothScrollY(target) else { scrollY0 = target; notifyPage(); invalidate() }
            return true
        }
        // zoomed in horizontally: first pan inside the page
        val maxX = maxScrollX()
        if (zoom > 1.01f && maxX > 0) {
            val forwardIsLeft = config.rtl
            val target = scrollX0 + (if ((dir > 0) != forwardIsLeft) 1 else -1) * width * 0.9f
            if (target in -1f..(maxX + 1f) && abs(target.coerceIn(0f, maxX) - scrollX0) > 1f) { scrollX0 = target.coerceIn(0f, maxX); invalidate(); return true }
        }
        val n = spreadIndex + dir
        if (n !in spreads.indices) return false
        if (animated && config.pageAnim != "none") animateTo(n) else { spreadIndex = n; scrollX0 = if (config.lockZoom) scrollX0 else if (config.rtl && zoom > 1.01f) maxScrollX() else 0f; scrollY0 = keptY(); notifyPage(); invalidate() }
        return true
    }

    // ------------------------------------------------------------------ layout
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        ensureRenderWorker()
        cache.resize(PdfRenderMath.cacheBytes(Runtime.getRuntime().maxMemory(), PdfRenderMath.bitmapBytes(w, h)))
        val newTwoUp = PdfLayout.useTwoUp(config.twoUp, w, h)
        val layoutChanged = w != lastLayoutW || newTwoUp != lastTwoUp || vpages.isEmpty() || slot.isEmpty()
        if (!layoutChanged && config.vertical) {
            // Only height changed (e.g. reader toolbar / status bar toggled): NEVER wipe cached bitmaps or snap scroll!
            scrollY0 = scrollY0.coerceIn(0f, maxScrollY())
            invalidate()
            return
        }
        val keep = if (vpages.isEmpty()) 0 else currentPhysicalPage()
        lastLayoutW = w
        lastTwoUp = newTwoUp
        if (vpages.isNotEmpty()) {
            spreads = PdfLayout.spreads(vpages.size, newTwoUp, config.rtl)
            if (w != oldw || newTwoUp != PdfLayout.useTwoUp(config.twoUp, oldw, oldh)) {
                synchronized(queueLock) { gen++; renderQueue.clear(); pending.clear() }
                cache.evictAll(); widths.clear(); detail = null
            }
        }
        relayout(); goToPage(keep, false)
    }

    private fun srcAspect(v: VirtualPage): Float { val (w, h) = doc.fastSize(v.page); return (w * v.src.width) / (h * v.src.height) }

    private fun relayout() {
        rowTop.clear(); rowHeight.clear(); slot.clear()
        if (width == 0 || vpages.isEmpty()) return
        var y = 0f
        val vw = width.toFloat(); val vh = height.toFloat()
        for ((ri, row) in spreads.withIndex()) {
            val aspects = row.map { srcAspect(vpages[it]) }
            val unitW = aspects.sum() // total width at height 1
            var h = vw / unitW        // fit width
            if (config.fitPage || !config.vertical) h = min(h, vh)
            if (!config.vertical && !config.fitPage) h = vw / unitW // horizontal fit-width: may be taller than the screen (pan vertically)
            val totalW = unitW * h
            var x = (vw - totalW) / 2f
            row.forEachIndexed { i, vi -> val w = aspects[i] * h; slot[vi] = RectF(x, 0f, x + w, h); x += w }
            val rowH = if (config.vertical) h else max(h, vh)
            if (!config.vertical && h < vh) row.forEach { vi -> slot[vi]!!.offset(0f, (vh - h) / 2f) }
            rowTop += y; rowHeight += rowH
            y += rowH + gap
            if (ri == spreads.lastIndex) y -= gap
        }
        contentH = y
    }

    private fun rowAt(contentY: Float): Int {
        if (rowTop.isEmpty()) return 0
        var lo = 0; var hi = rowTop.size - 1
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (rowTop[mid] <= contentY) lo = mid else hi = mid - 1 }
        return lo
    }

    private fun maxScrollY(): Float = if (config.vertical) max(0f, contentH * zoom - height) else max(0f, (rowHeight.getOrElse(spreadIndex) { height.toFloat() }) * zoom - height)
    private fun maxScrollX(): Float = max(0f, width * zoom - width)

    /** Screen rect of virtual page [vi] (null if not laid out). Horizontal mode: only pages of [row]. */
    private fun screenRect(vi: Int, rowIdx: Int, dx: Float = 0f): RectF? {
        val s = slot[vi] ?: return null
        val top = if (config.vertical) rowTop[rowIdx] else 0f
        return RectF(s.left * zoom - scrollX0 + dx, (top + s.top) * zoom - scrollY0, s.right * zoom - scrollX0 + dx, (top + s.bottom) * zoom - scrollY0)
    }

    private fun visibleRows(): List<Pair<Int, Float>> { // row index + horizontal offset
        if (spreads.isEmpty()) return emptyList()
        if (!config.vertical) {
            val out = ArrayList<Pair<Int, Float>>()
            out += spreadIndex to slide
            // neighbour that slides in (RTL: the next spread enters from the left)
            if (slide != 0f) {
                val dirNext = if (config.rtl) slide > 0 else slide < 0
                val n = spreadIndex + if (dirNext) 1 else -1
                if (n in spreads.indices) out += n to (slide + if (slide > 0) -width.toFloat() else width.toFloat())
            }
            return out
        }
        val first = rowAt(scrollY0 / zoom)
        val out = ArrayList<Pair<Int, Float>>()
        var r = first
        while (r < spreads.size && rowTop[r] * zoom - scrollY0 < height) { out += r to 0f; r++ }
        return out
    }

    // ------------------------------------------------------------------ drawing
    override fun onDraw(canvas: Canvas) {
        if (vpages.isEmpty()) return
        val rows = visibleRows()
        // what the render thread may still work on: visible pages + one spread/row either side (prefetch)
        val want = HashSet<Int>()
        rows.forEach { (ri, _) -> want += spreads[ri] }
        val firstRow = rows.minOfOrNull { it.first } ?: 0; val lastRow = rows.maxOfOrNull { it.first } ?: 0
        val span = PdfRenderMath.prefetchSpan(config.vertical) // v1.1: paged mode prepares two spreads each way
        for (d in 1..span) { spreads.getOrNull(firstRow - d)?.let { want += it }; spreads.getOrNull(lastRow + d)?.let { want += it } }
        wanted = want
        paint.alpha = (fade * 255).toInt()
        for ((ri, dx) in rows) {
            for (vi in spreads[ri]) {
                val r = screenRect(vi, ri, dx) ?: continue
                canvas.drawRect(r.left + 2, r.top + 3, r.right + 2, r.bottom + 3, shadow)
                val baseW = baseWidth(r.width())
                val bmp = bitmapFor(vi, baseW)
                if (bmp != null) {
                    canvas.drawBitmap(bmp, null, r, paint)
                } else {
                    canvas.drawRect(r, placeholder)
                    val pageNum = vpages[vi].page + 1
                    canvas.drawText("صفحة $pageNum", r.centerX(), r.centerY(), placeholderLabel)
                }
                detail?.let { (dv, cr, db) -> if (dv == vi && dx == 0f) {
                    val top = if (config.vertical) rowTop[ri] else 0f
                    val dr = RectF(cr.left * zoom - scrollX0 + dx, (top + cr.top) * zoom - scrollY0, cr.right * zoom - scrollX0 + dx, (top + cr.bottom) * zoom - scrollY0)
                    canvas.drawBitmap(db, null, dr, paint)
                } }
                drawOverlays(canvas, vi, r)
            }
        }
        paint.alpha = 255
        if (!zooming) {
            prefetch(firstRow - 1, lastRow + 1)
            // farther neighbours (paged mode): a cheap preview only, so a quick double flip never lands on grey
            for (d in 2..span) previewOnly(firstRow - d, lastRow + d)
        }
    }

    /** Base render width: the page's fit-size width × a quantised zoom step (crisp, and stable during a pinch). */
    private fun baseWidth(screenW: Float): Int = PdfRenderMath.baseWidth(screenW / zoom, zoom)

    private fun key(vi: Int, w: Int) = "$vi@$w@${config.enhance}"

    private fun bitmapFor(vi: Int, w: Int): Bitmap? {
        cache.get(key(vi, w))?.let { return it }
        // keep showing the sharpest bitmap we already have (never a blank flash) while the exact one renders
        val fb = widths[vi]?.let { PdfRenderMath.bestFallback(it, w) }?.let { cache.get(key(vi, it)) }
        // Priority 0: visible page quick preview (<15ms); Priority 1: visible page full-res
        if (fb == null) request(vi, PdfRenderMath.previewWidth(w), priority = 0)
        if (!zooming || fb == null) request(vi, w, priority = 1)
        return fb
    }

    /** A preview-size render of the pages of [rows] that have nothing cached yet. */
    private fun previewOnly(vararg rows: Int) {
        for (ri in rows) {
            val row = spreads.getOrNull(ri) ?: continue
            for (vi in row) {
                if (!widths[vi].isNullOrEmpty()) continue
                val s = slot[vi] ?: continue
                request(vi, PdfRenderMath.previewWidth(baseWidth(s.width() * zoom)), priority = 2)
            }
        }
    }

    /** Neighbour rows/spreads, so a page turn or scroll reveals a rendered page instead of the grey placeholder. */
    private fun prefetch(vararg rows: Int) {
        for (ri in rows) {
            val row = spreads.getOrNull(ri) ?: continue
            for (vi in row) {
                val s = slot[vi] ?: continue
                val w = baseWidth(s.width() * zoom)
                if (cache.get(key(vi, w)) == null) {
                    if (widths[vi].isNullOrEmpty()) request(vi, PdfRenderMath.previewWidth(w), priority = 2)
                    request(vi, w, priority = 3)
                }
            }
        }
    }

    private fun request(vi: Int, w: Int, priority: Int = 1) {
        ensureRenderWorker()
        val k = key(vi, w)
        val v = vpages.getOrNull(vi) ?: return
        val h = PdfRenderMath.heightFor(w, srcAspect(v))
        if (!PdfRenderMath.fits(w, h)) return
        synchronized(queueLock) {
            if (cache.get(k) != null || !pending.add(k)) return
            renderQueue.add(RenderTask(vi, w, h, k, config.enhance, gen, priority, ++taskSeq))
        }
        wakeSignal.trySend(Unit)
    }

    private fun enhanced(b: Bitmap): Bitmap {
        val px = PdfDoc.pixels(b)
        return PdfDoc.fromPixels(ScanImage.enhance(px, b.width, b.height, deskew = true), b.width, b.height)
    }

    /** After zoom/scroll settles: render the visible part of the page under the centre at screen resolution. */
    private fun scheduleDetail() {
        detailJob?.cancel()
        if (!PdfRenderMath.needsDetail(zoom)) { if (detail != null) { detail = null; invalidate() }; return }
        val g = gen
        detailJob = scope.launch {
            kotlinx.coroutines.delay(160)
            val rows = visibleRows().filter { it.second == 0f }
            var best: Pair<Int, Int>? = null; var bestArea = 0f
            for ((ri, _) in rows) for (vi in spreads[ri]) {
                val r = screenRect(vi, ri) ?: continue
                val vis = RectF(max(r.left, 0f), max(r.top, 0f), min(r.right, width.toFloat()), min(r.bottom, height.toFloat()))
                val a = if (vis.width() > 0 && vis.height() > 0) vis.width() * vis.height() else 0f
                if (a > bestArea) { bestArea = a; best = vi to ri }
            }
            val (vi, ri) = best ?: return@launch
            val r = screenRect(vi, ri) ?: return@launch
            val vis = RectF(max(r.left, 0f), max(r.top, 0f), min(r.right, width.toFloat()), min(r.bottom, height.toFloat()))
            val fx = FRect((vis.left - r.left) / r.width(), (vis.top - r.top) / r.height(), (vis.right - r.left) / r.width(), (vis.bottom - r.top) / r.height())
            val v = vpages[vi]
            val src = v.src.inner(fx)
            val enhance = config.enhance
            // exactly screen pixels for the visible region → 1:1 crisp text at any zoom; the previous detail stays on
            // screen until this one is ready (no flicker)
            val bmp = withContext(renderDispatcher) { doc.render(v.page, src, vis.width().roundToInt(), vis.height().roundToInt())?.let { if (enhance) enhanced(it) else it } } ?: return@launch
            if (g != gen) return@launch
            val s = slot[vi] ?: return@launch
            val cr = RectF(s.left + fx.left * s.width(), s.top + fx.top * s.height(), s.left + fx.right * s.width(), s.top + fx.bottom * s.height())
            detail = Triple(vi, cr, bmp); invalidate()
        }
    }

    /** Page-fraction rect (of the physical page) → screen rect, given the virtual page's screen rect. */
    private fun toScreen(v: VirtualPage, pageRect: FRect, r: RectF): RectF? {
        val rel = v.src.relative(pageRect)
        if (rel.right < 0f || rel.left > 1f || rel.bottom < 0f || rel.top > 1f) return null
        return RectF(r.left + rel.left * r.width(), r.top + rel.top * r.height(), r.left + rel.right * r.width(), r.top + rel.bottom * r.height())
    }

    private val squiggle = Path()

    private fun drawOverlays(canvas: Canvas, vi: Int, r: RectF) {
        val v = vpages[vi]
        for (m in marks) {
            if (m.page != v.page) continue
            for (fr in m.rects) {
                val s = toScreen(v, fr, r) ?: continue
                markPaint.pathEffect = null
                when (m.style) {
                    "underline" -> { markPaint.style = Paint.Style.FILL; markPaint.color = m.color; canvas.drawRect(s.left, s.bottom - s.height() * 0.1f, s.right, s.bottom, markPaint) }
                    "strike" -> { markPaint.style = Paint.Style.FILL; markPaint.color = m.color; val cy = s.centerY(); canvas.drawRect(s.left, cy - s.height() * 0.06f, s.right, cy + s.height() * 0.06f, markPaint) }
                    "squiggly" -> {
                        markPaint.style = Paint.Style.STROKE; markPaint.strokeWidth = max(1.5f, s.height() * 0.07f); markPaint.color = m.color
                        squiggle.reset(); val amp = s.height() * 0.08f; val wl = max(6f, s.height() * 0.35f)
                        var x = s.left; squiggle.moveTo(x, s.bottom - amp)
                        while (x < s.right) { x += 2f; squiggle.lineTo(x, s.bottom - amp + amp * sin((x - s.left) / wl * 2 * Math.PI).toFloat()) }
                        canvas.drawPath(squiggle, markPaint)
                    }
                    "search_current" -> { markPaint.style = Paint.Style.FILL; markPaint.color = 0x88FF9800.toInt(); canvas.drawRect(s, markPaint) }
                    "search" -> { markPaint.style = Paint.Style.FILL; markPaint.color = 0x66FFEB3B; canvas.drawRect(s, markPaint) }
                    else -> { markPaint.style = Paint.Style.FILL; markPaint.color = (m.color and 0x00FFFFFF) or 0x66000000; canvas.drawRect(s, markPaint) }
                }
                if (m.active) { markPaint.style = Paint.Style.STROKE; markPaint.strokeWidth = 1.5f; markPaint.color = m.color; markPaint.pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f); canvas.drawRect(s, markPaint); markPaint.pathEffect = null }
            }
        }
        // selection
        val sel = selRange
        if (sel != null && selPage == v.page) listener?.textOf(v.page)?.let { t ->
            markPaint.style = Paint.Style.FILL; markPaint.color = 0x553D8BFD
            PdfTextLogic.lineRects(t, sel).forEach { fr -> toScreen(v, fr, r)?.let { canvas.drawRect(it, markPaint) } }
        }
        // ink
        val all = strokes.filter { it.page == v.page } + (current?.takeIf { currentPage == v.page }?.let { listOf(Stroke(v.page, inkColor, inkWidth, it.toFloatArray())) } ?: emptyList())
        for (st in all) {
            if (st.points.size < 4) continue
            inkPaint.color = st.color; inkPaint.strokeWidth = st.width * zoom * resources.displayMetrics.density * 0.6f
            val p = Path()
            for (i in 0 until st.points.size / 2) {
                val rel = v.src.relative(FRect(st.points[i * 2], st.points[i * 2 + 1], st.points[i * 2], st.points[i * 2 + 1]))
                val x = r.left + rel.left * r.width(); val y = r.top + rel.top * r.height()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            canvas.drawPath(p, inkPaint)
        }
    }

    // ------------------------------------------------------------------ hit testing
    /** (virtual page index, x, y in physical page fractions) under a screen point. */
    fun hit(x: Float, y: Float): Triple<Int, Float, Float>? {
        for ((ri, dx) in visibleRows()) for (vi in spreads[ri]) {
            val r = screenRect(vi, ri, dx) ?: continue
            if (r.contains(x, y)) {
                val v = vpages[vi]
                val fx = v.src.left + (x - r.left) / r.width() * v.src.width
                val fy = v.src.top + (y - r.top) / r.height() * v.src.height
                return Triple(vi, fx, fy)
            }
        }
        return null
    }

    /** Screen rect of a page-fraction rect on physical [page] (first visible virtual page showing it). */
    fun screenRectOf(page: Int, fr: FRect): RectF? {
        for ((ri, dx) in visibleRows()) for (vi in spreads[ri]) {
            val v = vpages[vi]; if (v.page != page) continue
            val r = screenRect(vi, ri, dx) ?: continue
            return toScreen(v, fr, r)
        }
        return null
    }

    // ------------------------------------------------------------------ gestures
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            if (config.lockZoom) return true
            zoomAround(zoom * d.scaleFactor, d.focusX, d.focusY); return true
        }
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean { zooming = true; return true }
        override fun onScaleEnd(detector: ScaleGestureDetector) { zooming = false; listener?.onZoom(zoom); scheduleDetail(); invalidate() }
    })

    private fun zoomAround(z: Float, fx: Float, fy: Float) {
        val nz = PdfLayout.clampZoom(z, false, 1f, 1f, 5f)
        val cx = (scrollX0 + fx) / zoom; val cy = (scrollY0 + fy) / zoom
        zoom = nz
        scrollX0 = (cx * zoom - fx).coerceIn(0f, maxScrollX())
        scrollY0 = (cy * zoom - fy).coerceIn(0f, maxScrollY())
        invalidate()
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); flingAnim?.cancel(); return true }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (selRange != null) { clearSelection(); listener?.onSelection(-1, null); return true }
            hit(e.x, e.y)?.let { (vi, fx, fy) ->
                val v = vpages[vi]
                // marks first (quotes), then links
                marks.lastOrNull { m -> m.page == v.page && !m.style.startsWith("search") && m.rects.any { it.contains(fx, fy) } }?.let { m ->
                    val rr = m.rects.first { it.contains(fx, fy) }
                    val sr = screenRectOf(v.page, rr) ?: RectF()
                    if (listener?.onMarkTapped(m, sr, PointF(e.x, e.y)) == true) return true
                }
                runCatching { doc.links(v.page) }.getOrDefault(emptyList()).firstOrNull { it.rect.contains(fx, fy) }?.let { l -> listener?.onLink(l.page, l.uri); return true }
            }
            return listener?.onTap(e.x, e.y) ?: false
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (config.lockZoom) return false
            val target = if (zoom > 1.2f) 1f else 2.5f
            animateZoom(target, e.x, e.y); return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (inkMode) return
            val (vi, fx, fy) = hit(e.x, e.y) ?: return
            val page = vpages[vi].page
            val t = listener?.textOf(page) ?: run { listener?.onSelection(page, null); return }
            val i = PdfTextLogic.charAt(t, fx, fy)
            if (i < 0) return
            selPage = page; selAnchor = i; selRange = PdfTextLogic.wordAt(t.text, i).takeIf { !it.isEmpty() } ?: (i..i)
            selecting = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (config.vertical) {
                scrollY0 = (scrollY0 + dy).coerceIn(0f, maxScrollY())
                // ReadEra-style horizontal lock: when lockZoom is on, vertical scroll NEVER drifts left/right!
                if (!config.lockZoom) scrollX0 = (scrollX0 + dx).coerceIn(0f, maxScrollX())
                notifyPage()
            } else {
                val maxX = maxScrollX()
                if (!config.lockZoom && zoom > 1.01f && maxX > 0 && slide == 0f && (scrollX0 + dx) in 0f..maxX) scrollX0 += dx
                else slide -= dx
                scrollY0 = (scrollY0 + dy).coerceIn(0f, maxScrollY())
            }
            invalidate(); return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (config.vertical) {
                val fx = if (config.lockZoom) 0 else -vx.toInt()
                val minX = if (config.lockZoom) scrollX0.toInt() else 0
                val maxX = if (config.lockZoom) scrollX0.toInt() else maxScrollX().toInt()
                scroller.fling(scrollX0.toInt(), scrollY0.toInt(), fx, -vy.toInt(), minX, maxX, 0, maxScrollY().toInt())
                postInvalidateOnAnimation(); return true
            }
            if (abs(vx) > abs(vy) && abs(vx) > 600) { settleSlide(if (vx < 0) -1 else 1); return true }
            return false
        }
    })

    private var selecting = false

    /** Horizontal mode: finish a drag by moving to the neighbour spread or springing back. */
    private fun settleSlide(flingDir: Int = 0) {
        if (slide == 0f && flingDir == 0) return
        val movedRight = if (flingDir != 0) flingDir > 0 else slide > 0
        val far = abs(slide) > width * 0.25f || flingDir != 0
        // content moving right shows the page on the left: next for RTL, previous for LTR
        val dir = if (movedRight == config.rtl) 1 else -1
        val n = spreadIndex + dir
        if (far && n in spreads.indices) {
            val end = if (movedRight) width.toFloat() else -width.toFloat()
            animateSlide(slide, end) { spreadIndex = n; slide = 0f; scrollX0 = keptX(); scrollY0 = keptY(); notifyPage() }
        } else animateSlide(slide, 0f) {}
    }

    private fun animateTo(n: Int) {
        if (config.pageAnim == "fade") {
            flingAnim?.cancel()
            flingAnim = ValueAnimator.ofFloat(1f, 0f, 1f).apply {
                duration = 260; var switched = false
                addUpdateListener { a -> fade = a.animatedValue as Float; if (!switched && a.animatedFraction >= 0.5f) { switched = true; spreadIndex = n; scrollX0 = keptX(); scrollY0 = keptY(); notifyPage() }; invalidate() }
                start()
            }
            return
        }
        val forward = n > spreadIndex
        // forward in RTL: content slides right (the next page comes from the left)
        val end = if (forward == config.rtl) width.toFloat() else -width.toFloat()
        animateSlide(0f, end) { spreadIndex = n; slide = 0f; scrollX0 = keptX(); scrollY0 = keptY(); notifyPage() }
    }

    private fun animateSlide(from: Float, to: Float, end: () -> Unit) {
        flingAnim?.cancel()
        flingAnim = ValueAnimator.ofFloat(from, to).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { slide = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { slide = 0f; end(); invalidate() } })
            start()
        }
    }

    private fun smoothScrollY(target: Float) {
        flingAnim?.cancel()
        flingAnim = ValueAnimator.ofFloat(scrollY0, target).apply {
            duration = 240; interpolator = DecelerateInterpolator()
            addUpdateListener { scrollY0 = it.animatedValue as Float; notifyPage(); invalidate() }
            start()
        }
    }

    private fun animateZoom(target: Float, fx: Float, fy: Float) {
        flingAnim?.cancel()
        zooming = true
        flingAnim = ValueAnimator.ofFloat(zoom, target).apply {
            duration = 200
            addUpdateListener { zoomAround(it.animatedValue as Float, fx, fy) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { zooming = false; listener?.onZoom(zoom); scheduleDetail(); invalidate() }
                override fun onAnimationCancel(a: android.animation.Animator) { zooming = false }
            })
            start()
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX0 = scroller.currX.toFloat(); scrollY0 = scroller.currY.toFloat()
            notifyPage(); postInvalidateOnAnimation()
            if (scroller.isFinished) scheduleDetail()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (inkMode && e.pointerCount == 1 && !scaleDetector.isInProgress) return inkTouch(e)
        if (selecting) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { extendSelection(e.x, e.y); return true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { selecting = false; listener?.onSelection(selPage, selRange); return true }
            }
        }
        scaleDetector.onTouchEvent(e)
        val handled = gestures.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (!config.vertical && slide != 0f && flingAnim?.isRunning != true) settleSlide()
            if (config.vertical && scroller.isFinished) scheduleDetail()
        }
        return handled || true
    }

    private fun extendSelection(x: Float, y: Float) {
        val (vi, fx, fy) = hit(x, y) ?: return
        if (vpages[vi].page != selPage) return
        val t = listener?.textOf(selPage) ?: return
        val i = PdfTextLogic.charAt(t, fx, fy, slop = 0.03f)
        if (i < 0) return
        val a = PdfTextLogic.wordAt(t.text, selAnchor); val b = PdfTextLogic.wordAt(t.text, i)
        selRange = min(a.first, b.first)..max(a.last, b.last)
        invalidate()
    }

    private fun inkTouch(e: MotionEvent): Boolean {
        val h = hit(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (h == null) return true; currentPage = vpages[h.first].page; current = mutableListOf(h.second, h.third) }
            MotionEvent.ACTION_MOVE -> { val c = current ?: return true; if (h != null && vpages[h.first].page == currentPage) { c += h.second; c += h.third }; invalidate() }
            MotionEvent.ACTION_UP -> { val c = current; current = null; if (c != null && c.size >= 4) listener?.onStroke(Stroke(currentPage, inkColor, inkWidth, c.toFloatArray())); invalidate() }
            MotionEvent.ACTION_CANCEL -> { current = null; invalidate() }
        }
        return true
    }

    /** Zoom lock (#36) also locks the pan: the next page opens at the same spot. */
    private fun keptX() = if (config.lockZoom) scrollX0.coerceIn(0f, maxScrollX()) else 0f
    private fun keptY() = if (config.lockZoom && !config.vertical) scrollY0.coerceIn(0f, maxScrollY()) else 0f

    private var lastNotified = -1
    private fun notifyPage() { val p = currentPhysicalPage(); if (p != lastNotified) { lastNotified = p; listener?.onPageChanged(p) } }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); scope.cancel() }

}
