package dev.mainstein.biblowl.convert

import org.jsoup.Jsoup
import java.nio.ByteBuffer
import java.nio.charset.Charset

/**
 * Kindle books without DRM: MOBI / PRC (MOBI 6) and AZW3 / KF8, including files that carry
 * both. Text records are decompressed (PalmDOC or HUFF/CDIC), images and the cover are taken
 * from the image records and the HTML is split into chapters at page breaks / KF8 parts.
 */
class Mobi(private val data: ByteArray) {

    class DrmException : Exception("This book is protected with DRM and cannot be opened.")

    private val recordOffsets: IntArray

    init {
        require(data.size > 78 && String(data, 60, 8, Charsets.ISO_8859_1).let { it == "BOOKMOBI" || it == "TEXtREAd" }) { "Not a Kindle book" }
        val n = u16(76)
        recordOffsets = IntArray(n) { u32(78 + it * 8) }
    }

    private fun u8(o: Int) = data[o].toInt() and 0xFF
    private fun u16(o: Int) = (u8(o) shl 8) or u8(o + 1)
    private fun u32(o: Int) = (u8(o) shl 24) or (u8(o + 1) shl 16) or (u8(o + 2) shl 8) or u8(o + 3)
    private fun record(i: Int): ByteArray {
        // Offsets come from the file: copyOfRange would pad a range past the end with zeros, up to gigabytes.
        val start = recordOffsets[i]
        val end = (if (i + 1 < recordOffsets.size) recordOffsets[i + 1] else data.size).coerceAtMost(data.size)
        if (start < 0 || start > end) throw java.io.IOException("Broken record table")
        return data.copyOfRange(start, end)
    }

    private class Header(
        val base: Int, // record index of this header (0, or the KF8 boundary + 1)
        val compression: Int,
        val textLength: Int,
        val textRecords: Int,
        val encoding: Charset,
        val firstImage: Int,
        val extraFlags: Int,
        val version: Int,
        val fdst: Int,
        val exth: Map<Int, List<ByteArray>>,
        val fullName: String,
        val huffRecord: Int,
        val huffCount: Int,
    )

    private fun header(base: Int): Header {
        val r = record(base)
        fun r16(o: Int) = ((r[o].toInt() and 0xFF) shl 8) or (r[o + 1].toInt() and 0xFF)
        fun r32(o: Int) = if (o + 4 > r.size) -1 else (r16(o) shl 16) or r16(o + 2)
        val compression = r16(0)
        val encrypted = r16(12)
        if (encrypted != 0) throw DrmException()
        val isMobi = r.size > 20 && String(r, 16, 4, Charsets.ISO_8859_1) == "MOBI"
        val headerLen = if (isMobi) r32(20) else 0
        val encoding = if (isMobi && r32(28) == 65001) Charsets.UTF_8 else Charset.forName("windows-1252")
        val exth = HashMap<Int, MutableList<ByteArray>>()
        var fullName = ""
        if (isMobi) {
            if (r32(128) and 0x40 != 0) {
                var o = 16 + headerLen
                if (o + 12 <= r.size && String(r, o, 4, Charsets.ISO_8859_1) == "EXTH") {
                    // The count comes from the file: stop at the first entry that doesn't fit instead of skipping
                    // ahead up to two billion times.
                    val count = r32(o + 8).coerceIn(0, 4096)
                    o += 12
                    for (k in 0 until count) {
                        if (o + 8 > r.size) break
                        val type = r32(o); val len = r32(o + 4)
                        if (len < 8 || o + len > r.size || o + len < o) break
                        exth.getOrPut(type) { mutableListOf() } += r.copyOfRange(o + 8, o + len)
                        o += len
                    }
                }
            }
            val nameOff = r32(84); val nameLen = r32(88)
            if (nameOff > 0 && nameLen in 0..1024 && nameOff + nameLen <= r.size) fullName = String(r, nameOff, nameLen, encoding)
        }
        return Header(
            base = base,
            compression = compression,
            textLength = r32(4),
            textRecords = r16(8),
            encoding = encoding,
            firstImage = if (isMobi) r32(108) else -1,
            extraFlags = if (isMobi && headerLen >= 0xE4) r16(0xF2) else 0,
            version = if (isMobi) r32(36) else 0,
            fdst = if (isMobi && headerLen >= 0xC4) r32(0xC0) else -1,
            exth = exth,
            fullName = fullName,
            huffRecord = if (isMobi) r32(112) else 0,
            huffCount = if (isMobi) r32(116) else 0,
        )
    }

    fun convert(name: String): EpubBook {
        val first = header(0)
        // Combined MOBI 6 + KF8 files point at the KF8 half with EXTH 121; prefer it.
        val boundary = first.exth[121]?.firstOrNull()?.let { ByteBuffer.wrap(it).int }
        val h = if (boundary != null && boundary > 0 && boundary < recordOffsets.size) runCatching { header(boundary) }.getOrDefault(first) else first
        val kf8 = h.version >= 8

        val book = EpubBook()
        fun exthText(t: Int) = (h.exth[t] ?: first.exth[t])?.map { String(it, h.encoding).trim() }?.filter { it.isNotEmpty() }
        book.title = exthText(503)?.firstOrNull() ?: h.fullName.ifEmpty { first.fullName }.ifEmpty { name.substringBeforeLast('.') }
        book.author = exthText(100)?.joinToString(", ").orEmpty()
        book.description = exthText(103)?.firstOrNull()?.let { Jsoup.parse(it).text() }.orEmpty()
        exthText(524)?.firstOrNull()?.let { book.language = it }

        // Text
        val huff = if (h.compression == 17480) Huff(h) else null
        
        val out = java.io.ByteArrayOutputStream(h.textLength.coerceIn(1024, 4 * 1024 * 1024))
        // Kindle compression shrinks text a few times at most: a small file that unpacks to far more is broken or hostile.
        val textLimit = minOf(Limits.ENTRY, maxOf(1L * 1024 * 1024, data.size * 32L))
        for (i in 1..h.textRecords) {
            val idx = h.base + i
            if (idx >= recordOffsets.size) break
            val rec = stripTrailing(record(idx), h.extraFlags)
            out.write(
                when (h.compression) {
                    1 -> rec
                    2 -> palmDoc(rec)
                    17480 -> huff!!.decompress(rec)
                    else -> error("Unsupported compression ${h.compression}")
                },
            )
            // The header's sizes are not trusted: stop a file that expands without end.
            if (out.size() > textLimit) error("Book text is too large")
        }
        var raw = out.toByteArray()
        if (h.textLength in 1 until raw.size) raw = raw.copyOf(h.textLength)
        // KF8 keeps CSS and other flows after the HTML; FDST says where the HTML ends.
        if (kf8 && h.fdst > 0 && h.base + h.fdst < recordOffsets.size) {
            val f = record(h.base + h.fdst)
            if (f.size >= 20 && String(f, 0, 4, Charsets.ISO_8859_1) == "FDST") {
                val end = ByteBuffer.wrap(f, 16, 4).int
                if (end in 1..raw.size) raw = raw.copyOf(end)
            }
        }
        val html = String(raw, h.encoding)

        // Images, numbered from 1 as the text refers to them.
        val firstImage = if (h.firstImage in 1 until recordOffsets.size) h.firstImage + (if (h === first) 0 else h.base) else -1
        val imagePaths = HashMap<Int, String>()
        fun image(n: Int): String? {
            if (firstImage < 0) return null
            val idx = firstImage + n - 1
            if (idx !in 0 until recordOffsets.size) return null
            return imagePaths.getOrPut(n) {
                val bytes = record(idx)
                if (bytes.size < 8 || !isImage(bytes)) return null
                book.addImage(bytes, "image$n")
            }
        }
        (h.exth[201] ?: first.exth[201])?.firstOrNull()?.let { ByteBuffer.wrap(it).int }?.let { off ->
            image(off + 1)?.let { book.coverImage = it }
        }

        val parts = if (kf8) html.split(Regex("(?i)(?=<html)")) else html.split(Regex("(?i)<mbp:pagebreak\\s*/?>"))
        var count = 0
        for (part in parts) {
            if (part.isBlank()) continue
            val doc = Jsoup.parse(part)
            doc.select("script, style, link, meta").remove()
            for (img in doc.select("img")) {
                val n = img.attr("recindex").toIntOrNull()
                    ?: Regex("kindle:embed:([0-9A-Va-v]{4})").find(img.attr("src"))?.groupValues?.get(1)?.toInt(32)
                val path = n?.let { image(it) }
                if (path != null) {
                    img.attributes().asList().map { it.key }.forEach { img.removeAttr(it) }
                    img.attr("src", path).attr("alt", "")
                } else img.remove()
            }
            for (a in doc.select("a")) {
                val href = a.attr("href")
                if (href.startsWith("http")) a.attributes().asList().map { it.key }.filter { it != "href" }.forEach { a.removeAttr(it) }
                else a.attributes().asList().map { it.key }.forEach { a.removeAttr(it) }
            }
            // Kindle-only tags and attributes would make invalid XHTML.
            doc.select("mbp|nu, mbp|section, guide, reference").unwrap()
            doc.allElements.forEach { el ->
                el.attributes().asList().map { it.key }.filter { it.startsWith("aid") || it == "filepos" || it.contains(':') }
                    .forEach { el.removeAttr(it) }
                if (el.tagName().contains(':')) el.tagName("span")
                if (el.tagName() == "font") el.tagName("span")
            }
            val body = doc.body()
            if (body.text().isBlank() && body.select("img").isEmpty()) continue
            count++
            val title = body.selectFirst("h1, h2, h3")?.text()?.take(80) ?: "${count}"
            book.chapters += EpubBook.Chapter(title, body.html())
        }
        if (book.coverImage != null && book.chapters.firstOrNull()?.html?.contains(book.coverImage!!) != true) {
            book.chapters.add(0, EpubBook.Chapter("Cover", "<div class=\"cover\"><img src=\"${book.coverImage}\" alt=\"\"/></div>"))
        }
        return book
    }

    private fun isImage(b: ByteArray) = EpubBook.imageType(b).let { t ->
        (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) || (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) ||
            (b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte()) || t == "image/bmp"
    }

    /** Removes the trailing entries described by the MOBI "extra data flags". */
    private fun stripTrailing(rec: ByteArray, flags: Int): ByteArray {
        var size = rec.size
        var f = flags shr 1
        while (f != 0) {
            if (f and 1 != 0 && size > 0) {
                // Backward-encoded variable-width integer at the end of the record.
                var v = 0; var shift = 0; var p = size - 1
                while (p >= 0) {
                    val b = rec[p].toInt() and 0xFF
                    v = v or ((b and 0x7F) shl shift)
                    shift += 7
                    if (b and 0x80 != 0 || shift > 28) break
                    p--
                }
                size -= v.coerceIn(0, size)
            }
            f = f shr 1
        }
        if (flags and 1 != 0 && size > 0) size -= ((rec[size - 1].toInt() and 3) + 1).coerceAtMost(size)
        return if (size == rec.size) rec else rec.copyOf(size)
    }

    private inner class Huff(h: Header) {
        private val dict1 = LongArray(256)
        private val mincode = LongArray(33)
        private val maxcode = LongArray(33)
        private val dicts = mutableListOf<ByteArray>()
        private val dictOffsets = mutableListOf<Int>()

        init {
            val huff = record(h.base + h.huffRecord)
            require(String(huff, 0, 4, Charsets.ISO_8859_1) == "HUFF") { "Bad HUFF record" }
            val bb = ByteBuffer.wrap(huff)
            val off1 = bb.getInt(8); val off2 = bb.getInt(12)
            for (i in 0 until 256) dict1[i] = bb.getInt(off1 + i * 4).toLong() and 0xFFFFFFFFL
            for (i in 0 until 32) {
                mincode[i + 1] = bb.getInt(off2 + i * 8).toLong() and 0xFFFFFFFFL
                maxcode[i + 1] = bb.getInt(off2 + i * 8 + 4).toLong() and 0xFFFFFFFFL
            }
            for (i in 1 until h.huffCount) {
                val cdic = record(h.base + h.huffRecord + i)
                dicts += cdic
            }
        }

        private val entries: List<Pair<ByteArray, Int>> by lazy {
            // Each CDIC record holds up to 2^bits entries: (offset table, then entries).
            val list = mutableListOf<Pair<ByteArray, Int>>()
            for (cdic in dicts) {
                val bb = ByteBuffer.wrap(cdic)
                val phrases = bb.getInt(8); val bits = bb.getInt(12)
                val n = minOf(1 shl bits, phrases - list.size)
                for (j in 0 until n) {
                    val off = bb.getShort(16 + j * 2).toInt() and 0xFFFF
                    list += cdic to (16 + off)
                }
            }
            list
        }
        private val cache = HashMap<Int, ByteArray>()

        fun decompress(input: ByteArray): ByteArray = unpack(input, 0)

        private fun unpack(input: ByteArray, depth: Int): ByteArray {
            require(depth < 32) { "HUFF recursion too deep" }
            val out = java.io.ByteArrayOutputStream(input.size * 3)
            var bitsLeft = input.size * 8
            val padded = input + ByteArray(8)
            var pos = 0
            var x = readLong(padded, 0)
            var n = 32
            while (true) {
                if (n <= 0) {
                    pos += 4
                    x = readLong(padded, pos)
                    n += 32
                }
                val code = (x ushr n) and 0xFFFFFFFFL
                var t = dict1[(code ushr 24).toInt()]
                var codelen = (t and 0x1F).toInt()
                var maxc = t ushr 8
                if (t and 0x80 == 0L) {
                    while (code < mincode[codelen]) codelen++
                    maxc = maxcode[codelen]
                }
                // A zero or oversized code length would loop forever or read past the tables.
                if (codelen !in 1..32) error("Bad HUFF code")
                n -= codelen
                bitsLeft -= codelen
                if (bitsLeft < 0) break
                val r = ((maxc - code) ushr (32 - codelen)).toInt()
                val bytes = cache[r] ?: run {
                    val (rec, off) = entries[r]
                    val len = ByteBuffer.wrap(rec).getShort(off).toInt() and 0xFFFF
                    val end = off + 2 + (len and 0x7FFF)
                    if (end > rec.size) error("Bad HUFF dictionary")
                    val raw = rec.copyOfRange(off + 2, end)
                    val v = if (len and 0x8000 != 0) raw else unpack(raw, depth + 1)
                    cache[r] = v
                    v
                }
                out.write(bytes)
                if (out.size() > MAX_RECORD) error("HUFF record expands too much")
            }
            return out.toByteArray()
        }

        private fun readLong(b: ByteArray, p: Int): Long {
            var v = 0L
            for (k in 0 until 8) v = (v shl 8) or (b.getOrElse(p + k) { 0 }.toLong() and 0xFF)
            return v
        }
    }

    companion object {
        /** A text record holds about 4 KB; nested dictionary phrases must not blow it up beyond this. */
        private const val MAX_RECORD = 1 shl 20

        fun palmDoc(src: ByteArray): ByteArray {
            var out = ByteArray(maxOf(4096, src.size * 2))
            var n = 0
            fun ensure(k: Int) { if (n + k > out.size) out = out.copyOf(maxOf(out.size * 2, n + k)) }
            var i = 0
            while (i < src.size) {
                val c = src[i++].toInt() and 0xFF
                when {
                    c == 0 || c in 9..0x7F -> { ensure(1); out[n++] = c.toByte() }
                    c in 1..8 -> { ensure(c); repeat(c) { if (i < src.size) out[n++] = src[i++] } }
                    c >= 0xC0 -> { ensure(2); out[n++] = ' '.code.toByte(); out[n++] = (c xor 0x80).toByte() }
                    else -> {
                        if (i >= src.size) break
                        val pair = (c shl 8) or (src[i++].toInt() and 0xFF)
                        val dist = (pair shr 3) and 0x7FF
                        val len = (pair and 7) + 3
                        ensure(len)
                        if (dist in 1..n) repeat(len) { out[n] = out[n - dist]; n++ }
                    }
                }
            }
            return out.copyOf(n)
        }
    }
}
