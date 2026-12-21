package app.sutoor.reader.convert

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File

/**
 * Sutoor v4.0 — Offline Web Article Clipper (replaces Pocket / Omnivore).
 * Extracts any shared http(s) URL from Android ACTION_SEND text, cleans navigation/ads/scripts with Jsoup,
 * builds a clean RTL/LTR EPUB 3 file locally via [EpubWriter], and returns the saved file ready for Library import.
 */
object WebArticleClipper {
    private val urlRegex = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** Pure JVM-testable URL extractor from shared text. */
    fun extractUrl(sharedText: String?): String? =
        sharedText?.let { urlRegex.find(it)?.value?.trimEnd('.', ',', ')', ']', ';', '،') }

    /** Pure JVM-testable HTML article cleaner → (title, language, cleanXhtmlBody). */
    fun parseHtml(html: String, fallbackUrl: String): Triple<String, String, String> {
        val doc = Jsoup.parse(html, fallbackUrl)
        doc.select("script,style,noscript,iframe,nav,header,footer,aside,form,button,.ads,.ad,[role=navigation],[role=banner]").remove()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() }
            ?: doc.title().ifBlank { fallbackUrl.substringAfter("://").substringBefore('/') }
        val main = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
        val blocks = main?.select("h1,h2,h3,p,blockquote,li")?.mapNotNull { el ->
            val txt = el.text().trim()
            if (txt.length < 18 && el.tagName() == "p") null
            else {
                val tag = when (el.tagName().lowercase()) {
                    "h1", "h2" -> "h2"
                    "h3" -> "h3"
                    "blockquote" -> "blockquote"
                    else -> "p"
                }
                "<$tag>${escapeXml(txt)}</$tag>"
            }
        }.orEmpty()
        val bodyHtml = if (blocks.isNotEmpty()) {
            "<p><em>${escapeXml(fallbackUrl)}</em></p>\n" + blocks.joinToString("\n")
        } else {
            "<p>${escapeXml(main?.text()?.take(30_000).orEmpty().ifBlank { fallbackUrl })}</p>"
        }
        val arabicChars = bodyHtml.count { it in '\u0600'..'\u06FF' }
        val lang = if (arabicChars > 24) "ar" else "en"
        return Triple(title.take(120), lang, bodyHtml)
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Fetches [url], converts it into an offline EPUB inside `filesDir/clipped/`, and returns the File. */
    suspend fun clipToEpub(ctx: Context, url: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Sutoor/4.0")
                .timeout(18_000)
                .followRedirects(true)
            val html = conn.execute().body()
            val (title, lang, bodyHtml) = parseHtml(html, url)
            val safeName = title.replace(Regex("""[^\p{L}\p{N}_ -]"""), "_").trim().take(52).ifBlank { "article" }
            val dir = File(ctx.filesDir, "clipped").apply { mkdirs() }
            val out = File(dir, "${safeName}_${System.currentTimeMillis() % 100000}.epub")
            EpubWriter.write(
                BookContent(
                    title = title,
                    author = url.substringAfter("://").substringBefore('/'),
                    language = lang,
                    chapters = listOf(Chapter(title, bodyHtml)),
                ),
                out,
            )
            out
        }
    }
}
