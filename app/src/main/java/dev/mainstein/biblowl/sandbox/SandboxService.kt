package dev.mainstein.biblowl.sandbox

import androidx.core.graphics.createBitmap
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.IBinder
import android.os.ParcelFileDescriptor

/**
 * Runs in an isolated process: no permissions, no network, no access to the app's files. Book files
 * arrive as read-only descriptors, so a decoder bug can at worst crash this process.
 */
class SandboxService : Service() {
    private val docs = HashMap<Int, NativeDoc>()
    private val outlines = HashMap<Int, Pair<Array<String>, IntArray>>()
    private var next = 1

    private fun doc(id: Int) = docs[id] ?: throw IllegalArgumentException("Unknown document")

    private val binder = object : IRenderer.Stub() {
        override fun open(fd: ParcelFileDescriptor?, kind: String?): Int = synchronized(docs) {
            if (fd == null) return 0
            if (docs.size >= MAX_DOCS) { fd.close(); return 0 }
            val raw = fd.detachFd()
            val d: NativeDoc = when (kind) {
                "pdf" -> PdfNative.open(raw)
                "djvu" -> DjvuNative.open(raw)
                else -> { ParcelFileDescriptor.adoptFd(raw).close(); null }
            } ?: return 0
            if (d.pageCount <= 0) { d.close(); return 0 }
            val id = next++
            docs[id] = d
            id
        }

        override fun close(id: Int) = synchronized(docs) {
            outlines.remove(id)
            docs.remove(id)?.close() ?: Unit
        }

        override fun pageCount(id: Int): Int = synchronized(docs) { doc(id).pageCount }

        override fun sizes(id: Int): IntArray = synchronized(docs) { doc(id).sizes() }

        override fun render(id: Int, page: Int, width: Int, height: Int): Bitmap? = synchronized(docs) {
            val d = doc(id)
            if (page !in 0 until d.pageCount) return null
            if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || width.toLong() * height > MAX_PIXELS) return null
            val bmp = createBitmap(width, height)
            if (d.render(page, bmp)) bmp else { bmp.recycle(); null }
        }

        override fun text(id: Int, page: Int): String = synchronized(docs) {
            val d = doc(id)
            if (page !in 0 until d.pageCount) "" else d.text(page)
        }

        private fun outline(id: Int) = outlines.getOrPut(id) {
            val targets = IntArray(MAX_OUTLINE * 2)
            val titles = doc(id).outline(targets)
            titles to targets.copyOf(titles.size * 2)
        }

        override fun outlineTitles(id: Int): Array<String> = synchronized(docs) { outline(id).first }

        override fun outlineTargets(id: Int): IntArray = synchronized(docs) { outline(id).second }

        override fun meta(id: Int, key: String?): String = synchronized(docs) {
            if (key == null || key !in setOf("Title", "Author", "Subject")) "" else doc(id).meta(key).take(1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        synchronized(docs) {
            docs.values.forEach { runCatching { it.close() } }
            docs.clear()
        }
        super.onDestroy()
    }

    private companion object {
        const val MAX_DOCS = 8
        const val MAX_SIDE = 8192
        const val MAX_PIXELS = 16L * 1024 * 1024
        const val MAX_OUTLINE = 2048
    }
}
