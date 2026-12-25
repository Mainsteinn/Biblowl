package dev.mainstein.biblowl

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Small, valid files of every converted format: the starting points for the fuzzers. */
object BookSamples {
    val png: ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 1, 0, 0, 0, 1,
        8, 6, 0, 0, 0, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(), 0, 0, 0, 0x0A, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C.toByte(),
        0x63, 0, 1, 0, 0, 5, 0, 1, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
    )

    val txt = "Chapter 1\n\nIt was a bright cold day.\n\nChapter 2\n\nŞimdi ğ ü ı ö ç.\n".toByteArray()

    val html = """<html><head><title>Doc</title><style>p{color:red}</style></head><body><h1>One</h1><p>a <b>b</b> <a href="#x">c</a></p>
        <h2 id="x">Two</h2><ul><li>i</li></ul><table><tr><td>t</td></tr></table><img src="data:image/png;base64,AAAA"/></body></html>""".toByteArray()

    val fb2 = """<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
        <description><title-info><author><first-name>A</first-name><last-name>B</last-name></author><book-title>T</book-title>
        <sequence name="S" number="2"/><lang>en</lang><coverpage><image l:href="#c"/></coverpage></title-info></description>
        <body><section><title><p>One</p></title><p>Hello <emphasis>there</emphasis> <a l:href="#n1">1</a></p><image l:href="#c"/>
        <section><title><p>Inner</p></title><poem><stanza><v>line</v></stanza></poem><cite><p>q</p></cite></section></section></body>
        <body name="notes"><section id="n1"><p>note</p></section></body>
        <binary id="c" content-type="image/png">${java.util.Base64.getEncoder().encodeToString(png)}</binary></FictionBook>""".toByteArray()

    val rtf = """{\rtf1\ansi\ansicpg1254\deff0{\fonttbl{\f0 Times;}}{\info{\title T}{\author A}}
        {\pard\b Heading\b0\par}\pard Text with \'fe\'f0 and \u351? and {\i italic}.\par{\*\ignored x}\page Next\par}""".toByteArray()

    val docx: ByteArray = zip(
        "[Content_Types].xml" to """<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"/>""",
        "docProps/core.xml" to """<?xml version="1.0"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>T</dc:title><dc:creator>A</dc:creator></cp:coreProperties>""",
        "word/_rels/document.xml.rels" to """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Target="media/a.png" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image"/></Relationships>""",
        "word/document.xml" to """<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body>
            <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>One</w:t></w:r></w:p>
            <w:p><w:r><w:rPr><w:b/></w:rPr><w:t>bold</w:t></w:r><w:r><w:rPr><w:i/></w:rPr><w:t xml:space="preserve"> it</w:t></w:r><w:r><w:drawing><a:blip r:embed="r1"/></w:drawing></w:r></w:p>
            <w:tbl><w:tr><w:tc><w:p><w:r><w:t>cell</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>""",
        "word/media/a.png" to png,
    )

    /** A two-record MOBI 6 book (uncompressed UTF-8 text, EXTH metadata and a cover image). */
    val mobi: ByteArray = run {
        val text = """<html><body><h1>Chapter</h1><p>Hello <b>world</b> <a filepos="0000">x</a></p><img recindex="1"/><mbp:pagebreak/><h2>Two</h2><p>More</p></body></html>""".toByteArray()
        val exth = ByteArrayOutputStream().apply {
            fun rec(type: Int, data: ByteArray) { write(ByteBuffer.allocate(8).putInt(type).putInt(8 + data.size).array()); write(data) }
            rec(100, "Author".toByteArray()); rec(503, "Title".toByteArray()); rec(524, "en".toByteArray())
            rec(201, ByteBuffer.allocate(4).putInt(0).array())
        }.toByteArray()
        val headerLen = 0xE8
        val name = "Full name".toByteArray()
        val r0 = ByteBuffer.allocate(16 + headerLen + 12 + exth.size + name.size + 4)
        r0.putShort(1).putShort(0).putInt(text.size).putShort(1).putShort(4096).putShort(0).putShort(0)
        val m = 16
        r0.position(m); r0.put("MOBI".toByteArray()); r0.putInt(headerLen).putInt(2).putInt(65001)
        r0.putInt(m + 20, 6) // version
        val nameOff = 16 + headerLen + 12 + exth.size
        r0.putInt(84, nameOff).putInt(88, name.size)
        r0.putInt(108, 2) // first image record
        r0.putInt(128, 0x40) // EXTH present
        r0.putShort(0xF2, 0) // no trailing entries
        r0.position(16 + headerLen); r0.put("EXTH".toByteArray()); r0.putInt(12 + exth.size).putInt(4); r0.put(exth); r0.put(name)
        val records = listOf(r0.array(), text, png)
        val head = 78 + records.size * 8 + 2
        val out = ByteBuffer.allocate(head + records.sumOf { it.size })
        out.put("sample".toByteArray()); out.position(60); out.put("BOOKMOBI".toByteArray()); out.putShort(76, records.size.toShort())
        var off = head
        records.forEachIndexed { i, r -> out.putInt(78 + i * 8, off); out.putInt(82 + i * 8, i); off += r.size }
        out.position(head); records.forEach { out.put(it) }
        out.array()
    }

    val xhtml = """<?xml version="1.0" encoding="utf-8"?><!DOCTYPE html><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xmlns:xlink="http://www.w3.org/1999/xlink">
        <head><title>t</title><link rel="stylesheet" href="s.css"/><style>@import url(x.css); p{background:url(i.png)}</style></head>
        <body><p style="color:red" onclick="x()">Hi</p><script>alert(1)</script><a href="https://example.org/">l</a><img src="i.png"/>
        <svg xmlns="http://www.w3.org/2000/svg"><a xlink:href="#x"><text>s</text></a><image xlink:href="i.png"/></svg></body></html>""".toByteArray()

    val css = """@namespace epub "http://www.idpf.org/2007/ops"; @import "a.css"; @font-face{src:url("f.otf")} p{background:url(i.png) image-set("a.png" 1x)} /* c */ a::after{content:"\75 rl("}""".toByteArray()

    private fun zip(vararg files: Pair<String, Any>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((n, c) in files) { z.putNextEntry(ZipEntry(n)); z.write(if (c is ByteArray) c else (c as String).toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }
}
