package dev.mainstein.openshelf.convert

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Book content gathered by a converter, written out as a plain EPUB 3 (with an NCX for old readers). */
class EpubBook(
    var title: String = "",
    var author: String = "",
    var language: String = "en",
    var series: String = "",
    var seriesIndex: String = "",
    var description: String = "",
) {
    class Chapter(val title: String, val html: String, val level: Int = 1)
    class Image(val name: String, val bytes: ByteArray, val mediaType: String)

    val chapters = mutableListOf<Chapter>()
    val images = LinkedHashMap<String, Image>()
    var coverImage: String? = null
    var css: String = DEFAULT_CSS

    /** Adds an image and returns its path inside the book (relative to the chapters). */
    fun addImage(bytes: ByteArray, hint: String = ""): String {
        val type = imageType(bytes)
        val ext = type.substringAfter('/').replace("jpeg", "jpg").replace("svg+xml", "svg")
        val base = hint.substringAfterLast('/').substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "img" }
        var name = "$base.$ext"
        var n = 1
        while (images.containsKey(name)) name = "$base-${n++}.$ext"
        images[name] = Image(name, bytes, type)
        return "images/$name"
    }

    fun write(file: File) = file.outputStream().buffered().use { write(it) }

    fun write(out: OutputStream) {
        if (chapters.isEmpty()) chapters += Chapter(title.ifEmpty { "Text" }, "<p></p>")
        val id = "urn:uuid:" + UUID.nameUUIDFromBytes((title + author + chapters.size).toByteArray())
        ZipOutputStream(out).use { zip ->
            // The mimetype entry must come first and be stored uncompressed.
            val mime = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED; size = mime.size.toLong(); compressedSize = size
                crc = CRC32().apply { update(mime) }.value
            })
            zip.write(mime)
            zip.closeEntry()
            fun putBytes(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
            fun put(name: String, text: String) = putBytes(name, text.toByteArray())
            put("META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("OEBPS/style.css", css)
            chapters.forEachIndexed { i, c -> put("OEBPS/c$i.xhtml", xhtml(c.title, c.html)) }
            for (img in images.values) putBytes("OEBPS/images/${img.name}", img.bytes)
            put("OEBPS/nav.xhtml", nav())
            put("OEBPS/toc.ncx", ncx(id))
            put("OEBPS/content.opf", opf(id))
        }
    }

    private fun opf(id: String) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid" xml:lang="${esc(language)}">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
<dc:identifier id="bookid">$id</dc:identifier>
<dc:title>${esc(title.ifEmpty { "Untitled" })}</dc:title>
<dc:language>${esc(language.ifEmpty { "en" })}</dc:language>
<meta property="dcterms:modified">2000-01-01T00:00:00Z</meta>
""")
        if (author.isNotEmpty()) append("<dc:creator>${esc(author)}</dc:creator>\n")
        if (description.isNotEmpty()) append("<dc:description>${esc(description)}</dc:description>\n")
        if (series.isNotEmpty()) {
            append("<meta property=\"belongs-to-collection\" id=\"series\">${esc(series)}</meta>\n")
            append("<meta refines=\"#series\" property=\"collection-type\">series</meta>\n")
            if (seriesIndex.isNotEmpty()) append("<meta refines=\"#series\" property=\"group-position\">${esc(seriesIndex)}</meta>\n")
            append("<meta name=\"calibre:series\" content=\"${esc(series)}\"/>\n")
            if (seriesIndex.isNotEmpty()) append("<meta name=\"calibre:series_index\" content=\"${esc(seriesIndex)}\"/>\n")
        }
        coverImage?.let { append("<meta name=\"cover\" content=\"${imgId(it)}\"/>\n") }
        append("</metadata>\n<manifest>\n")
        append("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        append("<item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
        append("<item id=\"css\" href=\"style.css\" media-type=\"text/css\"/>\n")
        chapters.indices.forEach { append("<item id=\"c$it\" href=\"c$it.xhtml\" media-type=\"application/xhtml+xml\"/>\n") }
        for (img in images.values) {
            val props = if ("images/${img.name}" == coverImage || img.name == coverImage) " properties=\"cover-image\"" else ""
            append("<item id=\"${imgId(img.name)}\" href=\"images/${esc(img.name)}\" media-type=\"${img.mediaType}\"$props/>\n")
        }
        append("</manifest>\n<spine toc=\"ncx\">\n")
        chapters.indices.forEach { append("<itemref idref=\"c$it\"/>\n") }
        append("</spine>\n</package>\n")
    }

    private fun imgId(name: String) = "img-" + name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun nav() = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>${esc(title)}</title></head><body><nav epub:type="toc" id="toc"><ol>
""")
        chapters.forEachIndexed { i, c -> append("<li><a href=\"c$i.xhtml\">${esc(c.title.ifEmpty { "${i + 1}" })}</a></li>\n") }
        append("</ol></nav></body></html>")
    }

    private fun ncx(id: String) = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head><meta name="dtb:uid" content="$id"/></head><docTitle><text>${esc(title)}</text></docTitle><navMap>
""")
        chapters.forEachIndexed { i, c ->
            append("<navPoint id=\"n$i\" playOrder=\"${i + 1}\"><navLabel><text>${esc(c.title.ifEmpty { "${i + 1}" })}</text></navLabel><content src=\"c$i.xhtml\"/></navPoint>\n")
        }
        append("</navMap></ncx>")
    }

    private fun xhtml(title: String, body: String): String {
        // Round-trip through jsoup so whatever HTML a converter produced becomes well-formed XHTML.
        val doc = Jsoup.parseBodyFragment(body)
        doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
        return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${esc(language)}"><head><title>${esc(title)}</title><link rel="stylesheet" type="text/css" href="style.css"/></head><body>${doc.body().html()}</body></html>"""
    }

    companion object {
        const val DEFAULT_CSS = """body{margin:0 4%;line-height:1.5}
p{margin:0 0 .6em;text-indent:0}
h1,h2,h3{line-height:1.25;margin:1.2em 0 .6em}
img{max-width:100%;height:auto}
.center{text-align:center}
.epigraph{margin:1em 0 1em 25%;font-style:italic}
.poem{margin:1em 0 1em 8%}
.cite{margin:1em 5%;font-style:italic}
.cover{text-align:center;margin:0}
table{border-collapse:collapse}td,th{border:1px solid #999;padding:.2em .4em}"""

        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        fun imageType(b: ByteArray): String = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
            b.size > 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() -> "image/gif"
            b.size > 12 && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            b.size > 2 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte() -> "image/bmp"
            String(b, 0, minOf(b.size, 256), Charsets.ISO_8859_1).contains("<svg") -> "image/svg+xml"
            else -> "image/jpeg"
        }

        /** Splits a long text into paragraphs of escaped HTML. */
        fun paragraphs(text: String): String = text.split(Regex("\\n\\s*\\n|\\r\\n\\s*\\r\\n"))
            .map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("") { "<p>" + esc(it).replace(Regex("\\s*\\n\\s*"), "<br/>") + "</p>" }
    }
}
