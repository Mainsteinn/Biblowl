package dev.mainstein.openshelf.reader

import org.jsoup.Jsoup
import org.jsoup.nodes.CDataNode
import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.nodes.TextNode
import org.jsoup.nodes.XmlDeclaration
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream

/**
 * Makes book content inert before it reaches the WebView: no scripts, no event handlers, no
 * embedded frames or plugins, and no references to anything outside the book itself.
 */
object Sanitizer {
    /** Content-Security-Policy added to every document, so the page can only reach the book and the reader's assets. */
    // Host sources cannot name the reader's own asset host (readium_assets: underscores are not valid in CSP),
    // so scripts, styles and fonts allow https; the sanitizer has already removed every outside reference to them.
    // Images, media and requests stay limited to the book itself.
    const val CSP = "default-src 'self' data: blob:; " +
        "script-src 'self' https: 'unsafe-inline' 'unsafe-eval'; " +
        "style-src 'self' https: 'unsafe-inline'; " +
        "font-src 'self' https: data:; " +
        "img-src 'self' data: blob:; media-src 'self' data: blob:; connect-src 'none'; " +
        "object-src 'none'; frame-src 'none'; child-src 'none'; worker-src 'none'; " +
        "form-action 'none'; base-uri 'none'"

    private val dropElements = setOf(
        "script", "iframe", "frame", "frameset", "embed", "base", "portal",
        "fencedframe", "handler", "listener", "param",
    )
    /** Elements whose children are kept as plain fallback content. */
    private val unwrapElements = setOf("form", "object", "applet")
    private val animations = setOf("animate", "set", "animatetransform", "animatemotion")
    private val urlAttributes = setOf(
        "href", "src", "srcset", "poster", "data", "action", "formaction", "background", "cite", "longdesc",
        "lowsrc", "dynsrc", "codebase", "archive", "manifest", "profile", "usemap", "icon", "classid",
        "imagesrcset", "ping", "srcdoc", "attributionsrc", "xml:base",
    )
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val linkSchemes = setOf("http", "https", "mailto")

    /** Returns a sanitized copy of a (X)HTML or SVG document, or the original bytes when nothing had to change. */
    fun markup(bytes: ByteArray, xml: Boolean): ByteArray {
        val doc = if (xml) {
            Jsoup.parse(ByteArrayInputStream(bytes), null, "", Parser.xmlParser())
        } else {
            Jsoup.parse(ByteArrayInputStream(bytes), null, "")
        }
        var changed = clean(doc, xml)
        if (xml) {
            // Processing instructions such as xml-stylesheet can pull in outside content.
            doc.childNodes().filterIsInstance<XmlDeclaration>().filter { !it.name().equals("xml", true) }
                .forEach { it.remove(); changed = true }
        }
        val head = doc.getElementsByTag("head").firstOrNull()
        if (head != null) {
            head.prependElement("meta").attr("http-equiv", "Content-Security-Policy").attr("content", CSP)
            changed = true
        }
        if (!changed) return bytes
        doc.outputSettings()
            .charset(Charsets.UTF_8)
            .prettyPrint(false)
            .escapeMode(Entities.EscapeMode.xhtml)
            .syntax(if (xml) Document.OutputSettings.Syntax.xml else Document.OutputSettings.Syntax.html)
        if (xml) {
            doc.childNodes().filterIsInstance<XmlDeclaration>().firstOrNull { it.name().equals("xml", true) }
                ?.attr("encoding", "UTF-8")
        } else {
            doc.charset(Charsets.UTF_8)
        }
        return doc.outerHtml().toByteArray(Charsets.UTF_8)
    }

    private fun local(name: String) = name.substringAfter(':').lowercase()

    private fun clean(doc: Document, xml: Boolean): Boolean {
        var changed = false
        for (el in doc.getAllElements().toList()) {
            if (el.parent() == null && el !is Document) continue
            val name = local(el.tagName())
            when {
                name in dropElements -> { el.remove(); changed = true; continue }
                name in unwrapElements -> { el.unwrap(); changed = true; continue }
                name == "meta" && el.hasAttr("http-equiv") &&
                    !el.attr("http-equiv").equals("content-type", true) -> { el.remove(); changed = true; continue }
                name == "link" && !localStylesheet(el) -> { el.remove(); changed = true; continue }
                name in animations && local(el.attr("attributeName")).let { it == "href" || it == "src" } -> {
                    el.remove(); changed = true; continue
                }
                name == "style" -> {
                    val css = el.childNodes().joinToString("") {
                        when (it) {
                            is DataNode -> it.wholeData
                            is TextNode -> it.wholeText
                            else -> ""
                        }
                    }
                    val safe = css(css)
                    if (safe != css) {
                        el.empty()
                        el.appendChild(if (xml) CDataNode(safe.replace("]]>", "]] >")) else DataNode(safe))
                        changed = true
                    }
                }
            }
            for (attr in el.attributes().asList()) {
                val key = attr.key
                val lname = local(key)
                val value = attr.value
                val drop = when {
                    lname.startsWith("on") -> true
                    lname == "style" -> {
                        val safe = css(value)
                        if (safe != value) { el.attr(key, safe); changed = true }
                        false
                    }
                    dangerous(value) -> true
                    lname in urlAttributes -> !allowedUrl(lname, name, value)
                    else -> false
                }
                if (drop) { el.removeAttr(key); changed = true }
            }
        }
        return changed
    }

    private fun localStylesheet(el: Element): Boolean {
        val rel = el.attr("rel").lowercase().split(Regex("\\s+"))
        return "stylesheet" in rel && rel.all { it == "stylesheet" || it == "alternate" } && isLocal(el.attr("href"))
    }

    /** Removes ASCII whitespace and control characters, as browsers do before reading a URL scheme. */
    private fun normalize(value: String) = buildString {
        for (c in value) if (c > ' ' && c != '\u007f') append(c)
    }

    private fun dangerous(value: String): Boolean {
        val v = normalize(value).lowercase()
        return "javascript:" in v || "vbscript:" in v || "livescript:" in v
    }

    private fun isLocal(value: String): Boolean {
        val v = normalize(value)
        if (v.startsWith("//") || v.startsWith("\\\\") || v.startsWith("/\\") || v.startsWith("\\/")) return false
        return !scheme.containsMatchIn(v)
    }

    private fun allowedUrl(attr: String, element: String, value: String): Boolean {
        val v = normalize(value)
        if (attr == "srcdoc" || attr == "ping" || attr == "formaction" || attr == "action" || attr == "attributionsrc" || attr == "xml:base") return false
        if (attr == "srcset" || attr == "imagesrcset") {
            return v.split(',').all { candidate -> isLocal(candidate.trim().substringBefore(' ')) || isImageData(candidate.trim()) }
        }
        if (isLocal(v)) return true
        val s = v.substringBefore(':').lowercase()
        if (attr == "href" && (element == "a" || element == "area")) return s in linkSchemes
        return isImageData(v) && (attr == "src" || attr == "href" || attr == "poster")
    }

    private fun isImageData(v: String) = normalize(v).lowercase().let {
        it.startsWith("data:image/") && !it.startsWith("data:image/svg")
    }

    // --- CSS ---

    private val urlFunction = Regex("""(?i)\burl\(\s*(?:"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'|([^)'"]*))\s*\)""")
    private val importRule = Regex("""(?i)@import\s+[^;]*;?""")
    private val namespaceRule = Regex("""(?i)@namespace\s+[^;]*;""")
    private val quoted = Regex(""""((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'""")

    /** Removes outside references from a stylesheet; local `url()` values and `@namespace` rules are kept. */
    fun css(input: String): String {
        if (input.isEmpty()) return input
        var css = unescape(stripComments(input))
        val namespaces = ArrayList<String>()
        css = namespaceRule.replace(css) { namespaces += it.value; "\u0000NS${namespaces.size - 1}\u0000" }
        css = importRule.replace(css) { m ->
            val target = urlFunction.find(m.value)?.let { it.groupValues[1] + it.groupValues[2] + it.groupValues[3] }
                ?: quoted.find(m.value)?.let { it.groupValues[1] + it.groupValues[2] }
                ?: ""
            if (target.isNotBlank() && isLocal(decode(target))) m.value else ""
        }
        css = urlFunction.replace(css) { m ->
            val target = decode(m.groupValues[1] + m.groupValues[2] + m.groupValues[3])
            val t = normalize(target).lowercase()
            if (isLocal(target) || (t.startsWith("data:") && !t.startsWith("data:image/svg") && !t.startsWith("data:text"))) m.value else "url(\"data:,\")"
        }
        css = imageSets(css)
        namespaces.forEachIndexed { i, ns -> css = css.replace("\u0000NS$i\u0000", ns) }
        return if (css == input) input else css
    }

    private fun imageSets(css: String): String {
        val out = StringBuilder()
        var i = 0
        val re = Regex("(?i)image-set\\(")
        while (true) {
            val m = re.find(css, i) ?: break
            out.append(css, i, m.range.last + 1)
            var depth = 1
            var j = m.range.last + 1
            while (j < css.length && depth > 0) {
                when (css[j]) { '(' -> depth++; ')' -> depth-- }
                j++
            }
            val inner = css.substring(m.range.last + 1, (j - 1).coerceAtLeast(m.range.last + 1))
            out.append(quoted.replace(inner) { q -> if (isLocal(decode(q.groupValues[1] + q.groupValues[2]))) q.value else "\"\"" })
            if (depth == 0) out.append(')')
            i = j
        }
        out.append(css, i, css.length)
        return out.toString()
    }

    /** Drops comments outside of strings, so they cannot be used to hide a `url(` or `@import`. */
    private fun stripComments(css: String): String {
        if (!css.contains("/*")) return css
        val out = StringBuilder(css.length)
        var i = 0
        var quote = 0.toChar()
        while (i < css.length) {
            val c = css[i]
            if (quote != 0.toChar()) {
                out.append(c)
                if (c == '\\' && i + 1 < css.length) { out.append(css[i + 1]); i += 2; continue }
                if (c == quote) quote = 0.toChar()
                i++
            } else if (c == '"' || c == '\'') {
                quote = c; out.append(c); i++
            } else if (c == '/' && i + 1 < css.length && css[i + 1] == '*') {
                val end = css.indexOf("*/", i + 2)
                i = if (end < 0) css.length else end + 2
                out.append(' ')
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }

    private val escape = Regex("""\\([0-9a-fA-F]{1,6})[ \t\r\n\u000c]?|\\([^\r\n\u000c0-9a-fA-F])""")
    private const val special = "\"'()\\;{}:,/@"

    /** Fully decodes CSS escapes in a URL value, which is what the browser would request. */
    private fun decode(value: String): String = escape.replace(value) { m ->
        if (m.groupValues[1].isNotEmpty()) {
            val cp = m.groupValues[1].toInt(16)
            if (cp in 1..0x10FFFF && cp !in 0xD800..0xDFFF) String(Character.toChars(cp)) else "\uFFFD"
        } else {
            m.groupValues[2]
        }
    }

    /** Decodes CSS escapes of ordinary characters so that `\75rl(` and `url(` look the same to the checks above. */
    private fun unescape(css: String): String {
        if (!css.contains('\\')) return css
        return escape.replace(css) { m ->
            val ch: String? = if (m.groupValues[1].isNotEmpty()) {
                val cp = m.groupValues[1].toInt(16)
                if (cp in 0x21..0x10FFFF && cp !in 0xD800..0xDFFF) String(Character.toChars(cp)) else null
            } else {
                m.groupValues[2]
            }
            if (ch == null || ch.length == 1 && (ch[0] in special || ch[0] <= ' ')) m.value else ch
        }
    }
}
