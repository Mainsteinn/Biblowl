package dev.mainstein.openshelf

import dev.mainstein.openshelf.convert.Docx
import dev.mainstein.openshelf.convert.EpubBook
import dev.mainstein.openshelf.convert.Fb2
import dev.mainstein.openshelf.convert.Html
import dev.mainstein.openshelf.convert.Rtf
import dev.mainstein.openshelf.convert.Txt
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConvertTest {

    private fun entries(book: EpubBook): Map<String, String> {
        val out = ByteArrayOutputStream()
        book.write(out)
        val map = LinkedHashMap<String, String>()
        ZipInputStream(out.toByteArray().inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                map[e.name] = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        return map
    }

    private fun text(book: EpubBook) = book.chapters.joinToString("\n") { it.html }

    @Test fun epubIsWellFormed() {
        val b = EpubBook(title = "T & <T>", author = "A")
        b.chapters += EpubBook.Chapter("One", "<p>Hello</p>")
        val e = entries(b)
        assertEquals("mimetype", e.keys.first())
        assertEquals("application/epub+zip", e["mimetype"])
        assertTrue(e.keys.containsAll(listOf("META-INF/container.xml", "OEBPS/content.opf", "OEBPS/nav.xhtml", "OEBPS/c0.xhtml")))
        assertTrue(e["OEBPS/content.opf"]!!.contains("T &amp; &lt;T&gt;"))
        e.filterKeys { it.endsWith(".xhtml") || it.endsWith(".opf") || it.endsWith(".ncx") }.values.forEach {
            javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it.byteInputStream())
        }
    }

    @Test fun txtFindsChaptersAndTurkishEncoding() {
        val src = "Chapter 1\n\nİlk paragraf şöyle.\n\nChapter 2\n\nİkinci ğ ü.\n"
        val b = Txt.convert(src.toByteArray(charset("windows-1254")), "Kitap.txt")
        assertEquals(2, b.chapters.size)
        assertTrue(text(b).contains("şöyle"))
        assertEquals("Kitap", b.title)
    }

    @Test fun htmlIsCleaned() {
        val html = "<html><head><title>Doc</title></head><body><h1>A</h1><p>x</p><h1>B</h1><p>y<script>bad()</script></p></body></html>"
        val b = Html.convert(html.toByteArray(), "doc.html")
        assertEquals("Doc", b.title)
        assertTrue(text(b).contains("<h1>B</h1>"))
        assertTrue(!text(b).contains("bad()"))
    }

    @Test fun fb2ReadsMetadataAndSections() {
        val fb2 = """<?xml version="1.0" encoding="UTF-8"?>
<FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0"><description><title-info>
<author><first-name>Lev</first-name><last-name>Tolstoy</last-name></author><book-title>War</book-title><lang>ru</lang>
</title-info></description><body><section><title><p>Part One</p></title><p>Well, Prince.</p></section>
<section><title><p>Part Two</p></title><p>Second.</p></section></body></FictionBook>"""
        val b = Fb2.convert(fb2.toByteArray())
        assertEquals("War", b.title)
        assertEquals("Lev Tolstoy", b.author)
        assertEquals(2, b.chapters.size)
        assertTrue(text(b).contains("Well, Prince."))
    }

    @Test fun rtfDecodesTextAndEscapes() {
        val rtf = """{\rtf1\ansi\ansicpg1254{\info{\title Deneme}{\author Yazar}}\b Kal\'fdn\b0  metin \u351?ey.\par Yeni sat\'fdr.}"""
        val b = Rtf.convert(rtf.toByteArray(), "x.rtf")
        assertEquals("Deneme", b.title)
        val t = text(b)
        assertTrue(t, t.contains("Kalın") && t.contains("şey") && t.contains("Yeni satır"))
    }

    @Test fun docxReadsHeadingsAndFormatting() {
        val doc = """<?xml version="1.0" encoding="UTF-8"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Intro</w:t></w:r></w:p>
<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Bold</w:t></w:r><w:r><w:t xml:space="preserve"> plain</w:t></w:r></w:p>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Next</w:t></w:r></w:p><w:p><w:r><w:t>More</w:t></w:r></w:p>
</w:body></w:document>"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("word/document.xml")); z.write(doc.toByteArray()); z.closeEntry()
        }
        val b = Docx.convert(out.toByteArray(), "Report.docx")
        assertEquals(2, b.chapters.size)
        assertTrue(text(b).contains("<b>Bold</b>") || text(b).contains("<strong>Bold</strong>"))
    }
}
