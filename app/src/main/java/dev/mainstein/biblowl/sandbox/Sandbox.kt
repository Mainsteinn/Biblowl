package dev.mainstein.biblowl.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.File
import java.io.IOException

/** Client side of [SandboxService]: PDF and DjVu files are only ever decoded there. */
// Holds only the application context, which lives as long as the process.
@android.annotation.SuppressLint("StaticFieldLeak")
object Sandbox {
    fun isIsolated(): Boolean =
        if (Build.VERSION.SDK_INT >= 28) Process.isIsolated() else (Process.myUid() % 100000) in 99000..99999

    private val lock = Mutex()
    private var renderer: IRenderer? = null
    private var waiting: CompletableDeferred<IRenderer>? = null
    private var bound = false
    private var users = 0
    private lateinit var app: Context

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val r = IRenderer.Stub.asInterface(service)
            synchronized(this@Sandbox) {
                renderer = r
                waiting?.complete(r)
                waiting = null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(this@Sandbox) { renderer = null }
        }

        override fun onBindingDied(name: ComponentName?) {
            synchronized(this@Sandbox) { renderer = null }
            // A dead binding never reconnects by itself.
            runCatching { app.unbindService(this) }
            bound = false
        }
    }

    private suspend fun connect(): IRenderer {
        val pending = synchronized(this) {
            renderer?.let { return it }
            waiting ?: CompletableDeferred<IRenderer>().also { waiting = it }
        }
        if (!bound) {
            bound = app.bindService(Intent(app, SandboxService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) throw IOException("Renderer unavailable")
        }
        return withTimeout(15_000) { pending.await() }
    }

    internal suspend fun service(): IRenderer = lock.withLock { connect() }

    private fun release() {
        synchronized(this) {
            users--
            if (users > 0 || !bound) return
            bound = false
            renderer = null
        }
        runCatching { app.unbindService(connection) }
    }

    /** Opens [file] in the sandbox. [kind] is "pdf" or "djvu". */
    suspend fun open(context: Context, file: File, kind: String): PageDoc = withContext(Dispatchers.IO) {
        app = context.applicationContext
        synchronized(this@Sandbox) { users++ }
        try {
            PageDoc(file, kind).also { it.load() }
        } catch (e: Exception) {
            release()
            throw if (e is IOException) e else IOException("Cannot open ${file.name}", e)
        }
    }

    class OutlineItem(val title: String, val page: Int, val depth: Int)

    /** A document living in the sandbox. If the sandbox dies it is reopened, a limited number of times. */
    class PageDoc internal constructor(private val file: File, private val kind: String) : Closeable {
        private var id = 0
        private var r: IRenderer? = null
        private var restarts = 0
        private var closed = false
        var pageCount = 0
            private set
        private var sizes = IntArray(0)
        var outline: List<OutlineItem> = emptyList()
            private set
        var title = ""
            private set
        var author = ""
            private set

        private val guard = Mutex()

        internal suspend fun load() {
            val s = service()
            val newId = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { s.open(it, kind) }
            if (newId == 0) throw IOException("Unreadable ${file.name}")
            r = s
            id = newId
            if (pageCount == 0) {
                pageCount = s.pageCount(id)
                sizes = s.sizes(id) ?: IntArray(0)
                val titles = s.outlineTitles(id) ?: emptyArray()
                val targets = s.outlineTargets(id) ?: IntArray(0)
                outline = titles.mapIndexedNotNull { i, t ->
                    val page = targets.getOrElse(i * 2) { -1 }
                    if (page !in 0 until pageCount) null else OutlineItem(t, page, targets.getOrElse(i * 2 + 1) { 0 }.coerceIn(0, 32))
                }
                title = s.meta(id, "Title").orEmpty().trim()
                author = s.meta(id, "Author").orEmpty().trim()
            }
        }

        private suspend fun <T> call(fallback: T, block: (IRenderer, Int) -> T): T = guard.withLock {
            withContext(Dispatchers.IO) {
                if (closed) return@withContext fallback
                repeat(2) {
                    try {
                        val s = r ?: run { load(); r!! }
                        return@withContext block(s, id)
                    } catch (e: RemoteException) {
                        // The renderer died (crash or memory pressure). Reopen, but give up on a file that keeps killing it.
                        r = null
                        if (++restarts > MAX_RESTARTS) return@withContext fallback
                        runCatching { load() }.onFailure { return@withContext fallback }
                    } catch (e: IllegalArgumentException) {
                        return@withContext fallback
                    } catch (e: IOException) {
                        return@withContext fallback
                    }
                }
                fallback
            }
        }

        /** Page size in document units; always positive. */
        fun pageSize(page: Int): Pair<Int, Int> {
            val w = sizes.getOrElse(page * 2) { 0 }
            val h = sizes.getOrElse(page * 2 + 1) { 0 }
            return if (w > 0 && h > 0) w to h else 1000 to 1400
        }

        suspend fun render(page: Int, width: Int): Bitmap? {
            if (page !in 0 until pageCount) return null
            val (w, h) = pageSize(page)
            val wide = width.coerceIn(1, 4096)
            // Sizes come from the file; keep the bitmap sane whatever they claim.
            val tall = (wide.toLong() * h / w).toInt().coerceIn(1, wide * 4)
            val scale = minOf(1.0, kotlin.math.sqrt(16.0 * 1024 * 1024 / (wide.toLong() * tall)))
            val bw = (wide * scale).toInt().coerceAtLeast(1)
            val bh = (tall * scale).toInt().coerceAtLeast(1)
            return call(null) { s, id -> s.render(id, page, bw, bh) }
        }

        suspend fun text(page: Int): String = call("") { s, id -> s.text(id, page).orEmpty() }

        override fun close() {
            if (closed) return
            closed = true
            val s = r
            val doc = id
            r = null
            // The renderer may be busy with a page; never make the caller wait for it.
            Thread {
                runCatching { if (doc != 0) s?.close(doc) }
                release()
            }.start()
        }

        private companion object {
            const val MAX_RESTARTS = 2
        }
    }
}
