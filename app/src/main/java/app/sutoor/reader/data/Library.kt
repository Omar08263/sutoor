package app.sutoor.reader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Finds books on the device (ReadEra-style auto detection) and imports single files. */
class Library(private val context: Context, private val repo: Repo, private val prefs: Prefs) {

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning
    /** First-run scan progress (ReadEra: "Folders scanned: %d"). */
    val foldersScanned = MutableStateFlow(0)
    val filesFound = MutableStateFlow(0)
    private var excluded: Set<String> = emptySet()
    private var settings = AppSettings()

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    suspend fun scan() = withContext(Dispatchers.IO) {
        if (_scanning.value) return@withContext
        _scanning.value = true
        foldersScanned.value = 0; filesFound.value = 0
        excluded = prefs.excluded(); settings = prefs.app.value
        try {
            val present = mutableSetOf<String>()
            if (hasAllFilesAccess() && settings.scanScope != "folders") {
                val root = Environment.getExternalStorageDirectory()
                val start = if (settings.scanScope == "downloads") Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else root
                walk(start, 0) { f -> addFile(f)?.let { present += it; filesFound.value++ } }
            }
            for (tree in prefs.folders()) {
                val doc = runCatching { DocumentFile.fromTreeUri(context, Uri.parse(tree)) }.getOrNull() ?: continue
                if (doc.name != null && doc.name in excluded) continue
                walkDoc(doc, doc.name ?: "", 0) { d, folder -> addDoc(d, folder)?.let { present += it; filesFound.value++ } }
            }
            // single imported files (open-with / picker) stay present while readable
            repo.books.value.filter { it.uri.startsWith("content://") && it.key !in present }.forEach { b ->
                if (runCatching { context.contentResolver.openInputStream(Uri.parse(b.uri))?.close(); true }.getOrDefault(false)) present += b.key
            }
            repo.markMissing(present)
        } finally {
            repo.refresh(); _scanning.value = false
        }
    }

    private fun walk(dir: File, depth: Int, onFile: (File) -> Unit) {
        if (depth > 12) return
        if (isExcluded(dir.absolutePath, excluded)) return
        val list = dir.listFiles() ?: return
        foldersScanned.value++
        for (f in list) {
            if (f.name.startsWith(".") && !settings.hiddenFiles) continue
            if (f.isDirectory) {
                if (depth == 0 && f.name == "Android") continue
                walk(f, depth + 1, onFile)
            } else if (accept(f.name, f.absolutePath) && f.length() > 0 && !isExcluded(f.absolutePath, excluded)) onFile(f)
        }
    }

    /** TXT discovery setting (ReadEra): enabled / only in Downloads / disabled. Media/code files are opened explicitly via import(). */
    private fun accept(name: String, path: String): Boolean {
        val fmt = BookFormat.of(name) ?: return false
        if (fmt == BookFormat.IMG || fmt == BookFormat.JSON || fmt == BookFormat.XML || fmt == BookFormat.YAML || fmt == BookFormat.CODE) return false
        if (fmt == BookFormat.TXT) return when (settings.txtDiscovery) {
            "disabled" -> false
            "downloads" -> path.contains("/Download", ignoreCase = true)
            else -> true
        }
        return true
    }

    private fun walkDoc(dir: DocumentFile, path: String, depth: Int, onFile: (DocumentFile, String) -> Unit) {
        if (depth > 12) return
        for (d in dir.listFiles()) {
            val n = d.name ?: continue
            if (n.startsWith(".") && !settings.hiddenFiles) continue
            if (d.isDirectory) { if ("$path/$n" !in excluded) { foldersScanned.value++; walkDoc(d, "$path/$n", depth + 1, onFile) } }
            else if (accept(n, "$path/$n") && d.length() > 0) onFile(d, path)
        }
    }

    private fun addFile(f: File): String? = runCatching {
        val fmt = BookFormat.of(f.name) ?: return null
        val key = keyOf(f.length()) { pos, len -> FileInputStream(f).use { s -> s.channel.position(pos); readN(s, len) } }
        val id = repo.upsert(key, Uri.fromFile(f).toString(), f.name, fmt, f.length(), f.parentFile?.name)
        repo.setModified(id, f.lastModified())
        key
    }.getOrNull()

    private fun addDoc(d: DocumentFile, folder: String): String? = runCatching {
        val name = d.name ?: return null
        val fmt = BookFormat.of(name) ?: return null
        val key = keyOfUri(d.uri, d.length())
        val id = repo.upsert(key, d.uri.toString(), name, fmt, d.length(), folder.substringAfterLast('/').ifBlank { null })
        repo.setModified(id, d.lastModified())
        key
    }.getOrNull()

    /** Import a single file the user opened with Sutoor or picked. Returns the book id. */
    suspend fun import(uri: Uri): Long? = withContext(Dispatchers.IO) {
        runCatching {
            if (uri.scheme == "content") runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            var name = uri.lastPathSegment?.substringAfterLast('/') ?: "book"
            var size = -1L
            if (uri.scheme == "content") context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
            } else if (uri.scheme == "file") size = File(uri.path!!).length()
            val fmt = BookFormat.of(name) ?: guessFromMime(context.contentResolver.getType(uri))?.also { name += "." + it.name.lowercase() } ?: return@runCatching null
            if (size < 0) size = context.contentResolver.openInputStream(uri)?.use { it.skip(Long.MAX_VALUE) } ?: 0
            val key = keyOfUri(uri, size)
            val id = repo.upsert(key, uri.toString(), name, fmt, size, null)
            repo.refresh(); id
        }.getOrNull()
    }

    private fun guessFromMime(m: String?): BookFormat? = when (m) {
        "application/epub+zip" -> BookFormat.EPUB; "application/pdf" -> BookFormat.PDF; "text/plain" -> BookFormat.TXT
        "text/markdown" -> BookFormat.MD; "text/html" -> BookFormat.HTML; "application/x-fictionbook+xml" -> BookFormat.FB2
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> BookFormat.DOCX
        "application/vnd.oasis.opendocument.text" -> BookFormat.ODT; "application/vnd.comicbook+zip", "application/x-cbz" -> BookFormat.CBZ
        // [track-a] #47-#52
        "application/x-mobipocket-ebook" -> BookFormat.MOBI; "application/vnd.amazon.ebook" -> BookFormat.AZW3
        "application/rtf", "text/rtf" -> BookFormat.RTF; "application/msword" -> BookFormat.DOC
        "application/vnd.ms-htmlhelp", "application/x-chm" -> BookFormat.CHM
        "application/vnd.comicbook-rar", "application/x-cbr" -> BookFormat.CBR; "application/x-cb7" -> BookFormat.CB7
        "image/vnd.djvu" -> BookFormat.DJVU
        else -> null
    }

    private fun keyOfUri(uri: Uri, size: Long): String = keyOf(size) { pos, len ->
        if (uri.scheme == "file") FileInputStream(File(uri.path!!)).use { s -> s.channel.position(pos); readN(s, len) }
        else context.contentResolver.openFileDescriptor(uri, "r")!!.use { pfd -> FileInputStream(pfd.fileDescriptor).use { s -> s.channel.position(pos); readN(s, len) } }
    }

    // ------------------------------------------------------------------ file actions (ReadEra p.xml: Move · Copy · Rename · Delete)

    /** A content:// uri other apps can read (FileProvider for file:// books). */
    fun shareUri(b: Book): Uri {
        val u = Uri.parse(b.uri)
        return if (u.scheme == "file") androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", File(u.path!!)) else u
    }

    fun mimeOf(b: Book): String = when (b.format) {
        BookFormat.EPUB -> "application/epub+zip"; BookFormat.PDF -> "application/pdf"; BookFormat.TXT -> "text/plain"
        BookFormat.MD -> "text/markdown"; BookFormat.HTML -> "text/html"; BookFormat.FB2 -> "application/x-fictionbook+xml"
        BookFormat.DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        BookFormat.ODT -> "application/vnd.oasis.opendocument.text"; BookFormat.CBZ -> "application/vnd.comicbook+zip"
        BookFormat.MOBI, BookFormat.AZW3 -> "application/x-mobipocket-ebook"; BookFormat.DJVU -> "image/vnd.djvu"
        BookFormat.RTF -> "application/rtf"; BookFormat.DOC -> "application/msword"
        BookFormat.CHM -> "application/vnd.ms-htmlhelp"; BookFormat.CBR -> "application/vnd.comicbook-rar"; BookFormat.CB7 -> "application/x-cb7" // [track-a]
        else -> "application/octet-stream"
    }

    suspend fun rename(b: Book, newName: String): Boolean = withContext(Dispatchers.IO) {
        val name = newName.trim().let { if (BookFormat.of(it) == null) it + "." + b.fileName.substringAfterLast('.', "") else it }
        runCatching {
            val u = Uri.parse(b.uri)
            if (u.scheme == "file") {
                val f = File(u.path!!); val t = File(f.parentFile, name)
                if (!f.renameTo(t)) return@runCatching false
                repo.relocate(b.id, Uri.fromFile(t).toString(), t.name, t.parentFile?.name)
            } else {
                val nu = android.provider.DocumentsContract.renameDocument(context.contentResolver, u, name) ?: return@runCatching false
                repo.relocate(b.id, nu.toString(), name, b.folder)
            }
            true
        }.getOrDefault(false)
    }

    /** Deletes the file itself (and the card). */
    suspend fun deleteFile(b: Book): Boolean = withContext(Dispatchers.IO) {
        val ok = runCatching {
            val u = Uri.parse(b.uri)
            if (u.scheme == "file") File(u.path!!).delete() else android.provider.DocumentsContract.deleteDocument(context.contentResolver, u)
        }.getOrDefault(false)
        repo.remove(b.id); ok
    }

    /** Copy or move a book into a folder the user picked (SAF tree). Move re-links the card (progress kept). */
    suspend fun copyTo(b: Book, tree: Uri, move: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = DocumentFile.fromTreeUri(context, tree) ?: return@runCatching false
            val target = dir.createFile(mimeOf(b), b.fileName) ?: return@runCatching false
            context.contentResolver.openInputStream(Uri.parse(b.uri))!!.use { i -> context.contentResolver.openOutputStream(target.uri)!!.use { o -> i.copyTo(o) } }
            if (move) {
                val u = Uri.parse(b.uri)
                runCatching { if (u.scheme == "file") File(u.path!!).delete() else android.provider.DocumentsContract.deleteDocument(context.contentResolver, u) }
                repo.relocate(b.id, target.uri.toString(), target.name ?: b.fileName, dir.name)
            }
            true
        }.getOrDefault(false)
    }

    /** Exclude the folder of a book from scanning and move its books to Trash (ReadEra "Exclude"). */
    fun excludeFolderOf(b: Book) {
        val folder = LibraryModel.folderOf(b)
        prefs.addExcluded(folder)
        repo.trash(repo.books.value.filter { LibraryModel.folderOf(it).startsWith(folder) }.map { it.id })
    }

    companion object {
        private const val CHUNK = 64 * 1024

        fun isExcluded(path: String, excluded: Set<String>): Boolean = excluded.any { e -> e.startsWith("/") && (path == e || path.startsWith("$e/")) }

        /** Content key = size + SHA-1(first 64 KiB + last 64 KiB). Survives moves/renames. */
        fun keyOf(size: Long, read: (Long, Int) -> ByteArray): String {
            val md = MessageDigest.getInstance("SHA-1")
            md.update(read(0, CHUNK))
            if (size > CHUNK * 2) md.update(read(size - CHUNK, CHUNK))
            return size.toString(16) + "-" + md.digest().joinToString("") { "%02x".format(it) }.take(24)
        }

        fun readN(s: java.io.InputStream, n: Int): ByteArray {
            val buf = ByteArray(n); var off = 0
            while (off < n) { val r = s.read(buf, off, n - off); if (r < 0) break; off += r }
            return if (off == n) buf else buf.copyOf(off)
        }
    }
}
