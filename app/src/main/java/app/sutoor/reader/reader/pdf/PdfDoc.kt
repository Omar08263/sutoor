package app.sutoor.reader.reader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.shockwave.pdfium.PdfDocument
import com.shockwave.pdfium.PdfPasswordException
import com.shockwave.pdfium.PdfiumCore
import java.io.File
import java.io.IOException

/**
 * Sutoor's own PDF document over PDFium (the same native engine Readium's adapter bundles): page sizes, region rendering
 * for crop/split/zoom, outline and links. All PDFium calls are serialised on [lock] (PDFium is not thread-safe).
 */
class PdfDoc private constructor(
    private val core: PdfiumCore,
    private val doc: PdfDocument,
    private val fd: ParcelFileDescriptor,
    val pageCount: Int,
    val password: String?,
) {
    private val lock = Any()
    private val opened = HashSet<Int>()
    private val sizes = java.util.concurrent.ConcurrentHashMap<Int, Pair<Float, Float>>()
    @Volatile private var defaultSize: Pair<Float, Float>? = null

    class PasswordNeeded(val wrong: Boolean) : IOException("password")

    /** Page size in PDF points (width, height). */
    fun size(page: Int): Pair<Float, Float> = sizes[page] ?: synchronized(lock) {
        sizes.getOrPut(page) {
            ensure(page)
            (core.getPageWidthPoint(doc, page).toFloat().coerceAtLeast(1f) to core.getPageHeightPoint(doc, page).toFloat().coerceAtLeast(1f)).also {
                if (page == 0 && defaultSize == null) defaultSize = it
            }
        }
    }

    /**
     * Non-blocking O(1) page size for layout of large PDFs (400+ pages): returns the cached real size if already
     * measured, otherwise falls back instantly to page 0's aspect ratio without opening hundreds of PDFium pages on
     * the main UI thread.
     */
    fun fastSize(page: Int): Pair<Float, Float> = sizes[page] ?: defaultSize ?: size(0)

    fun hasMeasuredSize(page: Int): Boolean = sizes.containsKey(page)

    fun aspect(page: Int): Float { val (w, h) = size(page); return w / h }
    fun fastAspect(page: Int): Float { val (w, h) = fastSize(page); return w / h }

    private fun ensure(page: Int) { if (opened.add(page)) core.openPage(doc, page) }

    /**
     * Renders region [src] (page fractions) of [page] into a bitmap of [outW]×[outH] pixels, white paper underneath.
     * Uses RGB_565 by default (50% less RAM, 2× larger page cache, 2× faster GPU upload on Android tablets);
     * falls back to ARGB_8888 when [preferRgb565] is false (e.g. scan enhancement).
     */
    fun render(page: Int, src: FRect, outW: Int, outH: Int, annotations: Boolean = true, preferRgb565: Boolean = true): Bitmap? {
        if (!PdfRenderMath.fits(outW, outH)) return null // ≤ 12 MP (≈48 MB): a 3 GB tablet OOMs well before the old 40 MP cap
        val cfg = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bmp = try {
            Bitmap.createBitmap(outW, outH, cfg)
        } catch (_: OutOfMemoryError) {
            return null
        }
        bmp.eraseColor(Color.WHITE)
        val fullW = (outW / src.width).toInt().coerceAtLeast(1)
        val fullH = (outH / src.height).toInt().coerceAtLeast(1)
        val x = -(src.left * fullW).toInt(); val y = -(src.top * fullH).toInt()
        synchronized(lock) {
            ensure(page)
            if (!sizes.containsKey(page)) {
                val sz = core.getPageWidthPoint(doc, page).toFloat().coerceAtLeast(1f) to core.getPageHeightPoint(doc, page).toFloat().coerceAtLeast(1f)
                sizes[page] = sz
                if (page == 0 && defaultSize == null) defaultSize = sz
            }
            try { core.renderPageBitmap(doc, bmp, page, x, y, fullW, fullH, annotations) } catch (_: Throwable) { bmp.recycle(); return null }
        }
        return bmp
    }

    /** Whole page at a given pixel width (thumbnails, crop analysis, OCR). */
    fun renderPage(page: Int, widthPx: Int): Bitmap? {
        val a = aspect(page)
        return render(page, FRect.FULL, widthPx, (widthPx / a).toInt().coerceAtLeast(1))
    }

    data class OutlineItem(val title: String, val page: Int, val depth: Int)

    fun outline(): List<OutlineItem> = synchronized(lock) {
        val out = ArrayList<OutlineItem>()
        fun walk(l: List<PdfDocument.Bookmark>, d: Int) { l.forEach { b -> out += OutlineItem(b.title.orEmpty(), b.pageIdx.toInt(), d); if (b.hasChildren()) walk(b.children, d + 1) } }
        runCatching { walk(core.getTableOfContents(doc), 0) }
        out
    }

    data class PageLink(val rect: FRect, val page: Int?, val uri: String?)

    /** Links of a page in page fractions (top-left origin). */
    fun links(page: Int): List<PageLink> = synchronized(lock) {
        ensure(page)
        val (wPt, hPt) = size(page)
        runCatching {
            core.getPageLinks(doc, page).map { l ->
                // PDFium bounds are in page points with a bottom-left origin; map through PDFium's own device mapping.
                val dev: RectF = core.mapRectToDevice(doc, page, 0, 0, 10000, (10000 * hPt / wPt).toInt(), 0, l.bounds)
                val h = 10000 * hPt / wPt
                PageLink(FRect(minOf(dev.left, dev.right) / 10000f, minOf(dev.top, dev.bottom) / h, maxOf(dev.left, dev.right) / 10000f, maxOf(dev.top, dev.bottom) / h), l.destPageIdx, l.uri)
            }
        }.getOrDefault(emptyList())
    }

    fun meta(): Pair<String?, String?> = synchronized(lock) { runCatching { core.getDocumentMeta(doc).let { it.title to it.author } }.getOrDefault(null to null) }

    fun close() = synchronized(lock) { runCatching { core.closeDocument(doc) }; runCatching { fd.close() } }

    companion object {
        /** Opens [uri] (file:// or content://). Throws [PasswordNeeded] for protected files without the right password. */
        fun open(context: Context, uri: Uri, password: String? = null): PdfDoc {
            val fd = openFd(context, uri) ?: throw IOException("cannot open")
            val core = PdfiumCore(context.applicationContext)
            val doc = try { core.newDocument(fd, password) } catch (e: PdfPasswordException) { runCatching { fd.close() }; throw PasswordNeeded(password != null) }
            return PdfDoc(core, doc, fd, core.getPageCount(doc), password)
        }

        fun openFd(context: Context, uri: Uri): ParcelFileDescriptor? = runCatching {
            if (uri.scheme == "file" || uri.scheme == null) ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
            else context.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()

        /** Pixels of a bitmap as ARGB for [ScanImage]. */
        fun pixels(b: Bitmap): IntArray { val a = IntArray(b.width * b.height); b.getPixels(a, 0, b.width, 0, 0, b.width, b.height); return a }

        fun fromPixels(px: IntArray, w: Int, h: Int): Bitmap = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
    }
}
