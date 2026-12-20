package app.sutoor.reader.data

import android.database.sqlite.SQLiteDatabase

/**
 * v1.1 database migration (v4): `books.title_user` marks a title the user typed, and existing rows whose title/author
 * came from junk PDF metadata (Omar recording 2026-12-14: «a8» / «9ofe») are recomputed from the file name with
 * [BookTitles]. Idempotent (guarded ALTER), so it can be renumbered.
 */
object DbTitles {
    const val VERSION = 4

    fun migrate(db: SQLiteDatabase) {
        val cols = db.rawQuery("PRAGMA table_info(books)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
        if ("title_user" !in cols) db.execSQL("ALTER TABLE books ADD COLUMN title_user INTEGER NOT NULL DEFAULT 0")
        val fixes = ArrayList<Triple<Long, String?, Boolean>>() // id, new title (null = keep), drop author
        db.rawQuery("SELECT id, file_name, title, author FROM books WHERE title_user=0", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0); val file = c.getString(1) ?: continue
                val title = c.getString(2); val author = if (c.isNull(3)) null else c.getString(3)
                val newTitle = if (BookTitles.meaningfulTitle(title)) null else BookTitles.fromFileName(file).takeIf { it != title }
                val dropAuthor = author != null && !BookTitles.meaningfulAuthor(author)
                if (newTitle != null || dropAuthor) fixes += Triple(id, newTitle, dropAuthor)
            }
        }
        if (fixes.isNotEmpty()) {
            db.beginTransaction()
            try {
                for ((id, t, drop) in fixes) {
                    if (t != null) db.execSQL("UPDATE books SET title=? WHERE id=?", arrayOf<Any>(t, id))
                    if (drop) db.execSQL("UPDATE books SET author=NULL WHERE id=?", arrayOf<Any>(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }
}
