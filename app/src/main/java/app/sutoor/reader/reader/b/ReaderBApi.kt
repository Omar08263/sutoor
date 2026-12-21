package app.sutoor.reader.reader.b

import android.graphics.Bitmap
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import app.sutoor.reader.data.Annotation
import kotlinx.coroutines.flow.StateFlow

/** Track-B tools sheet pages. */
enum class BPage { ROOT, READING, PDF, NOTES, ACCESS }

/** What the image viewer shows (#32): a decoded picture, or a table's HTML rendered in a zoomable web view. */
sealed class ViewerItem {
    class Picture(val bitmap: Bitmap, val alt: String?) : ViewerItem()
    class Table(val html: String, val baseUrl: String?) : ViewerItem()
}

/** A page of the PDF "mobile view" / reflow (#43 #45). */
data class ReflowPage(val page: Int, val paragraphs: List<String>, val source: String)

/** Observable Track-B state for the reader chrome (kept apart from the Activity so screenshot tests can fake it). */
class ReaderBState {
    val sheet = mutableStateOf(false)
    val sheetPage = mutableStateOf(BPage.ROOT)
    val footnote = mutableStateOf<String?>(null)               // #25 popup text
    val viewer = mutableStateOf<ViewerItem?>(null)             // #32
    val autoScroll = mutableStateOf(false)                     // #28 running
    val autoScrollPaused = mutableStateOf(false)
    val userFonts = mutableStateOf<List<String>>(emptyList())  // #27 file names
    val exportOpen = mutableStateOf(false)                     // #88 #89
    val quoteCard = mutableStateOf<Annotation?>(null)          // #85
    val cameraText = mutableStateOf<String?>(null)             // #86 recognised text being edited
    val busy = mutableStateOf<String?>(null)                   // progress message (OCR, export, crop analysis)
    // PDF
    val pdfEngine = mutableStateOf(false)                      // the Sutoor PDF engine is showing this book
    val pdfPages = mutableIntStateOf(0)
    val pdfPage = mutableIntStateOf(0)                         // current physical page (0-based)
    val thumbnails = mutableStateOf(false)                     // #37
    val reflow = mutableStateOf(false)                         // #43 #45 mobile view open
    val reflowPages = mutableStateOf<List<ReflowPage>>(emptyList())
    val reflowLoading = mutableStateOf(false)                  // v4.0 prevents infinite spinner on scanned PDFs
    val fontStudio = mutableStateOf(false)                     // v4.0 108+ Fonts Studio modal sheet
    val bionicMode = mutableStateOf(false)                     // v4.0.3 live in-book Bionic Reading toggle
    val inkMode = mutableStateOf(false)                        // #41 pen on
    val inkColor = mutableIntStateOf(0xFF1565C0.toInt())
    val inkWidth = mutableFloatStateOf(3f)
    val inkUnsaved = mutableIntStateOf(0)
    val password = mutableStateOf<PasswordRequest?>(null)      // #38
    val ocrPages = mutableStateOf<Set<Int>>(emptySet())        // pages that have an OCR text layer
    val pdfHasText = mutableStateOf(true)                      // false for scans without a text layer
    val pdfTextHit = mutableStateOf<String?>(null)             // selected PDF text (copy/quote/translate)
}

class PasswordRequest(val fileName: String, val wrong: Boolean, val onResult: (password: String?, remember: Boolean) -> Unit)

/** What the Track-B chrome can ask the reader to do. Implemented by [ReaderB] (and fakes in screenshot tests). */
interface ReaderBActions {
    val b: ReaderBState
    val bSettings: StateFlow<ReaderBSettings>
    fun updateB(f: (ReaderBSettings) -> ReaderBSettings)
    // reading (#25-#32)
    fun makeStyleDefault()
    fun resetBookStyle()
    fun toggleAutoScroll()
    fun setAutoScrollSpeed(level: Int)
    fun pickUserFont()
    fun useUserFont(name: String)
    fun removeUserFont(name: String)
    fun followFootnote()
    // notes (#85-#89)
    fun export(format: NotesExport.Format)
    fun shareQuoteCard(bitmap: Bitmap)
    fun cameraQuote()
    fun saveCameraQuote(text: String, note: String?)
    // PDF (#34-#45)
    fun pdfAnalyseCrop()
    fun pdfResetCrop()
    fun pdfGoTo(page: Int)
    suspend fun pdfThumbnail(page: Int, widthPx: Int): Bitmap?
    fun pdfOcr(pages: IntRange)
    fun openReflow()
    fun setInkMode(on: Boolean)
    fun undoInk()
    fun saveInkToFile()
    fun copyPdfSelection(action: String)
    fun setInkPen(color: Int, width: Float)
    fun styleOf(a: Annotation): String
    fun setStyle(a: Annotation, style: String)
    // accessibility (#123-#127)
    fun accessibilityPreset(on: Boolean)
    fun warmLevel(): Float
    // v4.0 Fonts Studio (108+ fonts) & PDF Read-Aloud TTS (default no-ops keep screenshot-test fakes compatible)
    fun openFontStudio() { b.fontStudio.value = true }
    fun speakPdfPage(onState: (active: Boolean, playing: Boolean) -> Unit = { _, _ -> }) {}
    fun stopPdfTts() {}
    fun togglePdfTts() {}
    fun openPdfSelectionInAi(text: String) {}
}

/** Implemented by the reader activity to expose Track B to the overlay without touching [app.sutoor.reader.reader.ReaderHost]. */
interface ReaderBHost {
    val readerB: ReaderBActions
}
