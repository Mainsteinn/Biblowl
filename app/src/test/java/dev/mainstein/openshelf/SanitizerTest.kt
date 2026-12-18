package dev.mainstein.openshelf

import dev.mainstein.openshelf.reader.Sanitizer
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SanitizerTest {
    private fun xhtml(body: String, head: String = "") = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xmlns:xlink="http://www.w3.org/1999/xlink">
<head><title>t</title>$head</head><body>$body</body></html>"""

    private fun clean(body: String, head: String = "") =
        Sanitizer.markup(xhtml(body, head).toByteArray(), xml = true).toString(Charsets.UTF_8)

    @Test fun removesScriptsAndHandlers() {
        val out = clean(
            """<p onclick="steal()" class="x">Hi</p><script>alert(1)</script><svg:svg xmlns:svg="http://www.w3.org/2000/svg"><svg:script>x()</svg:script>
            <svg:a xlink:href="javascript:alert(1)">a</svg:a><svg:set attributeName="href" to="javascript:x()"/></svg:svg>
            <iframe src="evil.html"></iframe><embed src="x.swf"/><object data="x.svg"><p>fallback</p></object><base href="https://evil.example/"/>""",
        )
        assertFalse(out.contains("script", ignoreCase = true) && out.contains("alert"))
        assertFalse(out.contains("onclick"))
        assertFalse(out.contains("javascript:"))
        assertFalse(out.contains("<iframe"))
        assertFalse(out.contains("<embed"))
        assertFalse(out.contains("<object"))
        assertFalse(out.contains("<base"))
        assertFalse(out.contains("svg:set"))
        assertTrue(out.contains("fallback"))
        assertTrue(out.contains("class=\"x\""))
    }

    @Test fun removesRemoteReferencesButKeepsBookContent() {
        val out = clean(
            """<img src="https://tracker.example/p.gif"/><img src="images/a.png" srcset="//cdn.example/a.png 2x"/>
            <img src="  java&#x09;script:alert(1)"/><a href="https://example.org/">web</a><a href="chapter2.xhtml#s">next</a>
            <a href="intent://x#Intent;end">app</a><video poster="http://x/p.jpg" src="media/v.mp4"/><img src="data:image/png;base64,AAAA"/>""",
            head = """<link rel="stylesheet" href="https://fonts.example/f.css"/><link rel="stylesheet" href="../css/book.css"/>
            <link rel="prefetch" href="next.xhtml"/><meta http-equiv="refresh" content="0;url=https://evil.example"/>""",
        )
        assertFalse(out.contains("tracker.example"))
        assertFalse(out.contains("cdn.example"))
        assertFalse(out.contains("fonts.example"))
        assertFalse(out.contains("evil.example"))
        assertFalse(out.contains("intent:"))
        assertFalse(out.contains("http://x/"))
        assertFalse(out.contains("prefetch"))
        assertTrue(out.contains("images/a.png"))
        assertTrue(out.contains("https://example.org/"))
        assertTrue(out.contains("chapter2.xhtml#s"))
        assertTrue(out.contains("../css/book.css"))
        assertTrue(out.contains("media/v.mp4"))
        assertTrue(out.contains("data:image/png;base64,AAAA"))
    }

    @Test fun addsContentSecurityPolicyAndStaysWellFormed() {
        val out = clean("<p>Ünicode &amp; text</p>")
        assertTrue(out.contains("Content-Security-Policy"))
        assertTrue(out.contains("connect-src 'none'"))
        val doc = Jsoup.parse(out, "", Parser.xmlParser())
        assertEquals("Ünicode & text", doc.select("p").text())
        assertTrue(out.startsWith("<?xml"))
    }

    @Test fun cleansStylesheets() {
        val css = """
            @namespace epub "http://www.idpf.org/2007/ops";
            @namespace url(http://www.w3.org/1999/xhtml);
            @import url("https://evil.example/a.css");
            @import "local.css";
            @font-face { font-family: F; src: url(../fonts/f.woff2) format("woff2"), url(https://fonts.example/f.woff2); }
            p { background: url(/**/"http://evil.example/1.png"); }
            q { background: \75rl(http\3a //evil.example/2.png); }
            r { background: url(\2f\2f evil.example/3.png); }
            s { background-image: image-set("https://evil.example/4.png" 1x, "img/ok.png" 2x); }
            t { background: url('data:font/woff2;base64,AAAA'); }
            u { background: url(javascript:alert(1)); }
        """.trimIndent()
        val out = Sanitizer.css(css)
        assertFalse(out, out.contains("evil.example"))
        assertFalse(out, out.contains("fonts.example"))
        assertFalse(out, out.contains("javascript"))
        assertTrue(out.contains("@namespace epub \"http://www.idpf.org/2007/ops\";"))
        assertTrue(out.contains("@namespace url(http://www.w3.org/1999/xhtml);"))
        assertTrue(out.contains("@import \"local.css\""))
        assertTrue(out.contains("url(../fonts/f.woff2)"))
        assertTrue(out.contains("\"img/ok.png\""))
        assertTrue(out.contains("data:font/woff2;base64,AAAA"))
    }

    @Test fun cleansInlineAndEmbeddedStyles() {
        val out = clean(
            """<p style="background:url(https://evil.example/x.png)">a</p>""",
            head = """<style>body { background: url("https://evil.example/y.png") } p > a { color: red }</style>""",
        )
        assertFalse(out, out.contains("evil.example"))
        assertTrue(out.contains("color: red"))
    }

    @Test fun cleanCssIsUnchanged() {
        val css = "p { margin: 0 } img { content: url(a.png) }"
        assertEquals(css, Sanitizer.css(css))
    }
}
