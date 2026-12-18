package dev.mainstein.openshelf.sandbox

import android.graphics.Bitmap

/** PDFium, loaded only in the isolated renderer process. */
internal class PdfNative private constructor(private var handle: Long) : NativeDoc {
    override val pageCount: Int = nativePageCount(handle)

    override fun sizes(): IntArray = nativeSizes(handle)

    override fun render(page: Int, bitmap: Bitmap) = nativeRender(handle, page, bitmap)

    override fun text(page: Int): String = nativeText(handle, page)

    override fun outline(targets: IntArray): Array<String> = nativeOutline(handle, targets)

    override fun meta(key: String): String = nativeMeta(handle, key)

    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0
    }

    companion object {
        init { System.loadLibrary("shelfpdf") }

        /** Takes ownership of [fd]. */
        fun open(fd: Int): PdfNative? = nativeOpen(fd).takeIf { it != 0L }?.let { PdfNative(it) }

        @JvmStatic private external fun nativeOpen(fd: Int): Long
        @JvmStatic private external fun nativeClose(handle: Long)
        @JvmStatic private external fun nativePageCount(handle: Long): Int
        @JvmStatic private external fun nativeSizes(handle: Long): IntArray
        @JvmStatic private external fun nativeRender(handle: Long, page: Int, bitmap: Bitmap): Boolean
        @JvmStatic private external fun nativeText(handle: Long, page: Int): String
        @JvmStatic private external fun nativeOutline(handle: Long, out: IntArray): Array<String>
        @JvmStatic private external fun nativeMeta(handle: Long, key: String): String
    }
}
