package dev.mainstein.biblowl.convert

import dev.mainstein.biblowl.convert.EpubBook.Companion.esc
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.zip.ZipInputStream

/** Plain text: detects the encoding, finds chapter headings and keeps paragraphs. */
object Txt {
    private val heading = Regex(
        "^\\s*((chapter|part|book|bölüm|kısım|kitap|глава|часть|kapitel|chapitre|capítulo|capitolo)\\b.{0,60}|[IVXLCDM]{1,7}\\.?|\\d{1,3}\\.?)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    fun convert(bytes: ByteArray, name: String): EpubBook {
        val text = decode(bytes).replace("\r\n", "\n").replace('\r', '\n')
        val book = EpubBook(title = name.substringBeforeLast('.'))
        val lines = text.split('\n')
        // A short line on its own between blank lines that looks like a heading starts a chapter.
        val starts = mutableListOf<Pair<Int, String>>()
        for (i in lines.indices) {
            val l = lines[i]
            if (l.isNotBlank() && heading.matches(l) && (i == 0 || lines[i - 1].isBlank()) && (i + 1 >= lines.size || lines[i + 1].isBlank() || lines.getOrNull(i + 1)?.length ?: 0 < 80)) {
                starts += i to l.trim()
            }
        }
        // Single-newline text (one paragraph per line) gets each line as its own paragraph.
        val blankRatio = lines.count { it.isBlank() }.toDouble() / lines.size.coerceAtLeast(1)
        fun para(t: String) = if (blankRatio < 0.05) t.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("") { "<p>${esc(it)}</p>" } else EpubBook.paragraphs(t)

        if (starts.size >= 2) {
            if (starts.first().first > 0) {
                val pre = lines.subList(0, starts.first().first).joinToString("\n")
                if (pre.isNotBlank()) book.chapters += EpubBook.Chapter(book.title, para(pre))
            }
            starts.forEachIndexed { k, (line, title) ->
                val end = starts.getOrNull(k + 1)?.first ?: lines.size
                val body = lines.subList(line + 1, end).joinToString("\n")
                book.chapters += EpubBook.Chapter(title, "<h2>${esc(title)}</h2>" + para(body))
            }
        } else {
            // No headings: split into parts of about 40k characters on paragraph boundaries.
            val parts = mutableListOf<String>()
            val sb = StringBuilder()
            for (p in text.split(Regex("\n\\s*\n"))) {
                sb.append(p).append("\n\n")
                if (sb.length > 40_000) { parts += sb.toString(); sb.clear() }
            }
            if (sb.isNotBlank() || parts.isEmpty()) parts += sb.toString()
            parts.forEachIndexed { i, p -> book.chapters += EpubBook.Chapter(if (parts.size == 1) book.title else "${i + 1}", para(p)) }
        }
        return book
    }

    /** UTF-8 (with or without BOM) or UTF-16 if valid, otherwise a single-byte code page. */
    fun decode(b: ByteArray): String {
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        val start = if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) 3 else 0
        try {
            return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b, start, b.size - start)).toString()
        } catch (_: CharacterCodingException) {
        }
        // Turkish letters ğ ş ı İ live at bytes Windows-1252 maps to other letters; prefer 1254 when they appear.
        val tr = setOf(0xF0, 0xFE, 0xFD, 0xDD, 0xD0, 0xDE)
        val hits = b.count { (it.toInt() and 0xFF) in tr }
        val cp = if (hits > b.size / 2000 && hits > 0) "windows-1254" else "windows-1252"
        return String(b, Charset.forName(cp))
    }
}

/** HTML pages: cleaned and split at top-level headings when long. */
object Html {
    fun convert(bytes: ByteArray, name: String): EpubBook {
        val doc = Jsoup.parse(ByteArrayInputStream(bytes), null, "")
        doc.select("script, style, iframe, object, embed, form, nav, noscript").remove()
        val book = EpubBook(title = doc.title().ifBlank { name.substringBeforeLast('.') })
        doc.selectFirst("meta[name=author]")?.attr("content")?.let { book.author = it }
        doc.selectFirst("html[lang]")?.attr("lang")?.let { if (it.isNotBlank()) book.language = it }
        for (img in doc.select("img")) {
            val src = img.attr("src")
            if (src.startsWith("data:image")) {
                val data = runCatching { Base64.getMimeDecoder().decode(src.substringAfter(",")) }.getOrNull()
                if (data != null) img.attr("src", book.addImage(data)) else img.remove()
            } else img.remove() // remote or missing files cannot be embedded
        }
        splitByHeadings(doc.body(), book)
        return book
    }

    /** Splits a body at h1 (or h2 when there is no h1) into chapters. */
    fun splitByHeadings(body: Element, book: EpubBook) {
        val tag = when {
            body.select("h1").size >= 2 -> "h1"
            body.select("h2").size >= 2 -> "h2"
            else -> null
        }
        val html = body.html()
        if (tag == null || html.length < 30_000) {
            book.chapters += EpubBook.Chapter(body.selectFirst("h1,h2")?.text() ?: book.title, html)
            return
        }
        var title = book.title
        val sb = StringBuilder()
        fun flush() {
            if (sb.isNotBlank()) book.chapters += EpubBook.Chapter(title, sb.toString())
            sb.clear()
        }
        for (child in body.children()) {
            val heading = if (child.tagName() == tag) child else child.selectFirst(tag)
            if (heading != null && (child.tagName() == tag || child.children().size <= 3)) {
                flush(); title = heading.text()
            }
            sb.append(child.outerHtml())
        }
        flush()
    }
}

/** FictionBook 2 (.fb2 and .fb2.zip). */
object Fb2 {
    fun convert(raw: ByteArray): EpubBook {
        val bytes = if (raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()) unzipFirst(raw) else raw
        val doc = Jsoup.parse(ByteArrayInputStream(bytes), null, "", Parser.xmlParser())
        val book = EpubBook()
        val info = doc.selectFirst("description > title-info")
        book.title = info?.selectFirst("book-title")?.text().orEmpty()
        book.author = info?.select("author")?.joinToString(", ") { a ->
            listOf("first-name", "middle-name", "last-name").mapNotNull { a.selectFirst(it)?.text() }
                .filter { it.isNotBlank() }.joinToString(" ").ifBlank { a.selectFirst("nickname")?.text().orEmpty() }
        }.orEmpty()
        info?.selectFirst("lang")?.text()?.let { if (it.isNotBlank()) book.language = it }
        info?.selectFirst("sequence")?.let { book.series = it.attr("name"); book.seriesIndex = it.attr("number") }
        info?.selectFirst("annotation")?.text()?.let { book.description = it }

        val binaries = HashMap<String, String>()
        for (bin in doc.select("binary")) {
            val data = runCatching { Base64.getMimeDecoder().decode(bin.text()) }.getOrNull() ?: continue
            binaries[bin.attr("id")] = book.addImage(data, bin.attr("id"))
        }
        fun href(e: Element) = e.attributes().firstOrNull { it.key.endsWith("href") }?.value?.removePrefix("#").orEmpty()
        info?.selectFirst("coverpage image")?.let { img ->
            binaries[href(img)]?.let { path ->
                book.coverImage = path
                book.chapters += EpubBook.Chapter("Cover", "<div class=\"cover\"><img src=\"$path\" alt=\"\"/></div>")
            }
        }

        fun render(n: Node, sb: StringBuilder) {
            if (n is TextNode) { sb.append(esc(n.text())); return }
            if (n !is Element) return
            val inner = { n.childNodes().forEach { render(it, sb) } }
            when (n.tagName()) {
                "p" -> { sb.append("<p>"); inner(); sb.append("</p>") }
                "v" -> { sb.append("<p>"); inner(); sb.append("</p>") }
                "subtitle" -> { sb.append("<h4 class=\"center\">"); inner(); sb.append("</h4>") }
                "text-author" -> { sb.append("<p class=\"center\"><i>"); inner(); sb.append("</i></p>") }
                "emphasis" -> { sb.append("<em>"); inner(); sb.append("</em>") }
                "strong" -> { sb.append("<strong>"); inner(); sb.append("</strong>") }
                "strikethrough" -> { sb.append("<s>"); inner(); sb.append("</s>") }
                "sup", "sub", "code" -> { sb.append("<${n.tagName()}>"); inner(); sb.append("</${n.tagName()}>") }
                "empty-line" -> sb.append("<br/>")
                "epigraph" -> { sb.append("<div class=\"epigraph\">"); inner(); sb.append("</div>") }
                "poem", "stanza" -> { sb.append("<div class=\"poem\">"); inner(); sb.append("</div>") }
                "cite" -> { sb.append("<blockquote class=\"cite\">"); inner(); sb.append("</blockquote>") }
                // Only the title's own paragraphs: searching all descendants made nested titles render exponentially.
                "title" -> { sb.append("<h2>"); n.children().filter { it.tagName() == "p" }.forEachIndexed { i, p -> if (i > 0) sb.append("<br/>"); p.childNodes().forEach { render(it, sb) } }; sb.append("</h2>") }
                "image" -> binaries[href(n)]?.let { sb.append("<div class=\"center\"><img src=\"$it\" alt=\"\"/></div>") }
                "a" -> { sb.append("<a>"); inner(); sb.append("</a>") }
                "table" -> { sb.append("<table>"); inner(); sb.append("</table>") }
                "tr" -> { sb.append("<tr>"); inner(); sb.append("</tr>") }
                "td", "th" -> { sb.append("<td>"); inner(); sb.append("</td>") }
                "section" -> inner()
                else -> inner()
            }
        }

        val bodies = doc.select("FictionBook > body, body").filter { it.attr("name") != "notes" }.ifEmpty { doc.select("body") }
        for (body in bodies.distinct()) {
            val sections = body.children().filter { it.tagName() == "section" }
            val intro = StringBuilder()
            body.children().filter { it.tagName() != "section" }.forEach { render(it, intro) }
            if (intro.isNotBlank()) book.chapters += EpubBook.Chapter(book.title, intro.toString())
            for (s in sections) addSection(s, book, ::render, 1)
        }
        doc.select("body[name=notes]").firstOrNull()?.let { notes ->
            val sb = StringBuilder()
            notes.childNodes().forEach { render(it, sb) }
            book.chapters += EpubBook.Chapter(notes.selectFirst("title")?.text() ?: "Notes", sb.toString())
        }
        return book
    }

    /** Top-level sections become chapters; a section that only holds sections is split further. */
    private fun addSection(s: Element, book: EpubBook, render: (Node, StringBuilder) -> Unit, level: Int) {
        val title = s.children().firstOrNull { it.tagName() == "title" }?.text().orEmpty()
        val children = s.children().filter { it.tagName() == "section" }
        val sb = StringBuilder()
        if (children.isNotEmpty() && level < 3 && s.text().length > 20_000) {
            s.children().filter { it.tagName() != "section" }.forEach { render(it, sb) }
            if (sb.isNotBlank()) book.chapters += EpubBook.Chapter(title, sb.toString(), level)
            for (c in children) addSection(c, book, render, level + 1)
        } else {
            s.childNodes().forEach { render(it, sb) }
            book.chapters += EpubBook.Chapter(title.ifEmpty { "${book.chapters.size + 1}" }, sb.toString(), level)
        }
    }

    private fun unzipFirst(b: ByteArray): ByteArray {
        ZipInputStream(ByteArrayInputStream(b)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name.endsWith(".fb2", true)) return Limits.read(z, Limits.ENTRY)
            }
        }
        error("No .fb2 file in the archive")
    }
}

/** Word documents (.docx): headings, paragraphs, emphasis, lists, tables and pictures. */
object Docx {
    fun convert(bytes: ByteArray, name: String): EpubBook {
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && (e.name.startsWith("word/") || e.name.startsWith("docProps/"))) {
                    val data = Limits.read(z, Limits.ENTRY)
                    total += data.size
                    if (total > Limits.TOTAL || files.size > 5000) throw java.io.IOException("Document is too large")
                    files[e.name] = data
                }
            }
        }
        val xml = { n: String -> files[n]?.let { Jsoup.parse(ByteArrayInputStream(it), "UTF-8", "", Parser.xmlParser()) } }
        val book = EpubBook(title = name.substringBeforeLast('.'))
        xml("docProps/core.xml")?.let { core ->
            core.selectFirst("dc|title")?.text()?.takeIf { it.isNotBlank() }?.let { book.title = it }
            core.selectFirst("dc|creator")?.text()?.let { book.author = it }
            core.selectFirst("dc|language")?.text()?.takeIf { it.isNotBlank() }?.let { book.language = it }
        }
        val rels = HashMap<String, String>()
        xml("word/_rels/document.xml.rels")?.select("Relationship")?.forEach { rels[it.attr("Id")] = it.attr("Target") }
        val images = HashMap<String, String>()
        fun image(rid: String): String? = images.getOrPut(rid) {
            val target = rels[rid] ?: return null
            val data = files["word/" + target.removePrefix("/word/").removePrefix("./")] ?: return null
            book.addImage(data, target)
        }
        // Heading levels come from style ids such as Heading1 / Başlık1 / Title.
        val styleLevels = HashMap<String, Int>()
        xml("word/styles.xml")?.select("w|style")?.forEach { st ->
            val id = st.attr("w:styleId")
            val nm = st.selectFirst("w|name")?.attr("w:val")?.lowercase().orEmpty()
            val outline = st.selectFirst("w|outlineLvl")?.attr("w:val")?.toIntOrNull()
            val lvl = when {
                nm == "title" -> 1
                outline != null -> outline + 1
                Regex("(heading|başlık)\\s*(\\d)").find(nm) != null -> Regex("(\\d)").find(nm)!!.value.toInt()
                else -> 0
            }
            if (lvl in 1..6) styleLevels[id] = lvl
        }
        val doc = xml("word/document.xml") ?: error("Not a Word document")
        val body = doc.selectFirst("w|body") ?: error("Empty document")

        fun runs(p: Element): String {
            val sb = StringBuilder()
            for (r in p.select("w|r")) {
                if (r.parents().any { it.tagName() == "w:r" }) continue
                val pr = r.selectFirst("w|rPr")
                val b = pr?.selectFirst("w|b")?.attr("w:val")?.let { it != "0" && it != "false" } ?: false
                val i = pr?.selectFirst("w|i")?.attr("w:val")?.let { it != "0" && it != "false" } ?: false
                val u = pr?.selectFirst("w|u")?.attr("w:val")?.let { it != "none" } ?: false
                val s = pr?.selectFirst("w|strike") != null
                val sup = pr?.selectFirst("w|vertAlign")?.attr("w:val")
                val t = StringBuilder()
                for (c in r.children()) when (c.tagName()) {
                    "w:t" -> t.append(esc(c.text()))
                    "w:tab" -> t.append("&#160;&#160;&#160;&#160;")
                    "w:br", "w:cr" -> t.append("<br/>")
                    "w:drawing", "w:pict" -> c.select("a|blip, v|imagedata").forEach { blip ->
                        val rid = blip.attr("r:embed").ifEmpty { blip.attr("r:id") }
                        image(rid)?.let { t.append("<img src=\"$it\" alt=\"\"/>") }
                    }
                }
                var x = t.toString()
                if (x.isEmpty()) continue
                if (sup == "superscript") x = "<sup>$x</sup>" else if (sup == "subscript") x = "<sub>$x</sub>"
                if (s) x = "<s>$x</s>"
                if (u) x = "<u>$x</u>"
                if (i) x = "<em>$x</em>"
                if (b) x = "<strong>$x</strong>"
                sb.append(x)
            }
            return sb.toString()
        }

        var title = book.title
        val sb = StringBuilder()
        var inList = false
        fun flush() {
            if (inList) { sb.append("</ul>"); inList = false }
            if (sb.isNotBlank()) book.chapters += EpubBook.Chapter(title, sb.toString())
            sb.clear()
        }
        for (el in body.children()) {
            when (el.tagName()) {
                "w:p" -> {
                    val style = el.selectFirst("w|pPr > w|pStyle")?.attr("w:val").orEmpty()
                    val level = styleLevels[style]
                        ?: Regex("(?i)^(heading|başlık)(\\d)$").find(style)?.groupValues?.get(2)?.toInt() ?: 0
                    val isList = el.selectFirst("w|pPr > w|numPr") != null
                    val align = el.selectFirst("w|pPr > w|jc")?.attr("w:val")
                    val text = runs(el)
                    if (!isList && inList) { sb.append("</ul>"); inList = false }
                    if (level == 1 && text.isNotBlank()) {
                        flush(); title = Jsoup.parse(text).text()
                    }
                    when {
                        level in 1..6 -> sb.append("<h$level>$text</h$level>")
                        isList -> { if (!inList) { sb.append("<ul>"); inList = true }; sb.append("<li>$text</li>") }
                        text.isBlank() -> sb.append("<p>&#160;</p>")
                        align == "center" -> sb.append("<p class=\"center\">$text</p>")
                        else -> sb.append("<p>$text</p>")
                    }
                }
                "w:tbl" -> {
                    if (inList) { sb.append("</ul>"); inList = false }
                    sb.append("<table>")
                    for (tr in el.select("w|tr")) {
                        sb.append("<tr>")
                        for (tc in tr.select("w|tc")) sb.append("<td>").append(tc.select("w|p").joinToString("<br/>") { runs(it) }).append("</td>")
                        sb.append("</tr>")
                    }
                    sb.append("</table>")
                }
            }
        }
        flush()
        return book
    }
}

/** Rich Text Format: text, paragraphs, bold/italic/underline and the document's code page. */
object Rtf {
    private val skipDestinations = setOf(
        "fonttbl", "colortbl", "stylesheet", "listtable", "listoverridetable", "rsidtbl", "generator",
        "pict", "object", "header", "footer", "headerl", "headerr", "footerl", "footerr", "xmlnstbl",
        "themedata", "colorschememapping", "datastore", "latentstyles", "pgdsctbl", "fldinst", "bkmkstart", "bkmkend",
    )

    fun convert(bytes: ByteArray, name: String): EpubBook {
        val s = String(bytes, Charsets.ISO_8859_1)
        val book = EpubBook(title = name.substringBeforeLast('.'))
        var charset = Charset.forName("windows-1252")
        data class St(var b: Boolean = false, var i: Boolean = false, var u: Boolean = false, var skip: Boolean = false, var uc: Int = 1, var field: String? = null)
        val stack = ArrayDeque<St>()
        var st = St()
        val out = StringBuilder()
        val para = StringBuilder()
        val pending = java.io.ByteArrayOutputStream()
        var openB = false; var openI = false; var openU = false
        var infoTarget: String? = null
        var infoDepth: Int? = null
        val infoText = StringBuilder()

        fun flushBytes() {
            if (pending.size() == 0) return
            val t = String(pending.toByteArray(), charset)
            pending.reset()
            if (infoTarget != null) infoText.append(t) else para.append(esc(t))
        }
        fun syncStyle() {
            flushBytes()
            if (openU && !st.u) { para.append("</u>"); openU = false }
            if (openI && !st.i) { para.append("</em>"); openI = false }
            if (openB && !st.b) { para.append("</strong>"); openB = false }
            if (!openB && st.b) { para.append("<strong>"); openB = true }
            if (!openI && st.i) { para.append("<em>"); openI = true }
            if (!openU && st.u) { para.append("<u>"); openU = true }
        }
        fun endPara() {
            flushBytes()
            if (openU) para.append("</u>"); if (openI) para.append("</em>"); if (openB) para.append("</strong>")
            out.append("<p>").append(para.toString().ifBlank { "&#160;" }).append("</p>")
            para.clear(); openB = false; openI = false; openU = false
        }
        fun text(t: String) {
            if (st.skip) return
            if (infoTarget != null) { flushBytes(); infoText.append(t); return }
            syncStyle(); para.append(esc(t))
        }

        var i = 0
        var skipChars = 0
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '{' -> { flushBytes(); stack.addLast(st.copy()); i++ }
                '}' -> {
                    flushBytes()
                    if (infoTarget != null && stack.size <= (infoDepth ?: 0)) {
                        when (infoTarget) { "title" -> book.title = infoText.toString().trim().ifEmpty { book.title }; "author" -> book.author = infoText.toString().trim() }
                        infoTarget = null; infoText.clear(); infoDepth = null
                    }
                    st = stack.removeLastOrNull() ?: St(); i++
                }
                '\\' -> {
                    i++
                    if (i >= s.length) break
                    val n = s[i]
                    when {
                        n == '\'' -> {
                            val hex = s.substring(i + 1, minOf(i + 3, s.length)); i += 3
                            if (skipChars > 0) { skipChars--; continue }
                            if (!st.skip) hex.toIntOrNull(16)?.let { pending.write(it) }
                        }
                        n == '*' -> { st.skip = true; i++ }
                        n == '\\' || n == '{' || n == '}' -> { text(n.toString()); i++ }
                        n == '~' -> { text("\u00a0"); i++ }
                        n == '-' || n == '_' -> { if (n == '_') text("-"); i++ }
                        n == '\n' || n == '\r' -> { if (!st.skip) endPara(); i++ }
                        n.isLetter() -> {
                            val start = i
                            while (i < s.length && s[i].isLetter()) i++
                            val word = s.substring(start, i)
                            val ps = i
                            if (i < s.length && (s[i] == '-' || s[i].isDigit())) { i++; while (i < s.length && s[i].isDigit()) i++ }
                            val param = s.substring(ps, i).toIntOrNull()
                            if (i < s.length && s[i] == ' ') i++
                            when (word) {
                                in skipDestinations -> st.skip = true
                                "ansicpg" -> param?.let { runCatching { charset = Charset.forName("windows-$it") } }
                                "par", "sect", "page" -> if (!st.skip) endPara()
                                "line" -> if (!st.skip) { syncStyle(); para.append("<br/>") }
                                "tab" -> text("    ")
                                "b" -> st.b = param != 0
                                "i" -> st.i = param != 0
                                "ul" -> st.u = param != 0
                                "ulnone" -> st.u = false
                                "plain" -> { st.b = false; st.i = false; st.u = false }
                                "uc" -> st.uc = param ?: 1
                                "u" -> param?.let { text(((if (it < 0) it + 65536 else it)).toChar().toString()); skipChars = st.uc }
                                "emdash" -> text("—"); "endash" -> text("–")
                                "lquote" -> text("‘"); "rquote" -> text("’"); "ldblquote" -> text("“"); "rdblquote" -> text("”")
                                "bullet" -> text("•")
                                "title", "author" -> if (stack.isNotEmpty()) { infoTarget = word; infoDepth = stack.size; st.skip = false }
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipChars > 0) { skipChars--; i++; continue }
                    if (!st.skip) {
                        if (infoTarget == null) syncStyle()
                        pending.write(c.code and 0xFF)
                    }
                    i++
                }
            }
        }
        if (para.isNotBlank() || pending.size() > 0) endPara()
        val html = out.toString()
        if (html.length > 40_000) {
            val parts = html.split("</p>").chunked(400)
            parts.forEachIndexed { k, p -> book.chapters += EpubBook.Chapter("${k + 1}", p.joinToString("</p>") + "</p>") }
        } else book.chapters += EpubBook.Chapter(book.title, html)
        return book
    }
}
