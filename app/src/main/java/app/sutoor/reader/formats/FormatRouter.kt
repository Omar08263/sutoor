package app.sutoor.reader.formats

import app.sutoor.reader.convert.BookContent
import app.sutoor.reader.convert.Converters
import app.sutoor.reader.convert.SourceFormat
import app.sutoor.reader.data.BookFormat

/**
 * [track-a] One place that decides how a book's bytes become something Readium can open.
 *  - [Kind.NATIVE]: EPUB/PDF/CBZ open as they are.
 *  - [Kind.COMIC]: CBR/CB7/image folders are repacked to a stored CBZ.
 *  - [Kind.CONVERT]: every text format is converted on-device to EPUB (one reader engine for all).
 * Detection trusts the file's magic bytes over its extension (renamed .cbr that are ZIPs, .doc that are RTF, …).
 */
object FormatRouter {

    enum class Kind { NATIVE, COMIC, CONVERT }

    class Unsupported(val reason: String) : Exception(reason)

    fun kind(format: BookFormat): Kind = when (format) {
        BookFormat.EPUB, BookFormat.PDF, BookFormat.CBZ -> Kind.NATIVE
        BookFormat.CBR, BookFormat.CB7 -> Kind.COMIC
        else -> Kind.CONVERT
    }

    /** What the bytes really are, from their signature (null = unknown → trust the extension). */
    fun sniff(b: ByteArray): BookFormat? = when {
        b.size >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2].toInt() == 3 && b[3].toInt() == 4 -> null // zip: many formats
        b.size >= 5 && String(b, 0, 5, Charsets.ISO_8859_1) == "%PDF-" -> BookFormat.PDF
        b.size >= 5 && String(b, 0, 5, Charsets.ISO_8859_1) == "{\\rtf" -> BookFormat.RTF
        Mobi.isMobi(b) -> BookFormat.MOBI
        Cfb.isCfb(b) -> BookFormat.DOC
        b.size >= 4 && String(b, 0, 4, Charsets.ISO_8859_1) == "ITSF" -> BookFormat.CHM
        else -> null
    }

    /** Converts a text-like book to EPUB content. Throws [Unsupported] with a short reason key on failure. */
    fun convert(format: BookFormat, bytes: ByteArray, fileName: String): BookContent {
        val title = fileName.substringBeforeLast('.').removeSuffix(".fb2").removeSuffix(".fb3").replace('_', ' ').trim().ifEmpty { fileName }
        val real = sniff(bytes) ?: format
        return try {
            when (real) {
                BookFormat.MOBI, BookFormat.AZW3 -> Mobi.convert(bytes, title)
                BookFormat.RTF -> Rtf.convert(bytes, title)
                BookFormat.DOC -> WordDoc.convert(bytes, title)
                BookFormat.CHM -> Chm.convert(bytes, title)
                BookFormat.FB3 -> Fb3.convert(bytes, title)
                BookFormat.PPTX, BookFormat.XLSX, BookFormat.CSV, BookFormat.ODS, BookFormat.ODP,
                BookFormat.JSON, BookFormat.XML, BookFormat.YAML, BookFormat.TEX, BookFormat.ORG,
                BookFormat.SRT, BookFormat.MHTML, BookFormat.CODE, BookFormat.IMG, BookFormat.ANY -> UniversalFormats.convert(real, bytes, fileName, title)
                else -> {
                    val sf = SourceFormat.of(fileName) ?: when (real) {
                        BookFormat.TXT -> SourceFormat.TXT; BookFormat.MD -> SourceFormat.MARKDOWN; BookFormat.HTML -> SourceFormat.HTML
                        BookFormat.FB2 -> if (Archives.isZip(bytes)) SourceFormat.FB2ZIP else SourceFormat.FB2
                        BookFormat.DOCX -> SourceFormat.DOCX; BookFormat.ODT -> SourceFormat.ODT
                        else -> throw Unsupported("unsupported")
                    }
                    Converters.convert(sf, bytes, fileName)
                }
            }
        } catch (e: Mobi.MobiException) {
            throw Unsupported(if (e.message == "DRM") "drm" else "corrupt")
        } catch (e: WordDoc.DocException) {
            throw Unsupported(if (e.message == "encrypted") "drm" else "corrupt")
        } catch (e: Unsupported) {
            throw e
        } catch (e: Exception) {
            throw Unsupported("corrupt")
        }
    }
}
