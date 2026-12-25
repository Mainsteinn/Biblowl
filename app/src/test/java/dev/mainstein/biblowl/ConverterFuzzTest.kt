package dev.mainstein.biblowl

import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Feeds every converter and the page sanitizer thousands of broken versions of a valid file: cut short, bit-flipped,
 * spliced, with bytes repeated into deep nesting. A quick pass runs with the unit tests; -PfuzzIterations=N runs
 * longer, and the Jazzer test explores further by coverage.
 */
class ConverterFuzzTest {
    private val iterations = System.getProperty("fuzz.iterations")?.toIntOrNull()?.takeIf { it > 0 } ?: 300

    @Test fun mobi() = fuzz(BookFuzzer.Target.MOBI)
    @Test fun fb2() = fuzz(BookFuzzer.Target.FB2)
    @Test fun txt() = fuzz(BookFuzzer.Target.TXT)
    @Test fun html() = fuzz(BookFuzzer.Target.HTML)
    @Test fun docx() = fuzz(BookFuzzer.Target.DOCX)
    @Test fun rtf() = fuzz(BookFuzzer.Target.RTF)
    @Test fun xhtmlPage() = fuzz(BookFuzzer.Target.XHTML)
    @Test fun htmlPage() = fuzz(BookFuzzer.Target.PAGE)
    @Test fun css() = fuzz(BookFuzzer.Target.CSS)

    /** The starting files must be good books, or the fuzzer would only ever test the first check. */
    @Test fun seedsAreValidBooks() {
        val books = mapOf(
            "mobi" to dev.mainstein.biblowl.convert.Mobi(BookSamples.mobi).convert("b.mobi"),
            "fb2" to dev.mainstein.biblowl.convert.Fb2.convert(BookSamples.fb2),
            "txt" to dev.mainstein.biblowl.convert.Txt.convert(BookSamples.txt, "b.txt"),
            "html" to dev.mainstein.biblowl.convert.Html.convert(BookSamples.html, "b.html"),
            "docx" to dev.mainstein.biblowl.convert.Docx.convert(BookSamples.docx, "b.docx"),
            "rtf" to dev.mainstein.biblowl.convert.Rtf.convert(BookSamples.rtf, "b.rtf"),
        )
        for ((name, b) in books) {
            assertTrue("$name has no chapters", b.chapters.isNotEmpty())
            assertTrue("$name lost its text", b.chapters.joinToString { it.html }.length > 10)
        }
        assertTrue(books.getValue("mobi").title == "Title" && books.getValue("mobi").author == "Author")
        assertTrue("mobi cover", books.getValue("mobi").coverImage != null)
        assertTrue("docx image", books.getValue("docx").images.isNotEmpty())
        assertTrue("fb2 cover", books.getValue("fb2").coverImage != null)
    }

    /** Deep nesting and long runs are where parsers written by hand usually fail. */
    @Test fun deepNesting() {
        val deep = "<div>".repeat(20_000) + "x" + "</div>".repeat(20_000)
        for (t in listOf(BookFuzzer.Target.HTML, BookFuzzer.Target.XHTML, BookFuzzer.Target.PAGE)) BookFuzzer.run(t, deep.toByteArray())
        BookFuzzer.run(BookFuzzer.Target.FB2, ("<FictionBook><body>" + "<section>".repeat(20_000) + "<p>x</p>" + "</section>".repeat(20_000) + "</body></FictionBook>").toByteArray())
        BookFuzzer.run(BookFuzzer.Target.RTF, ("{\\rtf1 " + "{".repeat(50_000) + "x" + "}".repeat(50_000) + "}").toByteArray())
        BookFuzzer.run(BookFuzzer.Target.CSS, ("p{" + "image-set(".repeat(20_000) + "\"a.png\"" + ")".repeat(20_000) + "}").toByteArray())
    }

    private fun fuzz(target: BookFuzzer.Target) {
        val seed = target.seed()
        val r = Random(target.ordinal * 7919 + iterations)
        BookFuzzer.run(target, seed)
        var slowInput = ByteArray(0)
        val slowest = (1..iterations).maxOf {
            val input = mutate(seed, r)
            val start = System.nanoTime()
            try {
                BookFuzzer.run(target, input)
            } catch (e: Throwable) {
                throw AssertionError("$target failed on input ${input.size} bytes, base64 ${java.util.Base64.getEncoder().encodeToString(input)}", e)
            }
            var took = System.nanoTime() - start
            if (took > LIMIT) {
                // A pause for garbage collection is not the input's fault: time it again on its own.
                System.gc()
                val again = System.nanoTime(); BookFuzzer.run(target, input); took = System.nanoTime() - again
                if (took > LIMIT && slowInput.isEmpty()) slowInput = input
            }
            took
        }
        assertTrue("$target took ${slowest / 1_000_000} ms on input ${java.util.Base64.getEncoder().encodeToString(slowInput)}", slowest < LIMIT)
    }

    private fun mutate(seed: ByteArray, r: Random): ByteArray {
        var b = seed.copyOf()
        repeat(1 + r.nextInt(6)) {
            if (b.isEmpty()) b = byteArrayOf(0)
            b = when (r.nextInt(8)) {
                0 -> b.copyOf(r.nextInt(b.size + 1))
                1 -> b.also { val i = r.nextInt(it.size); it[i] = (it[i].toInt() xor (1 shl r.nextInt(8))).toByte() }
                2 -> b.also { it[r.nextInt(it.size)] = INTERESTING[r.nextInt(INTERESTING.size)] }
                3 -> { val i = r.nextInt(b.size); val n = r.nextInt(1, minOf(64, b.size - i) + 1); b.copyOfRange(0, i) + b.copyOfRange(i, i + n).let { c -> ByteArray(c.size * (2 + r.nextInt(30))) { c[it % c.size] } } + b.copyOfRange(i, b.size) }
                4 -> { val i = r.nextInt(b.size); val j = r.nextInt(i, b.size + 1); b.copyOfRange(0, i) + b.copyOfRange(j, b.size) }
                5 -> { val i = r.nextInt(b.size); b.copyOfRange(0, i) + r.nextBytes(r.nextInt(1, 16)) + b.copyOfRange(i, b.size) }
                6 -> { val i = r.nextInt(b.size); val j = r.nextInt(b.size); b.copyOfRange(0, i) + b.copyOfRange(j, b.size) }
                else -> b.also { if (it.size >= 4) { val i = r.nextInt(it.size - 3); val v = INT_EDGES[r.nextInt(INT_EDGES.size)]; for (k in 0..3) it[i + k] = (v ushr (24 - 8 * k)).toByte() } }
            }
        }
        return b
    }

    private companion object {
        const val LIMIT = 5_000_000_000L
        val INTERESTING = byteArrayOf(0, 1, 0x7F, 0x80.toByte(), 0xFF.toByte(), '<'.code.toByte(), '>'.code.toByte(), '{'.code.toByte(), '}'.code.toByte(), '\\'.code.toByte(), '"'.code.toByte(), '&'.code.toByte())
        val INT_EDGES = intArrayOf(0, 1, -1, Int.MAX_VALUE, Int.MIN_VALUE, 0xFFFF, 0x10000, 65001, 17480, 0x7FFFFFF0)
    }
}
