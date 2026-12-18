package dev.mainstein.openshelf.reader

import android.graphics.Bitmap
import java.io.Closeable
import java.io.File

/** A DjVu document opened through DjVuLibre. Calls are serialized; DjVuLibre is not re-entrant per document. */
class Djvu private constructor(private var handle: Long) : Closeable {

    class OutlineItem(val title: String, val page: Int, val depth: Int)

    val pageCount: Int = nativePageCount(handle)

    @Synchronized
    fun pageSize(page: Int): Pair<Int, Int> {
        val info = nativePageInfo(handle, page) ?: return 1000 to 1400
        return info[0] to info[1]
    }

    /** Renders the page scaled to fullW×fullH; the bitmap receives the part starting at (x, y). */
    @Synchronized
    fun render(page: Int, bitmap: Bitmap, fullW: Int, fullH: Int, x: Int = 0, y: Int = 0): Boolean =
        handle != 0L && nativeRender(handle, page, bitmap, fullW, fullH, x, y)

    fun renderPage(page: Int, width: Int): Bitmap {
        val (w, h) = pageSize(page)
        // Page sizes come from the file; keep the bitmap sane whatever they claim.
        val height = (width.toLong() * h / w.coerceAtLeast(1)).toInt().coerceIn(1, width * 4)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        render(page, bmp, width, height)
        return bmp
    }

    @Synchronized
    fun text(page: Int): String = if (handle == 0L) "" else nativePageText(handle, page)

    @Synchronized
    fun outline(): List<OutlineItem> {
        if (handle == 0L) return emptyList()
        val pairs = IntArray(4096)
        val titles = nativeOutline(handle, pairs)
        return titles.mapIndexed { i, t -> OutlineItem(t, pairs.getOrElse(i * 2) { 0 }, pairs.getOrElse(i * 2 + 1) { 0 }) }
            .filter { it.page >= 0 }
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0
    }

    companion object {
        init { System.loadLibrary("shelfdjvu") }

        fun open(file: File): Djvu? = nativeOpen(file.absolutePath).takeIf { it != 0L }?.let { Djvu(it) }

        @JvmStatic private external fun nativeOpen(path: String): Long
        @JvmStatic private external fun nativeClose(handle: Long)
        @JvmStatic private external fun nativePageCount(handle: Long): Int
        @JvmStatic private external fun nativePageInfo(handle: Long, page: Int): IntArray?
        @JvmStatic private external fun nativeRender(handle: Long, page: Int, bitmap: Bitmap, fullW: Int, fullH: Int, x: Int, y: Int): Boolean
        @JvmStatic private external fun nativePageText(handle: Long, page: Int): String
        @JvmStatic private external fun nativeOutline(handle: Long, out: IntArray): Array<String>
    }
}
