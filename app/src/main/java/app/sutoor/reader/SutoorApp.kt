package app.sutoor.reader

import app.sutoor.reader.integration.Gates
import app.sutoor.reader.integration.Integration
import app.sutoor.reader.modes.ModeController
import app.sutoor.reader.remote.Flags
import app.sutoor.reader.remote.Remote

import app.sutoor.reader.formats.Archives
import app.sutoor.reader.formats.BookSource
import app.sutoor.reader.formats.FormatRouter
import app.sutoor.reader.library.TrackA
import app.sutoor.reader.sync.Backup
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.sutoor.reader.convert.Converters
import app.sutoor.reader.convert.EpubWriter
import app.sutoor.reader.convert.SourceFormat
import app.sutoor.reader.data.Book
import app.sutoor.reader.data.BookFormat
import app.sutoor.reader.data.Library
import app.sutoor.reader.data.Prefs
import app.sutoor.reader.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.adapter.pdfium.document.PdfiumDocumentFactory
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

class SutoorApp : Application() {
    lateinit var prefs: Prefs; private set
    lateinit var repo: Repo; private set
    lateinit var library: Library; private set
    /** Lazy: Readium/PDFium natives load only when a book is opened (keeps JVM/Robolectric tests light). */
    val opener: BookOpener by lazy { BookOpener(this) }
    /** App-wide scope for work that must outlive a screen (library scans). */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    fun rescan() = scope.launch { lastScanAt = android.os.SystemClock.elapsedRealtime(); library.scan() }
    /** v1.1: when the last storage scan started (elapsedRealtime); MainActivity.onResume throttles auto-rescans with it. */
    @Volatile var lastScanAt = 0L

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        runCatching { Backup.applyPending(this) }.onFailure { CrashGuard.record(this, "backup_restore", it) } // [track-a] #115 staged restore, before anything opens the DB
        prefs = Prefs(this)
        repo = Repo(this) // v1.1: no library load here; TrackA.init loads it once, after its hooks are installed
        library = Library(this, repo, prefs)
        runCatching { TrackA.init(this, repo) }.onFailure { CrashGuard.record(this, "track_a_init", it); runCatching { repo.refresh() } } // [track-a] library/sync/privacy hooks
        runCatching { ModeController.init(this) }.onFailure { CrashGuard.record(this, "mode_init", it) } // [track-e] restores active modes + their theme
        runCatching { Integration.wire(this) }.onFailure { CrashGuard.record(this, "integration_wire", it) } // [integrator] cross-track seams (integration/Integration.kt)
    }
}

val Context.app: SutoorApp get() = applicationContext as SutoorApp

/** Opens any supported book as a Readium [Publication], converting text formats to EPUB first. */
class BookOpener(private val context: Context) {
    private val http = DefaultHttpClient()
    private val assets = AssetRetriever(context.contentResolver, http)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, assetRetriever = assets, httpClient = http, pdfFactory = PdfiumDocumentFactory(context)),
    )

    class OpenError(msg: String) : Exception(msg)

    suspend fun open(book: Book): Publication = withContext(Dispatchers.IO) {
        if (book.format !in BookFormat.readable) throw OpenError("unsupported")
        val fmt = book.format.name.lowercase()
        Remote.count(context, "open_$fmt") // [integrator] Track F anonymous counters (opt-in, inert without backend)
        try { openInner(book) } catch (e: Exception) {
            if (e !is kotlinx.coroutines.CancellationException) Remote.reportCrash(context, fmt) // [integrator] #180 (opt-in)
            throw e
        }
    }

    private suspend fun openInner(book: Book): Publication {
        val url: AbsoluteUrl = when (book.format) {
            BookFormat.EPUB, BookFormat.PDF, BookFormat.CBZ -> if (book.uri.startsWith("sutoor-")) extracted(book).toUrl(isDirectory = false) else Uri.parse(book.uri).let { u ->
                if (u.scheme == "file") File(u.path!!).toUrl(isDirectory = false) else u.toAbsoluteUrl() ?: throw OpenError("bad uri")
            }
            else -> converted(book).toUrl(isDirectory = false)
        }
        val asset = assets.retrieve(url).getOrElse { throw OpenError(it.message) }
        val pub = opener.open(asset, allowUserInteraction = false).getOrElse { throw OpenError(it.message) }
        return pub
    }

    /** Converted EPUB cache: filesDir/converted/<content key>.epub, rebuilt when converter version changes. */
    // [track-a] all conversions go through FormatRouter (MOBI/AZW3/RTF/DOC/CHM/FB3 + the original text formats);
    // CBR/CB7 are repacked to a stored CBZ so Readium's comic reader opens them.
    private fun converted(book: Book): File {
        val comic = FormatRouter.kind(book.format) == FormatRouter.Kind.COMIC || book.format == BookFormat.CB7
        val out = File(context.filesDir, "converted/${book.key}-v$CONVERTER_VERSION." + if (comic) "cbz" else "epub")
        if (out.exists() && out.length() > 0) return out
        // [integrator] Track F kill switch for the 1.0 converters (MOBI/AZW3/RTF/DOC/CHM/FB3/CB7); the classic formats always open
        if (book.format in NEW_CONVERTERS && !Gates.on(Flags.CONVERTERS))
            throw OpenError(context.getString(R.string.g_feature_paused))
        val bytes = readBytes(book)
        out.parentFile?.mkdirs()
        try {
            if (comic) {
                val tmp = File(out.path + ".part")
                tmp.writeBytes(Archives.comicToCbz(bytes)); tmp.renameTo(out)
            } else {
                EpubWriter.write(FormatRouter.convert(book.format, bytes, book.fileName), out)
            }
        } catch (e: FormatRouter.Unsupported) { throw OpenError(e.reason) }
        catch (e: Archives.ArchiveException) { throw OpenError(e.reason) }
        return out
    }

    /** [track-a] A native book inside an archive / an image folder, materialised once in the cache. */
    private fun extracted(book: Book): File {
        val ext = book.format.name.lowercase()
        val out = File(context.cacheDir, "virtual/${book.key}.$ext")
        if (out.exists() && out.length() > 0) return out
        out.parentFile?.mkdirs()
        val tmp = File(out.path + ".part"); tmp.writeBytes(readBytes(book)); tmp.renameTo(out)
        return out
    }

    /** [track-a] Reads a book's bytes: content/file uris, image folders and books inside archives (#53/#54). */
    private fun readBytes(book: Book): ByteArray =
        BookSource.read(context, book.uri) ?: throw OpenError("cannot read")

    suspend fun saveCover(pub: Publication, bookId: Long): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = pub.cover() ?: return@runCatching null
            val scale = 600f / maxOf(bmp.width, bmp.height)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val f = File(context.filesDir, "covers/$bookId.jpg"); f.parentFile?.mkdirs()
            f.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            f.absolutePath
        }.getOrNull()
    }

    companion object {
        const val CONVERTER_VERSION = 3
        val NEW_CONVERTERS = setOf(BookFormat.MOBI, BookFormat.AZW3, BookFormat.RTF, BookFormat.DOC, BookFormat.CHM, BookFormat.FB3, BookFormat.CB7)
    } // [track-a] v2: FormatRouter; [integrator] v3: FB2/DOCX noterefs (#25)
}
