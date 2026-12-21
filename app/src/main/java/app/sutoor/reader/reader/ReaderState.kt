package app.sutoor.reader.reader

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import app.sutoor.reader.data.Annotation
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.ReaderSettings
import kotlinx.coroutines.flow.StateFlow
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator

/** Observable reader state for the Compose chrome (kept apart from the Activity so screenshot tests can fake it). */
class ReaderUiState {
    val ready = mutableStateOf(false)
    val title = mutableStateOf("")
    val author = mutableStateOf("")
    val book = mutableStateOf<Book?>(null)
    val chapter = mutableStateOf("")
    val controls = mutableStateOf(false)
    val progression = mutableStateOf(0.0)
    val position = mutableIntStateOf(0)
    val totalPositions = mutableIntStateOf(0)
    /** href of every position (Readium positions list) → chapter "page x/y" and slider ticks. */
    val positionHrefs = mutableStateOf<List<String>>(emptyList())
    val ticks = mutableStateOf<List<Float>>(emptyList())
    val locator = mutableStateOf<Locator?>(null)
    val toc = mutableStateOf<List<Pair<Int, Link>>>(emptyList())
    val annotations = mutableStateOf<List<Annotation>>(emptyList())
    val bookmarked = mutableStateOf(false)
    val editing = mutableStateOf<Annotation?>(null)   // note editor
    val quote = mutableStateOf<Annotation?>(null)     // tapped quote → quote actions
    val isPdf = mutableStateOf(false)
    val isFixed = mutableStateOf(false)               // PDF / comics (fixed layout)
    val searchResults = mutableStateOf<List<Locator>>(emptyList())
    val searching = mutableStateOf(false)
    val searchIndex = mutableIntStateOf(-1)
    val canBack = mutableStateOf(false)
    val canForward = mutableStateOf(false)
    val backPage = mutableIntStateOf(0)
    val forwardPage = mutableIntStateOf(0)
    val ttsActive = mutableStateOf(false)
    val ttsPlaying = mutableStateOf(false)
    val ttsAvailable = mutableStateOf(true)
    val ttsEndAt = mutableLongStateOf(0L)
    /** First-run coach marks: -1 none, 0 centre tap, 1 Day-Night corner, 2 Bookmark corner. */
    val hintStep = mutableIntStateOf(-1)
    /** Panels requested from outside the overlay (e.g. "All quotes" from the quote menu): 0 contents, 1 bookmarks, 2 quotes. */
    val openNavTab = mutableIntStateOf(-1)
    /** v4.0 Novel Reading Screen Lock: hides side chrome & ignores accidental taps/swipes while keeping clean page turning. */
    val screenLocked = mutableStateOf(false)
}

/** What the reader chrome can ask the reader to do. Implemented by ReaderActivity (and fakes in tests). */
interface ReaderHost {
    val ui: ReaderUiState
    val settings: StateFlow<ReaderSettings>
    fun updateSettings(f: (ReaderSettings) -> ReaderSettings)
    fun close()
    fun setControls(show: Boolean)
    // navigation
    fun go(link: Link)
    fun go(locator: Locator)
    fun goToProgression(p: Double)
    fun goToPosition(n: Int)
    fun historyBack()
    fun historyForward()
    fun pinHistory()
    // bookmarks, quotes, notes
    fun toggleBookmark()
    fun addBookmark()
    fun toggleDayNight()
    fun saveNote(a: Annotation, note: String?, color: Int?)
    fun deleteAnnotation(a: Annotation)
    fun renameBookmark(a: Annotation, name: String?)
    fun deleteAll(bookmarks: Boolean)
    fun setQuoteColor(a: Annotation, color: Int)
    fun exportNotes()
    // text
    fun copyText(t: String)
    fun shareText(t: String)
    fun translate(t: String)
    fun dictionary(t: String)
    fun webSearch(t: String)
    // search
    fun search(query: String)
    fun searchStep(delta: Int)
    fun clearSearch()
    // screen
    fun setOrientation(o: String)
    // tts
    fun ttsStart()
    fun ttsToggle()
    fun ttsStop()
    fun ttsPrev()
    fun ttsNext()
    fun ttsTimer(minutes: Int)
    // book & app
    fun openGeneralSettings()
    fun openAboutDocument()
    fun shareFile()
    fun moveToTrash()
    fun setFlag(column: String, value: Boolean)
    fun setReview(rating: Int, text: String?)
    fun hintsDone()
    /** [track-d] Opens a Track D sheet in the reader: "ai", "listen", "stats". */
    fun trackD(action: String) {}
    /** v4.0 Toggles distraction-free reading screen lock (default no-op for test fakes). */
    fun toggleScreenLock() { ui.screenLocked.value = !ui.screenLocked.value }
}
