package app.sutoor.reader.formats

import app.sutoor.reader.convert.BookContent
import app.sutoor.reader.convert.Chapter
import app.sutoor.reader.convert.Text
import app.sutoor.reader.data.BookFormat
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.ZipInputStream

/**
 * Sutoor v2.0 Universal File Format Engine — converts Office (PPTX, XLSX, ODS, ODP), Tables (CSV/TSV),
 * Structured & Technical docs (JSON, XML, OPML, YAML, LaTeX, Org, RST, AsciiDoc), Subtitles (SRT/VTT),
 * Web archives (MHTML), Source Code (20+ languages), and standalone Images into clean EPUB chapters so
 * highlights, TTS, Bionic reading, RSVP, themes, and full-text search work identically on every file on earth.
 */
object UniversalFormats {

    fun convert(format: BookFormat, bytes: ByteArray, fileName: String, title: String): BookContent = when (format) {
        BookFormat.PPTX -> pptx(bytes, title)
        BookFormat.XLSX -> xlsx(bytes, title)
        BookFormat.ODS, BookFormat.ODP -> openDocXml(bytes, title)
        BookFormat.CSV -> csv(Text.decode(bytes), title, fileName.lowercase().endsWith(".tsv"))
        BookFormat.JSON -> structuredCode(Text.decode(bytes), title, "JSON")
        BookFormat.XML -> xmlOrOpml(Text.decode(bytes), title, fileName)
        BookFormat.YAML -> structuredCode(Text.decode(bytes), title, "YAML")
        BookFormat.TEX -> latex(Text.decode(bytes), title)
        BookFormat.ORG -> orgMode(Text.decode(bytes), title)
        BookFormat.SRT -> subtitles(Text.decode(bytes), title)
        BookFormat.MHTML -> mhtml(Text.decode(bytes), title)
        BookFormat.CODE -> structuredCode(Text.decode(bytes), title, fileName.substringAfterLast('.', "code").uppercase())
        BookFormat.IMG -> imageDoc(bytes, fileName, title)
        else -> fallbackText(Text.decode(bytes), title)
    }

    private fun readZipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out[e.name] = z.readBytes()
                z.closeEntry()
            }
        }
        return out
    }

    private fun pptx(bytes: ByteArray, title: String): BookContent {
        val entries = readZipEntries(bytes)
        val slideRx = Regex("""^ppt/slides/slide(\d+)\.xml$""")
        val slides = entries.entries
            .mapNotNull { (k, v) -> slideRx.matchEntire(k)?.groupValues?.get(1)?.toIntOrNull()?.let { it to v } }
            .sortedBy { it.first }
        if (slides.isEmpty()) return fallbackText(Text.decode(bytes), title)
        val pRx = Regex("""<a:p\b[^>]*>(.*?)</a:p>""", RegexOption.DOT_MATCHES_ALL)
        val tRx = Regex("""<a:t[^>]*>(.*?)</a:t>""", RegexOption.DOT_MATCHES_ALL)
        val chapters = slides.map { (idx, data) ->
            val xml = data.toString(Charsets.UTF_8)
            val paras = pRx.findAll(xml).map { pm ->
                tRx.findAll(pm.groupValues[1]).joinToString("") { decodeXml(it.groupValues[1]) }.trim()
            }.filter { it.isNotEmpty() }.toList()
            val heading = paras.firstOrNull()?.take(80) ?: "Slide $idx"
            val body = buildString {
                append("<h2>").append(Text.esc("Slide $idx — $heading")).append("</h2>\n")
                paras.forEach { append("<p>").append(Text.esc(it)).append("</p>\n") }
            }
            Chapter("Slide $idx", body)
        }
        return BookContent(title, null, Text.guessLanguage(chapters.joinToString(" ") { it.bodyHtml }), chapters)
    }

    private fun xlsx(bytes: ByteArray, title: String): BookContent {
        val entries = readZipEntries(bytes)
        val shared = ArrayList<String>()
        entries["xl/sharedStrings.xml"]?.toString(Charsets.UTF_8)?.let { xml ->
            val siRx = Regex("""<si\b[^>]*>(.*?)</si>""", RegexOption.DOT_MATCHES_ALL)
            val tRx = Regex("""<t[^>]*>(.*?)</t>""", RegexOption.DOT_MATCHES_ALL)
            siRx.findAll(xml).forEach { m ->
                shared += tRx.findAll(m.groupValues[1]).joinToString("") { decodeXml(it.groupValues[1]) }
            }
        }
        val sheetRx = Regex("""^xl/worksheets/sheet(\d+)\.xml$""")
        val sheets = entries.entries
            .mapNotNull { (k, v) -> sheetRx.matchEntire(k)?.groupValues?.get(1)?.toIntOrNull()?.let { it to v } }
            .sortedBy { it.first }
        if (sheets.isEmpty()) return fallbackText(Text.decode(bytes), title)
        val rowRx = Regex("""<row\b[^>]*>(.*?)</row>""", RegexOption.DOT_MATCHES_ALL)
        val cellRx = Regex("""<c\b([^>]*)>(.*?)</c>""", RegexOption.DOT_MATCHES_ALL)
        val valRx = Regex("""<v>(.*?)</v>""", RegexOption.DOT_MATCHES_ALL)
        val isRx = Regex("""<t[^>]*>(.*?)</t>""", RegexOption.DOT_MATCHES_ALL)
        val chapters = sheets.map { (idx, data) ->
            val xml = data.toString(Charsets.UTF_8)
            val sb = StringBuilder("<h2>Sheet $idx</h2>\n<table style='width:100%;border-collapse:collapse;font-size:0.9em;'>\n")
            var rowCount = 0
            for (rm in rowRx.findAll(xml)) {
                if (rowCount++ > 2000) break
                val cells = cellRx.findAll(rm.groupValues[1]).map { cm ->
                    val attrs = cm.groupValues[1]
                    val inner = cm.groupValues[2]
                    val raw = valRx.find(inner)?.groupValues?.get(1)
                    when {
                        attrs.contains("t=\"s\"") -> raw?.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty()
                        attrs.contains("t=\"inlineStr\"") -> isRx.findAll(inner).joinToString("") { decodeXml(it.groupValues[1]) }
                        else -> decodeXml(raw.orEmpty())
                    }
                }.toList()
                if (cells.all { it.isBlank() }) continue
                val tag = if (rowCount == 1) "th" else "td"
                sb.append("<tr>")
                cells.forEach { sb.append("<$tag style='border:1px solid #8884;padding:4px 6px;'>").append(Text.esc(it)).append("</$tag>") }
                sb.append("</tr>\n")
            }
            sb.append("</table>")
            Chapter("Sheet $idx", sb.toString())
        }
        return BookContent(title, null, Text.guessLanguage(chapters.first().bodyHtml), chapters)
    }

    private fun openDocXml(bytes: ByteArray, title: String): BookContent {
        val entries = readZipEntries(bytes)
        val xml = entries["content.xml"]?.toString(Charsets.UTF_8) ?: return fallbackText(Text.decode(bytes), title)
        val pRx = Regex("""<text:[ph]\b[^>]*>(.*?)</text:[ph]>""", RegexOption.DOT_MATCHES_ALL)
        val tagRx = Regex("""<[^>]+>""")
        val paras = pRx.findAll(xml).map { decodeXml(tagRx.replace(it.groupValues[1], "")).trim() }.filter { it.isNotEmpty() }.toList()
        return BookContent(title, null, Text.guessLanguage(paras.joinToString(" ")), listOf(Chapter(title, Text.paragraphsToHtml(paras))))
    }

    private fun csv(raw: String, title: String, tab: Boolean): BookContent {
        val delim = if (tab) '\t' else ','
        val lines = raw.replace("\r\n", "\n").split('\n').filter { it.isNotBlank() }.take(3000)
        val sb = StringBuilder("<h2>").append(Text.esc(title)).append("</h2>\n<table style='width:100%;border-collapse:collapse;font-size:0.9em;'>\n")
        lines.forEachIndexed { idx, line ->
            val cols = splitCsvLine(line, delim)
            val tag = if (idx == 0) "th" else "td"
            sb.append("<tr>")
            cols.forEach { sb.append("<$tag style='border:1px solid #8884;padding:4px 6px;'>").append(Text.esc(it)).append("</$tag>") }
            sb.append("</tr>\n")
        }
        sb.append("</table>")
        return BookContent(title, null, Text.guessLanguage(raw), listOf(Chapter(title, sb.toString())))
    }

    private fun splitCsvLine(line: String, delim: Char): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder(); var inQ = false; var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQ && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                ch == '"' -> inQ = !inQ
                ch == delim && !inQ -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(ch)
            }
            i++
        }
        out += cur.toString().trim()
        return out
    }

    private fun latex(raw: String, title: String): BookContent {
        var s = raw.replace("\r\n", "\n")
        val bodyStart = s.indexOf("\\begin{document}")
        if (bodyStart >= 0) s = s.substring(bodyStart + 16).substringBefore("\\end{document}")
        s = s.replace(Regex("""(?m)^%.*$"""), "")
            .replace(Regex("""\\(?:chapter|section|subsection)\*?\{([^}]*)\}""")) { "\n\n## ${it.groupValues[1]}\n\n" }
            .replace(Regex("""\\(?:textbf|emph|textit)\{([^}]*)\}""")) { it.groupValues[1] }
            .replace(Regex("""\\[a-zA-Z]+\*?(\[[^\]]*\])?"""), " ")
            .replace("{", "").replace("}", "")
        val paras = s.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val html = buildString {
            paras.forEach { p ->
                if (p.startsWith("## ")) append("<h2>").append(Text.esc(p.removePrefix("## "))).append("</h2>\n")
                else append("<p>").append(Text.esc(p)).append("</p>\n")
            }
        }
        return BookContent(title, null, Text.guessLanguage(s), listOf(Chapter(title, html.ifBlank { "<p>—</p>" })))
    }

    private fun orgMode(raw: String, title: String): BookContent {
        val sb = StringBuilder()
        raw.replace("\r\n", "\n").split('\n').forEach { line ->
            val t = line.trim()
            when {
                t.startsWith("* ") -> sb.append("<h2>").append(Text.esc(t.removePrefix("* "))).append("</h2>\n")
                t.startsWith("** ") -> sb.append("<h3>").append(Text.esc(t.removePrefix("** "))).append("</h3>\n")
                t.startsWith("#+") -> Unit
                t.isNotEmpty() -> sb.append("<p>").append(Text.esc(t)).append("</p>\n")
            }
        }
        return BookContent(title, null, Text.guessLanguage(raw), listOf(Chapter(title, sb.toString().ifBlank { "<p>—</p>" })))
    }

    private fun subtitles(raw: String, title: String): BookContent {
        val blocks = raw.replace("\r\n", "\n").removePrefix("WEBVTT").split(Regex("\n\\s*\n"))
        val sb = StringBuilder("<h2>").append(Text.esc(title)).append("</h2>\n")
        for (b in blocks) {
            val lines = b.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val tsIdx = lines.indexOfFirst { it.contains("-->") }
            val textLines = if (tsIdx >= 0) lines.drop(tsIdx + 1) else lines
            val ts = if (tsIdx >= 0) lines[tsIdx].substringBefore("-->").trim().substringBefore(',') else null
            val spoken = textLines.joinToString(" ").replace(Regex("<[^>]+>"), "").trim()
            if (spoken.isNotEmpty()) {
                sb.append("<p>")
                if (ts != null) sb.append("<small style='opacity:0.6'>[").append(Text.esc(ts)).append("]</small> ")
                sb.append(Text.esc(spoken)).append("</p>\n")
            }
        }
        return BookContent(title, null, Text.guessLanguage(raw), listOf(Chapter(title, sb.toString())))
    }

    private fun mhtml(raw: String, title: String): BookContent {
        val htmlPart = Regex("""(?is)<html\b.*?</html>""").find(raw)?.value
        val cleaned = if (htmlPart != null) {
            htmlPart.replace("=\r\n", "").replace("=\n", "")
                .replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), "")
                .replace(Regex("""<[^>]+>"""), "\n")
        } else raw
        val paras = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return BookContent(title, null, Text.guessLanguage(cleaned), listOf(Chapter(title, Text.paragraphsToHtml(paras))))
    }

    private fun xmlOrOpml(raw: String, title: String, fileName: String): BookContent {
        if (fileName.lowercase().endsWith(".opml")) {
            val rx = Regex("""text="([^"]+)"""")
            val items = rx.findAll(raw).map { decodeXml(it.groupValues[1]) }.toList()
            if (items.isNotEmpty()) {
                return BookContent(title, null, Text.guessLanguage(items.joinToString(" ")), listOf(Chapter(title, Text.paragraphsToHtml(items))))
            }
        }
        return structuredCode(raw, title, "XML")
    }

    private fun structuredCode(raw: String, title: String, lang: String): BookContent {
        val lines = raw.replace("\r\n", "\n").split('\n')
        val chunkSize = 250
        val chapters = lines.chunked(chunkSize).mapIndexed { idx, chunk ->
            val start = idx * chunkSize + 1
            val numbered = chunk.mapIndexed { i, l -> "${(start + i).toString().padStart(4, ' ')} | $l" }.joinToString("\n")
            val html = "<h3>${Text.esc("$title ($lang · L$start–${start + chunk.size - 1})")}</h3>\n" +
                "<pre dir='ltr' style='white-space:pre-wrap;word-break:break-word;font-family:monospace;font-size:0.85em;line-height:1.45;'>${Text.esc(numbered)}</pre>"
            Chapter(if (idx == 0) title else "$title (${idx + 1})", html)
        }
        return BookContent(title, null, "en", chapters.ifEmpty { listOf(Chapter(title, "<pre></pre>")) })
    }

    private fun imageDoc(bytes: ByteArray, fileName: String, title: String): BookContent {
        val mime = when (fileName.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"; "webp" -> "image/webp"; "gif" -> "image/gif"; else -> "image/jpeg"
        }
        val b64 = Base64.getEncoder().encodeToString(bytes)
        val html = "<div style='text-align:center;margin:0;padding:0;'><img src='data:$mime;base64,$b64' style='max-width:100%;height:auto;border-radius:8px;'/></div>"
        return BookContent(title, null, "ar", listOf(Chapter(title, html)))
    }

    private fun fallbackText(raw: String, title: String): BookContent {
        val paras = raw.replace("\r\n", "\n").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        return BookContent(title, null, Text.guessLanguage(raw), listOf(Chapter(title, Text.paragraphsToHtml(paras.ifEmpty { listOf("—") }))))
    }

    private fun decodeXml(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
}
