package dev.mainstein.openshelf.sandbox

import android.graphics.Bitmap
import java.io.Closeable

internal interface NativeDoc : Closeable {
    val pageCount: Int
    fun sizes(): IntArray
    fun render(page: Int, bitmap: Bitmap): Boolean
    fun text(page: Int): String
    /** Fills [targets] with page/depth pairs and returns the titles. */
    fun outline(targets: IntArray): Array<String>
    fun meta(key: String): String
}
