package app.sutoor.reader.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class BookFormat(val label: String, val color: Long) {
    EPUB("EPUB", 0xFF2E7D6B), PDF("PDF", 0xFFC0392B), CBZ("CBZ", 0xFF8E44AD), TXT("TXT", 0xFF607D8B),
    MD("MD", 0xFF455A64), HTML("HTML", 0xFFE67E22), FB2("FB2", 0xFF2980B9), DOCX("DOCX", 0xFF1F5FBF),
    ODT("ODT", 0xFF16A085), MOBI("MOBI", 0xFFB7950B), AZW3("AZW3", 0xFFB9770E), DJVU("DJVU", 0xFF6D4C41),
    RTF("RTF", 0xFF5D6D7E), DOC("DOC", 0xFF1A4F9C), CHM("CHM", 0xFF7B7D7D), CBR("CBR", 0xFF7D3C98),
    // [track-a] FB3 (#52) and CB7 (#51)
    FB3("FB3", 0xFF1F78B4), CB7("CB7", 0xFF6C3483),
    // [v2.0] Universal Formats: Office, Spreadsheets, Presentations, Data, LaTeX, Subtitles, Code, Images
    PPTX("PPTX", 0xFFD35400), XLSX("XLSX", 0xFF1E8449), CSV("CSV", 0xFF27AE60), ODS("ODS", 0xFF148F77),
    ODP("ODP", 0xFFCA6F1E), JSON("JSON", 0xFF2E86C1), XML("XML", 0xFF7D6608), YAML("YAML", 0xFF884EA0),
    TEX("TEX", 0xFF1B4F72), ORG("ORG", 0xFF117A65), SRT("SRT", 0xFF5B2C6F), MHTML("MHTML", 0xFFAF601A),
    CODE("CODE", 0xFF34495E), IMG("IMG", 0xFF9B59B6), ANY("FILE", 0xFF546E7A);

    companion object {
        fun of(name: String): BookFormat? {
            val n = name.lowercase()
            if (n.endsWith(".fb2.zip") || n.endsWith(".fbz")) return FB2
            return when (n.substringAfterLast('.', "")) {
                "epub" -> EPUB; "pdf" -> PDF; "cbz" -> CBZ; "txt", "text", "log", "rst", "adoc", "asciidoc", "nfo", "readme", "wiki" -> TXT
                "md", "markdown", "mdx" -> MD; "html", "htm", "xhtml", "xht" -> HTML; "fb2" -> FB2; "docx" -> DOCX; "odt" -> ODT
                "mobi", "prc" -> MOBI; "azw3", "azw", "kf8", "kfx" -> AZW3; "djvu", "djv" -> DJVU; "rtf" -> RTF; "doc" -> DOC
                "chm" -> CHM; "cbr" -> CBR; "cb7" -> CB7; "fb3" -> FB3 // [track-a]
                "pptx", "ppsx" -> PPTX; "xlsx", "xlsm" -> XLSX; "csv", "tsv" -> CSV; "ods" -> ODS; "odp" -> ODP
                "json", "jsonl", "geojson", "har" -> JSON; "xml", "opml", "svg", "rss", "atom", "plist", "xsl", "xsd" -> XML
                "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "env" -> YAML
                "tex", "latex", "ltx", "bib", "ris", "enw" -> TEX; "org" -> ORG; "srt", "vtt", "sub", "ass", "ssa", "lrc" -> SRT
                "mht", "mhtml", "eml", "ics", "vcf" -> MHTML
                "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "cc", "h", "hpp", "cs", "rs", "go",
                "sh", "bash", "zsh", "ps1", "bat", "sql", "css", "scss", "less", "php", "rb", "swift", "dart", "r",
                "lua", "pl", "scala", "groovy", "gradle", "vue", "svelte", "graphql", "proto", "diff", "patch", "pgn", "gcode" -> CODE
                "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "avif", "tif", "tiff" -> IMG
                else -> null
            }
        }
        /** Formats readable in this build (60+ extensions + universal fallback ANY). */
        val readable = setOf(EPUB, PDF, CBZ, TXT, MD, HTML, FB2, DOCX, ODT,
            MOBI, AZW3, RTF, DOC, CHM, CBR, CB7, FB3,
            PPTX, XLSX, CSV, ODS, ODP, JSON, XML, YAML, TEX, ORG, SRT, MHTML, CODE, IMG, ANY)
    }
}

data class Book(
    val id: Long,
    val key: String,
    val uri: String,
    val fileName: String,
    val title: String,
    val author: String?,
    val format: BookFormat,
    val size: Long,
    val folder: String?,
    val addedAt: Long,
    val lastReadAt: Long,
    val progression: Double,
    val locator: String?,
    val favorite: Boolean,
    val toRead: Boolean,
    val haveRead: Boolean,
    val coverPath: String?,
    val missing: Boolean,
    // v0.3 (ReadEra parity): series, annotation, language, genre, trash, review, file path/time
    val series: String? = null,
    val seriesNo: Int = 0,
    val annotation: String? = null,
    val language: String? = null,
    val genre: String? = null,
    val deletedAt: Long = 0,
    val rating: Int = 0,
    val review: String? = null,
    val modifiedAt: Long = 0,
) {
    val inTrash: Boolean get() = deletedAt > 0
    /** Absolute path for file:// books, or the decoded document path for SAF uris (best effort). */
    val path: String get() = LibraryModel.pathOf(uri)
}

enum class AnnKind { BOOKMARK, HIGHLIGHT, NOTE }

data class Annotation(
    val id: Long, val bookId: Long, val kind: AnnKind, val locator: String, val text: String?,
    val note: String?, val color: Int, val createdAt: Long, val chapter: String?, val progression: Double,
)

data class Collection(val id: Long, val name: String, val count: Int)

/** A word looked up through the Dictionary button (Dictionary section). */
data class DictWord(val id: Long, val word: String, val context: String?, val bookId: Long, val createdAt: Long)

class Db(context: Context) : SQLiteOpenHelper(context, "sutoor.db", null, DbTitles.VERSION) { // [track-a] v3, v1.1 titles v4

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE books(id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT UNIQUE NOT NULL, uri TEXT NOT NULL,
            file_name TEXT NOT NULL, title TEXT NOT NULL, author TEXT, format TEXT NOT NULL, size INTEGER NOT NULL,
            folder TEXT, added_at INTEGER NOT NULL, last_read_at INTEGER NOT NULL DEFAULT 0, progression REAL NOT NULL DEFAULT 0,
            locator TEXT, favorite INTEGER NOT NULL DEFAULT 0, to_read INTEGER NOT NULL DEFAULT 0, have_read INTEGER NOT NULL DEFAULT 0,
            cover TEXT, missing INTEGER NOT NULL DEFAULT 0, meta_done INTEGER NOT NULL DEFAULT 0)""",
        )
        db.execSQL(
            """CREATE TABLE annotations(id INTEGER PRIMARY KEY AUTOINCREMENT, book_id INTEGER NOT NULL, kind TEXT NOT NULL,
            locator TEXT NOT NULL, text TEXT, note TEXT, color INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL,
            chapter TEXT, progression REAL NOT NULL DEFAULT 0)""",
        )
        db.execSQL("CREATE TABLE collections(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE)")
        db.execSQL("CREATE TABLE book_collections(book_id INTEGER NOT NULL, collection_id INTEGER NOT NULL, PRIMARY KEY(book_id, collection_id))")
        db.execSQL("CREATE INDEX ann_book ON annotations(book_id)")
        onUpgrade(db, 1, DbTitles.VERSION)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            listOf("series TEXT", "series_no INTEGER NOT NULL DEFAULT 0", "annotation TEXT", "language TEXT", "genre TEXT",
                "deleted_at INTEGER NOT NULL DEFAULT 0", "rating INTEGER NOT NULL DEFAULT 0", "review TEXT",
                "modified_at INTEGER NOT NULL DEFAULT 0", "meta2_done INTEGER NOT NULL DEFAULT 0").forEach { db.execSQL("ALTER TABLE books ADD COLUMN $it") }
            db.execSQL("CREATE TABLE IF NOT EXISTS dict_words(id INTEGER PRIMARY KEY AUTOINCREMENT, word TEXT NOT NULL, context TEXT, book_id INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)")
        }
        if (oldVersion < 3) DbTrackA.migrate(db) // [track-a] v3
        if (oldVersion < 4) DbTitles.migrate(db) // v1.1: title_user + junk-metadata cleanup
    }
}

/** Single source of truth for the library. All calls are cheap enough for Dispatchers.IO. */
class Repo(context: Context) {
    private val db = Db(context).writableDatabase
    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books
    private val _collections = MutableStateFlow<List<Collection>>(emptyList())
    val collections: StateFlow<List<Collection>> = _collections
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes

    // v1.1 (Omar recording 2026-12-14): no load in init. The library was read twice at startup (here and again in
    // TrackA.init once the profile/private-shelf hooks were installed); TrackA.init now does the only load.

    /** [track-a] shared handle for library/sync/privacy stores (same connection, no second helper). */
    val sql: SQLiteDatabase get() = db
    /** [track-a] bump [changes] after a write made through [sql]. */
    fun touch() { _changes.value = System.nanoTime() }

    fun refresh() {
        _books.value = db.rawQuery("SELECT * FROM books ORDER BY title COLLATE NOCASE", null).use { c -> c.list { book() } }
            .let { l -> RepoHooks.overlay?.invoke(l) ?: l } // [track-a] #15 profiles
        _collections.value = db.rawQuery(
            "SELECT c.id, c.name, (SELECT COUNT(*) FROM book_collections bc WHERE bc.collection_id=c.id) FROM collections c ORDER BY c.name", null,
        ).use { c -> c.list { Collection(getLong(0), getString(1), getInt(2)) } }
        _changes.value = System.nanoTime()
    }

    fun book(id: Long): Book? = db.rawQuery("SELECT * FROM books WHERE id=?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.book() else null }
    fun bookByKey(key: String): Book? = db.rawQuery("SELECT * FROM books WHERE key=?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.book() else null }

    /** Insert or re-link a file. Same content key = same book, even if moved/renamed (keeps progress & notes). */
    fun upsert(key: String, uri: String, fileName: String, format: BookFormat, size: Long, folder: String?): Long {
        val existing = bookByKey(key)
        if (existing != null) {
            if (existing.uri != uri || existing.missing) {
                db.update("books", ContentValues().apply { put("uri", uri); put("file_name", fileName); put("folder", folder); put("missing", 0) }, "id=?", arrayOf(existing.id.toString()))
            }
            return existing.id
        }
        val title = BookTitles.fromFileName(fileName)
        return db.insert("books", null, ContentValues().apply {
            put("key", key); put("uri", uri); put("file_name", fileName); put("title", title); put("format", format.name)
            put("size", size); put("folder", folder); put("added_at", System.currentTimeMillis())
        })
    }

    fun markMissing(presentKeys: Set<String>) {
        val all = _books.value
        db.beginTransaction()
        try {
            all.forEach { b -> val m = if (b.key in presentKeys) 0 else 1; if ((if (b.missing) 1 else 0) != m) db.execSQL("UPDATE books SET missing=? WHERE id=?", arrayOf<Any>(m, b.id)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** First-open metadata. The embedded title/author are used only when meaningful ([BookTitles]); a title or author the
     *  user typed (title_user = 1) is never replaced. */
    fun updateMeta(id: Long, title: String?, author: String?, cover: String?) {
        val cur = db.rawQuery("SELECT file_name, title_user FROM books WHERE id=?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.getString(0) to (c.getInt(1) == 1) else null }
        val cv = ContentValues().apply {
            if (cur != null && !cur.second) {
                put("title", BookTitles.pickTitle(title, cur.first))
                BookTitles.pickAuthor(author)?.let { put("author", it) }
            }
            cover?.let { put("cover", it) }; put("meta_done", 1)
        }
        db.update("books", cv, "id=?", arrayOf(id.toString())); refresh()
    }

    fun metaDone(id: Long): Boolean = db.rawQuery("SELECT meta_done FROM books WHERE id=?", arrayOf(id.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }

    fun saveProgress(id: Long, locator: String, progression: Double) {
        if (RepoHooks.saveProgress?.invoke(id, locator, progression) == true) return // [track-a] #15
        db.update("books", ContentValues().apply { put("locator", locator); put("progression", progression); put("last_read_at", System.currentTimeMillis()) }, "id=?", arrayOf(id.toString()))
    }

    fun setFlag(id: Long, column: String, value: Boolean) {
        require(column in setOf("favorite", "to_read", "have_read"))
        if (RepoHooks.setFlag?.invoke(id, column, value) == true) { refresh(); return } // [track-a] #15
        db.update("books", ContentValues().apply { put(column, if (value) 1 else 0) }, "id=?", arrayOf(id.toString())); refresh()
    }

    fun rename(id: Long, title: String, author: String?) {
        db.update("books", ContentValues().apply { put("title", title.trim().ifBlank { book(id)?.fileName?.let(BookTitles::fromFileName) ?: title }); put("author", author); put("title_user", 1) }, "id=?", arrayOf(id.toString())); refresh()
    }

    /** Hard delete of the card (and its notes); used by Empty Trash / Delete. */
    fun remove(id: Long) {
        db.delete("books", "id=?", arrayOf(id.toString())); db.delete("book_collections", "book_id=?", arrayOf(id.toString()))
        db.delete("annotations", "book_id=?", arrayOf(id.toString())); refresh()
    }

    // Trash (soft delete, ReadEra "Move to Trash" / "Restore")
    fun trash(ids: Iterable<Long>) { ids.forEach { db.execSQL("UPDATE books SET deleted_at=? WHERE id=?", arrayOf<Any>(System.currentTimeMillis(), it)) }; refresh() }
    fun restore(ids: Iterable<Long>) { ids.forEach { db.execSQL("UPDATE books SET deleted_at=0 WHERE id=?", arrayOf<Any>(it)) }; refresh() }
    fun emptyTrash(): List<Book> { val t = _books.value.filter { it.inTrash }; t.forEach { remove(it.id) }; return t }

    /** Remove from "Reading now" without losing the reading position. */
    fun clearRecent(ids: Iterable<Long>) { ids.forEach { db.execSQL("UPDATE books SET last_read_at=0 WHERE id=?", arrayOf<Any>(it)) }; refresh() }

    fun updateDetails(id: Long, title: String, author: String?, series: String?, seriesNo: Int, annotation: String?, language: String?) {
        db.update("books", ContentValues().apply {
            put("title", title.trim().ifBlank { book(id)?.fileName?.let(BookTitles::fromFileName) ?: title }); put("author", author); put("series", series); put("series_no", seriesNo); put("annotation", annotation); put("language", language)
            put("title_user", 1) // the user's own title wins over embedded metadata from now on
        }, "id=?", arrayOf(id.toString())); refresh()
    }

    fun setReview(id: Long, rating: Int, review: String?) {
        db.update("books", ContentValues().apply { put("rating", rating); put("review", review) }, "id=?", arrayOf(id.toString())); refresh()
    }

    fun relocate(id: Long, uri: String, fileName: String, folder: String?) {
        db.update("books", ContentValues().apply { put("uri", uri); put("file_name", fileName); put("folder", folder); put("missing", 0) }, "id=?", arrayOf(id.toString())); refresh()
    }

    fun setModified(id: Long, time: Long) { db.execSQL("UPDATE books SET modified_at=? WHERE id=? AND modified_at!=?", arrayOf<Any>(time, id, time)) }

    fun meta2Done(id: Long): Boolean = db.rawQuery("SELECT meta2_done FROM books WHERE id=?", arrayOf(id.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }

    /** Extra metadata from the publication; only fills fields the user has not set. */
    fun updateMeta2(id: Long, series: String?, seriesNo: Int, annotation: String?, language: String?, genre: String?) {
        val b = book(id) ?: return
        db.update("books", ContentValues().apply {
            if (b.series.isNullOrBlank() && !series.isNullOrBlank()) { put("series", series); put("series_no", seriesNo) }
            if (b.annotation.isNullOrBlank() && !annotation.isNullOrBlank()) put("annotation", annotation)
            if (b.language.isNullOrBlank() && !language.isNullOrBlank()) put("language", language)
            if (b.genre.isNullOrBlank() && !genre.isNullOrBlank()) put("genre", genre)
            put("meta2_done", 1)
        }, "id=?", arrayOf(id.toString())); refresh()
    }

    // Dictionary section
    fun addWord(word: String, context: String?, bookId: Long) {
        val w = word.trim().take(120); if (w.isEmpty()) return
        db.delete("dict_words", "word=?", arrayOf(w))
        db.insert("dict_words", null, ContentValues().apply { put("word", w); put("context", context?.take(400)); put("book_id", bookId); put("created_at", System.currentTimeMillis()) })
        _changes.value = System.nanoTime()
    }
    fun words(): List<DictWord> = db.rawQuery("SELECT id, word, context, book_id, created_at FROM dict_words ORDER BY created_at DESC", null).use { c -> c.list { DictWord(getLong(0), getString(1), getStringOrNull(2), getLong(3), getLong(4)) } }
    fun deleteWord(id: Long) { db.delete("dict_words", "id=?", arrayOf(id.toString())); _changes.value = System.nanoTime() }

    fun renameCollection(id: Long, name: String) { db.update("collections", ContentValues().apply { put("name", name.trim()) }, "id=?", arrayOf(id.toString())); refresh() }
    fun cleanCollection(id: Long) { db.delete("book_collections", "collection_id=?", arrayOf(id.toString())); refresh() }
    fun bookCollections(): Map<Long, Set<Long>> = db.rawQuery("SELECT book_id, collection_id FROM book_collections", null).use { c ->
        val m = HashMap<Long, MutableSet<Long>>(); while (c.moveToNext()) m.getOrPut(c.getLong(0)) { HashSet() } += c.getLong(1); m
    }

    // Collections
    fun createCollection(name: String): Long { val r = db.insertWithOnConflict("collections", null, ContentValues().apply { put("name", name.trim()) }, SQLiteDatabase.CONFLICT_IGNORE); refresh(); return r }
    fun deleteCollection(id: Long) { db.delete("collections", "id=?", arrayOf(id.toString())); db.delete("book_collections", "collection_id=?", arrayOf(id.toString())); refresh() }
    fun collectionsOf(bookId: Long): Set<Long> = db.rawQuery("SELECT collection_id FROM book_collections WHERE book_id=?", arrayOf(bookId.toString())).use { c -> c.list { getLong(0) }.toSet() }
    fun booksIn(collectionId: Long): Set<Long> = db.rawQuery("SELECT book_id FROM book_collections WHERE collection_id=?", arrayOf(collectionId.toString())).use { c -> c.list { getLong(0) }.toSet() }
    fun setInCollection(bookId: Long, collectionId: Long, inside: Boolean) {
        if (inside) db.execSQL("INSERT OR IGNORE INTO book_collections(book_id, collection_id) VALUES(?,?)", arrayOf(bookId, collectionId))
        else db.delete("book_collections", "book_id=? AND collection_id=?", arrayOf(bookId.toString(), collectionId.toString()))
        refresh()
    }

    // Annotations
    fun annotations(bookId: Long): List<Annotation> =
        db.rawQuery("SELECT * FROM annotations WHERE book_id=? AND profile_id=? ORDER BY progression, created_at", arrayOf(bookId.toString(), RepoHooks.annotationProfile().toString())).use { c -> c.list { ann() } } // [track-a] #15

    fun allAnnotations(): List<Annotation> = db.rawQuery("SELECT * FROM annotations WHERE profile_id=? ORDER BY created_at DESC", arrayOf(RepoHooks.annotationProfile().toString())).use { c -> c.list { ann() } } // [track-a] #15

    fun addAnnotation(bookId: Long, kind: AnnKind, locator: String, text: String?, note: String?, color: Int, chapter: String?, progression: Double): Long {
        val id = db.insert("annotations", null, ContentValues().apply {
            put("book_id", bookId); put("kind", kind.name); put("locator", locator); put("text", text); put("note", note)
            put("color", color); put("created_at", System.currentTimeMillis()); put("chapter", chapter); put("progression", progression)
            put("profile_id", RepoHooks.annotationProfile()) // [track-a] #15
        })
        _changes.value = System.nanoTime(); return id
    }

    fun updateAnnotation(id: Long, note: String?, color: Int?) {
        db.update("annotations", ContentValues().apply { put("note", note); color?.let { put("color", it) }; if (!note.isNullOrBlank()) put("kind", AnnKind.NOTE.name) }, "id=? AND kind!='BOOKMARK'", arrayOf(id.toString()))
        _changes.value = System.nanoTime()
    }

    fun deleteAnnotation(id: Long) { db.delete("annotations", "id=?", arrayOf(id.toString())); _changes.value = System.nanoTime() }

    /** Bookmark names are kept in the note column ("Bookmark %d" when empty). */
    fun renameBookmark(id: Long, name: String?) { db.update("annotations", ContentValues().apply { put("note", name) }, "id=? AND kind='BOOKMARK'", arrayOf(id.toString())); _changes.value = System.nanoTime() }

    fun setAnnotationColor(id: Long, color: Int) { db.update("annotations", ContentValues().apply { put("color", color) }, "id=?", arrayOf(id.toString())); _changes.value = System.nanoTime() }

    /** Delete all bookmarks (kinds = BOOKMARK) or all quotes (HIGHLIGHT + NOTE) of a book. */
    fun deleteAll(bookId: Long, bookmarks: Boolean) {
        if (bookmarks) db.delete("annotations", "book_id=? AND kind='BOOKMARK'", arrayOf(bookId.toString()))
        else db.delete("annotations", "book_id=? AND kind!='BOOKMARK'", arrayOf(bookId.toString()))
        _changes.value = System.nanoTime()
    }

    private fun Cursor.book() = Book(
        id = getLong(col("id")), key = getString(col("key")), uri = getString(col("uri")), fileName = getString(col("file_name")),
        title = BookTitles.display(getStringOrNull(col("title")), getString(col("file_name"))), author = getStringOrNull(col("author"))?.takeIf { it.isNotBlank() }, format = runCatching { BookFormat.valueOf(getString(col("format"))) }.getOrDefault(BookFormat.TXT),
        size = getLong(col("size")), folder = getStringOrNull(col("folder")), addedAt = getLong(col("added_at")), lastReadAt = getLong(col("last_read_at")),
        progression = getDouble(col("progression")), locator = getStringOrNull(col("locator")), favorite = getInt(col("favorite")) == 1,
        toRead = getInt(col("to_read")) == 1, haveRead = getInt(col("have_read")) == 1, coverPath = getStringOrNull(col("cover")), missing = getInt(col("missing")) == 1,
        series = getStringOrNull(col("series")), seriesNo = getInt(col("series_no")), annotation = getStringOrNull(col("annotation")),
        language = getStringOrNull(col("language")), genre = getStringOrNull(col("genre")), deletedAt = getLong(col("deleted_at")),
        rating = getInt(col("rating")), review = getStringOrNull(col("review")), modifiedAt = getLong(col("modified_at")),
    )

    private fun Cursor.ann() = Annotation(
        id = getLong(col("id")), bookId = getLong(col("book_id")), kind = runCatching { AnnKind.valueOf(getString(col("kind"))) }.getOrDefault(AnnKind.HIGHLIGHT), locator = getString(col("locator")),
        text = getStringOrNull(col("text")), note = getStringOrNull(col("note")), color = getInt(col("color")), createdAt = getLong(col("created_at")),
        chapter = getStringOrNull(col("chapter")), progression = getDouble(col("progression")),
    )

    private fun Cursor.col(n: String) = getColumnIndexOrThrow(n)
    private fun Cursor.getStringOrNull(i: Int) = if (isNull(i)) null else getString(i)
    private inline fun <T> Cursor.list(f: Cursor.() -> T): List<T> { val r = ArrayList<T>(count); while (moveToNext()) r += f(); return r }
}
