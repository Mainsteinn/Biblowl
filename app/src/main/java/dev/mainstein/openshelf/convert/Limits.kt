package dev.mainstein.openshelf.convert

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Caps on how much an archive may expand to, so a hostile file cannot exhaust memory. */
object Limits {
    const val ENTRY = 128L * 1024 * 1024
    const val TOTAL = 512L * 1024 * 1024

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
}
