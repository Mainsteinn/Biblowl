package dev.mainstein.biblowl

import androidx.test.core.app.ApplicationProvider
import dev.mainstein.biblowl.reader.Publications
import dev.mainstein.biblowl.reader.Sanitizer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.resource.Resource
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A book page as the reader's WebView receives it: our sanitizer first, then Readium's own injection. */
@RunWith(RobolectricTestRunner::class)
class ReaderPageTest {

    /** Every source in the policy must be valid CSP syntax, or the browser drops it and blocks the reader itself. */
    @Test fun policyUsesOnlyValidSources() {
        val host = Regex("^[a-z][a-z0-9+.-]*://(\\*\\.)?[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*(:\\d+)?(/.*)?$")
        val scheme = Regex("^[a-z][a-z0-9+.-]*:$")
        for (directive in Sanitizer.CSP.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
            val sources = directive.split(Regex("\\s+")).drop(1)
            for (s in sources) {
                assertTrue("Invalid source $s in $directive", s.startsWith("'") && s.endsWith("'") || scheme.matches(s) || host.matches(s))
            }
        }
    }

    private fun epub(chapter: String, css: String): File {
        val f = File.createTempFile("book", ".epub")
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("mimetype")); z.write("application/epub+zip".toByteArray())
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()) }
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put("OEBPS/c.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">x</dc:identifier><dc:title>T</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="n" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/><item id="s" href="s.css" media-type="text/css"/></manifest><spine><itemref idref="c1"/></spine></package>""")
            put("OEBPS/nav.xhtml", """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>n</title></head><body><nav epub:type="toc"><ol><li><a href="c1.xhtml">C1</a></li></ol></nav></body></html>""")
            put("OEBPS/c1.xhtml", chapter)
            put("OEBPS/s.css", css)
        }
        return f
    }

    private fun page(file: File, href: String): String = runBlocking {
        val pub = Publications(ApplicationProvider.getApplicationContext()).open(file)
        try {
            val link = pub.readingOrder.first { it.url().toString().endsWith(href) }
            // Readium's injection is internal API; call it the way the navigator does.
            val css = Class.forName("org.readium.r2.navigator.epub.css.ReadiumCss").declaredConstructors
                .first { it.parameterCount == 8 }.apply { isAccessible = true }
                .newInstance(null, null, null, null, null, Url("https://readium_assets/")!!, 31, null)
            val inject = Class.forName("org.readium.r2.navigator.epub.HtmlInjectorKt").declaredMethods.first { it.name == "injectHtml" }
            val res = inject.invoke(null, pub.get(link)!!, pub, link.mediaType!!, css, AbsoluteUrl("https://readium_assets/")!!, false) as Resource
            res.read().getOrNull()!!.toString(Charsets.UTF_8)
        } finally {
            pub.close()
        }
    }

    @Test fun hostilePageIsInertButReaderStillLoads() {
        val book = epub(
            """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:svg="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"><head><title>c</title>
            <link rel="stylesheet" href="s.css"/><link rel="stylesheet" href="https://evil.example/x.css"/><meta http-equiv="refresh" content="0;url=https://evil.example/r"/>
            <script>fetch("https://evil.example/f")</script><style>h1{background:url(\68ttps://evil.example/e.png)}</style></head>
            <body onload="x()"><h1>Hi</h1><img src="https://evil.example/pixel.gif"/><iframe src="https://evil.example/frame"></iframe>
            <svg:svg><svg:image xlink:href="https://evil.example/s.png"/><svg:script>x()</svg:script></svg:svg><a href="javascript:x()">js</a><p>Body text</p></body></html>""",
            css = "body { color: red }",
        )
        val html = page(book, "c1.xhtml")
        assertFalse(html, html.contains("evil.example"))
        assertFalse(html, html.contains("onload"))
        assertFalse(html, html.contains("javascript:"))
        assertTrue(html.contains("Body text"))
        assertTrue(html.contains("s.css"))
        // Readium's own stylesheet and script are still in place, after our policy.
        assertTrue(html.contains("https://readium_assets/readium/readium-css/ReadiumCSS-after.css"))
        assertTrue(html.contains("https://readium_assets/readium/scripts/readium-reflowable.js"))
        assertEquals(1, Regex("Content-Security-Policy").findAll(html).count())
    }

    /**
     * With -PreaderDump=DIR, writes every page of a few converted books as the WebView would get it, plus their
     * stylesheets and images, so a real browser engine can load them (see .github/scripts/reader-check.js).
     */
    @Test fun dumpPagesForBrowser() {
        val dir = System.getProperty("reader.dump").orEmpty()
        org.junit.Assume.assumeTrue(dir.isNotEmpty())
        val books = mapOf(
            "fb2" to dev.mainstein.biblowl.convert.Fb2.convert(BookSamples.fb2),
            "mobi" to dev.mainstein.biblowl.convert.Mobi(BookSamples.mobi).convert("b.mobi"),
            "docx" to dev.mainstein.biblowl.convert.Docx.convert(BookSamples.docx, "b.docx"),
            "html" to dev.mainstein.biblowl.convert.Html.convert(BookSamples.html, "b.html"),
            "txt" to dev.mainstein.biblowl.convert.Txt.convert(BookSamples.txt, "b.txt"),
        ).mapValues { (_, b) -> File.createTempFile("book", ".epub").also { b.write(it) } } + ("hostile" to epub(
            """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>c</title><link rel="stylesheet" href="s.css"/>
            <link rel="stylesheet" href="https://evil.example/x.css"/><script>fetch("https://evil.example/f")</script></head>
            <body onload="x()"><h1>Hi</h1><img src="https://evil.example/pixel.gif"/><p>Body text</p></body></html>""",
            css = "p { color: #123456 }",
        ))
        for ((name, file) in books) runBlocking {
            val pub = Publications(ApplicationProvider.getApplicationContext()).open(file)
            try {
                val out = File(dir, name).apply { mkdirs() }
                for (link in pub.readingOrder + pub.resources) {
                    val href = link.url().toString()
                    val target = File(out, href).apply { parentFile.mkdirs() }
                    if (link in pub.readingOrder) target.writeText(page(file, href)) else target.writeBytes(pub.get(link)!!.read().getOrNull()!!)
                }
                File(out, "pages.txt").writeText(pub.readingOrder.joinToString("\n") { it.url().toString() })
            } finally {
                pub.close()
            }
        }
    }
}
