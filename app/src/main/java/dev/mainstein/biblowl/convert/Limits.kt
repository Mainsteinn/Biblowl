package dev.mainstein.biblowl.convert

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Caps on how much an archive may expand to, so a hostile file cannot exhaust memory. */
object Limits {
    const val ENTRY = 128L * 1024 * 1024
    const val TOTAL = 512L * 1024 * 1024
    /** Largest single book file accepted (imports and downloads). */
    const val FILE = 2L * 1024 * 1024 * 1024

    /** Copies at most [max] bytes; fails instead of filling the disk. */
    fun copy(input: InputStream, out: java.io.OutputStream, max: Long): Long {
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            n += r
            if (n > max) throw IOException("File is too large")
            out.write(buf, 0, r)
        }
        return n
    }

    fun read(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var n = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            n += r
            if (n > max) throw IOException("File is too large")
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    /** A memory buffer that refuses to grow past [max] bytes, for decoders that trust a size given in the file. */
    class CappedBuffer(private val max: Long) : ByteArrayOutputStream() {
        override fun write(b: Int) { check(1); super.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { check(len); super.write(b, off, len) }
        private fun check(more: Int) { if (size().toLong() + more > max) throw IOException("File is too large") }
    }
}
