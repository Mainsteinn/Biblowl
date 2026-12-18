package dev.mainstein.openshelf.sandbox

import android.graphics.Bitmap

/** DjVuLibre, loaded only in the isolated renderer process. */
internal class DjvuNative private constructor(private var handle: Long) : NativeDoc {
    override val pageCount: Int = nativePageCount(handle)

    override fun sizes(): IntArray {
        val out = IntArray(pageCount * 2)
        for (i in 0 until pageCount) {
            val info = nativePageInfo(handle, i)
            out[i * 2] = info?.getOrNull(0)?.takeIf { it > 0 } ?: 1000
            out[i * 2 + 1] = info?.getOrNull(1)?.takeIf { it > 0 } ?: 1400
        }
        return out
    }

    override fun render(page: Int, bitmap: Bitmap) = nativeRender(handle, page, bitmap, bitmap.width, bitmap.height, 0, 0)

    override fun text(page: Int): String = nativePageText(handle, page)

    override fun outline(targets: IntArray): Array<String> = nativeOutline(handle, targets)

    override fun meta(key: String) = ""

    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0
    }

    companion object {
        init { System.loadLibrary("shelfdjvu") }

        /** Takes ownership of [fd]. */
        fun open(fd: Int): DjvuNative? = nativeOpen(fd).takeIf { it != 0L }?.let { DjvuNative(it) }

        @JvmStatic private external fun nativeOpen(fd: Int): Long
        @JvmStatic private external fun nativeClose(handle: Long)
        @JvmStatic private external fun nativePageCount(handle: Long): Int
        @JvmStatic private external fun nativePageInfo(handle: Long, page: Int): IntArray?
        @JvmStatic private external fun nativeRender(handle: Long, page: Int, bitmap: Bitmap, fullW: Int, fullH: Int, x: Int, y: Int): Boolean
        @JvmStatic private external fun nativePageText(handle: Long, page: Int): String
        @JvmStatic private external fun nativeOutline(handle: Long, out: IntArray): Array<String>
    }
}
