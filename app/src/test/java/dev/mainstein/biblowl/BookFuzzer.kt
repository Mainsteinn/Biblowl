package dev.mainstein.biblowl

import dev.mainstein.biblowl.convert.Docx
import dev.mainstein.biblowl.convert.EpubBook
import dev.mainstein.biblowl.convert.Fb2
import dev.mainstein.biblowl.convert.Html
import dev.mainstein.biblowl.convert.Mobi
import dev.mainstein.biblowl.convert.Rtf
import dev.mainstein.biblowl.convert.Txt
import dev.mainstein.biblowl.reader.Sanitizer
import java.io.OutputStream
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/**
 * One fuzz input: the first byte picks a converter or the page sanitizer, the rest is the file. A converter may
 * reject a file with an exception, but must never run out of stack or memory, and its book must be writable. The
 * sanitizer's output must never hold a script, an event handler or a script URL, whatever goes in.
 */
object BookFuzzer {
    enum class Target(val seed: () -> ByteArray) {
        MOBI({ BookSamples.mobi }), FB2({ BookSamples.fb2 }), TXT({ BookSamples.txt }), HTML({ BookSamples.html }),
        DOCX({ BookSamples.docx }), RTF({ BookSamples.rtf }), XHTML({ BookSamples.xhtml }), PAGE({ BookSamples.html }), CSS({ BookSamples.css }),
    }

    /** Entry point for Jazzer. */
    @JvmStatic fun fuzzerTestOneInput(data: ByteArray) {
        if (data.isEmpty()) return
        run(Target.entries[(data[0].toInt() and 0xFF) % Target.entries.size], data.copyOfRange(1, data.size))
    }

    fun input(target: Target, file: ByteArray) = byteArrayOf(target.ordinal.toByte()) + file

    fun run(target: Target, file: ByteArray) {
        val book: EpubBook = try {
            when (target) {
                Target.MOBI -> Mobi(file).convert("book.mobi")
                Target.FB2 -> Fb2.convert(file)
                Target.TXT -> Txt.convert(file, "book.txt")
                Target.HTML -> Html.convert(file, "book.html")
                Target.DOCX -> Docx.convert(file, "book.docx")
                Target.RTF -> Rtf.convert(file, "book.rtf")
                Target.XHTML, Target.PAGE -> return checkPage(Sanitizer.markup(file, xml = target == Target.XHTML), target == Target.XHTML)
                Target.CSS -> return checkCss(Sanitizer.css(String(file, Charsets.UTF_8)))
            }
        } catch (e: Exception) {
            return // A clean rejection.
        }
        book.write(OutputStream.nullOutputStream())
    }

    private val urlAttrs = setOf("href", "src", "xlink:href", "action", "formaction", "data", "poster", "background", "srcset")

    private fun checkPage(out: ByteArray, xml: Boolean) {
        if (out.isEmpty()) return
        val text = String(out, Charsets.UTF_8)
        val doc = if (xml) Jsoup.parse(text, "", Parser.xmlParser()) else Jsoup.parse(text)
        for (el in doc.allElements) {
            val tag = el.tagName().substringAfter(':').lowercase()
            check(tag !in setOf("script", "iframe", "frame", "embed", "object", "applet", "base", "form")) { "Sanitized page keeps <$tag>" }
            for (a in el.attributes()) {
                val key = a.key.lowercase()
                check(!key.substringAfter(':').startsWith("on")) { "Sanitized page keeps handler $key" }
                val v = a.value.filterNot { it.isWhitespace() || it.code < 32 }.lowercase()
                check(!v.contains("javascript:") && !v.contains("vbscript:")) { "Sanitized page keeps a script URL in $key" }
                if (key.substringAfter(':') in urlAttrs && !(tag in setOf("a", "area") && key.endsWith("href"))) {
                    check(!v.startsWith("http:") && !v.startsWith("https:") && !v.startsWith("//")) { "Sanitized page loads $key from the internet" }
                }
            }
        }
    }

    private fun checkCss(out: String) {
        // Read CSS escapes the way a browser would before looking for remote addresses.
        val decoded = Regex("""\\([0-9a-fA-F]{1,6})\s?|\\(.)""").replace(out) { m ->
            m.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.groupValues[2]
        }
        val flat = decoded.filterNot { it.isWhitespace() }.lowercase()
        check(!Regex("""url\(["']?(https?:|//)""").containsMatchIn(flat)) { "Sanitized CSS loads from the internet: $out" }
        check(!Regex("""@import["'(]*(url\()?["']?(https?:|//)""").containsMatchIn(flat)) { "Sanitized CSS imports from the internet: $out" }
    }
}
