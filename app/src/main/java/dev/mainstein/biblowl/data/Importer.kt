package dev.mainstein.biblowl.data

import androidx.core.graphics.withTranslation
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.github.junrar.Archive
import dev.mainstein.biblowl.convert.Docx
import dev.mainstein.biblowl.convert.EpubBook
import dev.mainstein.biblowl.convert.Fb2
import dev.mainstein.biblowl.convert.Html
import dev.mainstein.biblowl.convert.Mobi
import dev.mainstein.biblowl.convert.Rtf
import dev.mainstein.biblowl.convert.Txt
import dev.mainstein.biblowl.sandbox.Sandbox
import dev.mainstein.biblowl.reader.Publications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.services.cover
import dev.mainstein.biblowl.convert.Limits
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Brings files into the library: copies, converts to a readable format, reads metadata and a cover. */
class Importer(private val context: Context, private val store: Store, private val pubs: Publications) {

    class Unsupported(name: String) : Exception("Unsupported file: $name")

    suspend fun import(uri: Uri, source: String = ""): Book = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val tmp = File(context.cacheDir, "import-" + System.nanoTime())
        try {
            val inp = context.contentResolver.openInputStream(uri) ?: error("Cannot read $name")
            inp.use { tmp.outputStream().use { out -> Limits.copy(it, out, Limits.FILE) } }
            importFile(tmp, name, source)
        } finally {
            tmp.delete()
        }
    }

    /** Imports a local file; [name] gives the format. Returns the existing book if it is already there. */
    suspend fun importFile(file: File, name: String, source: String = "", driveFile: String? = null): Book = withContext(Dispatchers.IO) {
        val format = formatOf(name, file)
        val id = sha256(file)
        store.book(id)?.let { existing ->
            if (store.bookFile(id) != null) return@withContext existing
        }
        val original = File(store.originalsDir, "$id.$format")
        file.copyTo(original, overwrite = true)
        try {
            val meta = prepare(id, original, format, name)
            val now = Store.now()
            val previous = store.library.value.books.firstOrNull { it.id == id }
            val book = (previous?.copy(deleted = false, updatedAt = now) ?: Book(
                id = id, title = meta.title, author = meta.author, series = meta.series, seriesIndex = meta.seriesIndex,
                language = meta.language, format = format, fileName = name, size = original.length(),
                addedAt = now, updatedAt = now, source = source,
            )).let { if (driveFile != null) it.copy(driveFile = driveFile) else it }
            store.putBook(book)
            // Books already on Drive need no upload, so the local original is not kept.
            if (book.driveFile != null) original.delete()
            book
        } catch (e: Exception) {
            original.delete()
            store.bookFile(id)?.delete()
            throw e
        }
    }

    /** Re-creates the readable file of a synced book from its downloaded original. */
    suspend fun restore(book: Book, original: File) = withContext(Dispatchers.IO) {
        prepare(book.id, original, book.format, book.fileName, keepCover = store.coverFile(book.id).exists())
        Unit
    }

    /**
     * A converted book restored from a backup that holds only its readable copy (EPUB or CBZ), not the original:
     * the copy is opened and checked like any other book of its kind on the way in, and its cover taken from it.
     */
    suspend fun restoreReadable(book: Book, file: File, ext: String) = withContext(Dispatchers.IO) {
        require(ext == "epub" || ext == "cbz") { "Not a readable copy" }
        try {
            prepare(book.id, file, ext, book.fileName)
        } catch (e: Exception) {
            store.bookFile(book.id)?.delete()
            throw e
        }
        Unit
    }

    class Meta(val title: String, val author: String, val series: String = "", val seriesIndex: Double? = null, val language: String = "")

    private suspend fun prepare(id: String, original: File, format: String, name: String, keepCover: Boolean = false): Meta {
        val ext = Store.readableExt(format)
        val target = File(store.booksDir, "$id.$ext")
        val fallbackTitle = name.substringBeforeLast('.').replace('_', ' ')
        var cover: Bitmap? = null
        var converted: EpubBook? = null
        when (format) {
            "epub", "pdf", "cbz", "djvu" -> original.copyTo(target, overwrite = true)
            "zip" -> original.copyTo(target, overwrite = true)
            "cbr" -> cbrToCbz(original, target)
            else -> {
                if (original.length() > Limits.ENTRY) error("File is too large to convert")
                val bytes = original.readBytes()
                converted = when (format) {
                    "mobi", "azw", "azw3", "prc", "kf8" -> Mobi(bytes).convert(name)
                    "fb2" -> Fb2.convert(bytes)
                    "txt" -> Txt.convert(bytes, name)
                    "html", "htm", "xhtml" -> Html.convert(bytes, name)
                    "docx" -> Docx.convert(bytes, name)
                    "rtf" -> Rtf.convert(bytes, name)
                    else -> throw Unsupported(name)
                }
                converted.write(target)
            }
        }
        val meta: Meta
        if (ext == "djvu" || ext == "pdf") {
            // Decoded in the isolated renderer process only.
            val doc = Sandbox.open(context, target, ext)
            meta = doc.use {
                if (!keepCover) cover = it.render(0, 600)
                Meta(it.title.ifBlank { fallbackTitle }, it.author)
            }
        } else {
            val pub = pubs.open(target)
            try {
                val m = pub.metadata
                val series = m.belongsToSeries.firstOrNull()
                meta = Meta(
                    title = m.title?.takeIf { it.isNotBlank() } ?: converted?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                    author = m.authors.joinToString(", ") { it.name }.ifBlank { converted?.author.orEmpty() },
                    series = series?.name ?: converted?.series.orEmpty(),
                    seriesIndex = series?.position ?: converted?.seriesIndex?.toDoubleOrNull(),
                    language = m.languages.firstOrNull() ?: converted?.language.orEmpty(),
                )
                if (!keepCover) cover = runCatching { pub.cover() }.getOrNull()
            } finally {
                pub.close()
            }
        }
        if (!keepCover) saveCover(id, cover ?: generatedCover(meta.title, meta.author, id))
        return meta
    }

    fun saveCover(id: String, bmp: Bitmap) {
        val scaled = if (bmp.width > 600) bmp.scale(600, (bmp.height * 600f / bmp.width).toInt().coerceAtLeast(1)) else bmp
        FileOutputStream(store.coverFile(id)).use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    private fun cbrToCbz(src: File, target: File) {
        Archive(src).use { rar ->
            val headers = rar.fileHeaders.filter { !it.isDirectory && imageExt(it.fileName) }
                .sortedWith(compareBy(naturalOrder) { it.fileName.replace('\\', '/') })
            if (headers.isEmpty()) error("No pictures in the archive")
            var total = 0L
            ZipOutputStream(target.outputStream().buffered()).use { zip ->
                for ((i, h) in headers.withIndex()) {
                    total += h.fullUnpackSize
                    if (h.fullUnpackSize > dev.mainstein.biblowl.convert.Limits.ENTRY || total > 4L * dev.mainstein.biblowl.convert.Limits.TOTAL) {
                        throw java.io.IOException("Archive is too large")
                    }
                    // The header's size is only a claim: the buffer itself enforces the limit.
                    val bytes = dev.mainstein.biblowl.convert.Limits.CappedBuffer(dev.mainstein.biblowl.convert.Limits.ENTRY).also { rar.extractFile(h, it) }.toByteArray()
                    val entry = ZipEntry("%04d.%s".format(i, h.fileName.substringAfterLast('.').lowercase())).apply {
                        method = ZipEntry.STORED; size = bytes.size.toLong(); compressedSize = size
                        crc = CRC32().apply { update(bytes) }.value
                    }
                    // Count what was really unpacked, not what the header claimed.
                    total += bytes.size - h.fullUnpackSize.coerceAtLeast(0)
                    if (total > 4L * dev.mainstein.biblowl.convert.Limits.TOTAL) throw java.io.IOException("Archive is too large")
                    zip.putNextEntry(entry); zip.write(bytes); zip.closeEntry()
                }
            }
        }
    }

    private fun imageExt(n: String) = n.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    private fun displayName(uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "book"
    }

    companion object {
        val SUPPORTED = setOf(
            "epub", "pdf", "cbz", "cbr", "djvu", "djv", "mobi", "azw", "azw3", "prc", "kf8",
            "fb2", "txt", "html", "htm", "xhtml", "docx", "rtf",
        )

        val MIME_TYPES = arrayOf(
            "application/epub+zip", "application/pdf", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook",
            "application/x-fictionbook+xml", "application/x-fb2", "text/plain", "text/html", "application/rtf", "text/rtf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "image/vnd.djvu", "image/x-djvu",
            "application/vnd.comicbook+zip", "application/vnd.comicbook-rar", "application/x-cbz", "application/x-cbr",
            "application/zip", "application/octet-stream", "application/x-rar-compressed",
        )

        val naturalOrder = Comparator<String> { a, b ->
            val ra = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList()
            val rb = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(ra.size, rb.size)) {
                val x = ra[i]; val y = rb[i]
                val c = if (x[0].isDigit() && y[0].isDigit()) x.trimStart('0').length.compareTo(y.trimStart('0').length).takeIf { it != 0 } ?: x.trimStart('0').compareTo(y.trimStart('0')) else x.compareTo(y)
                if (c != 0) return@Comparator c
            }
            ra.size - rb.size
        }

        fun formatOf(name: String, file: File? = null): String {
            val lower = name.lowercase()
            val ext = when {
                lower.endsWith(".fb2.zip") -> "fb2"
                else -> lower.substringAfterLast('.', "")
            }
            if (ext in SUPPORTED) return if (ext == "djv") "djvu" else ext
            // Unknown or missing extension: look at the first bytes.
            val head = file?.inputStream()?.use { s -> ByteArray(68).also { s.read(it) } } ?: return ext
            val text = String(head, Charsets.ISO_8859_1)
            return when {
                text.startsWith("%PDF") -> "pdf"
                text.startsWith("AT&TFORM") -> "djvu"
                text.length >= 68 && text.substring(60, 68) == "BOOKMOBI" -> "mobi"
                text.startsWith("Rar!") -> "cbr"
                text.startsWith("{\\rtf") -> "rtf"
                text.startsWith("PK") && text.contains("mimetypeapplication/epub+zip") -> "epub"
                text.startsWith("PK") -> "cbz"
                text.contains("<FictionBook") -> "fb2"
                text.contains("<html", true) -> "html"
                else -> throw Unsupported(name)
            }
        }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = s.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }.take(32)
        }

        private val palette = intArrayOf(0xFFB4532A.toInt(), 0xFF2F5D62.toInt(), 0xFF6B4E3D.toInt(), 0xFF3E4A61.toInt(), 0xFF8A6A2B.toInt(), 0xFF5B6E4A.toInt())

        /** A typographic cover in the app's paper style for books that bring none. */
        fun generatedCover(title: String, author: String, id: String): Bitmap {
            val w = 600; val h = 900
            val bmp = createBitmap(w, h)
            val c = Canvas(bmp)
            val bg = palette[(id.hashCode() and 0x7FFFFFFF) % palette.size]
            c.drawColor(bg)
            val paper = 0xFFFFFDF8.toInt()
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; alpha = 90; strokeWidth = 3f }
            c.drawLine(60f, 120f, w - 60f, 120f, line)
            c.drawLine(60f, h - 140f, w - 60f, h - 140f, line)
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; textSize = 58f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
            val layout = StaticLayout.Builder.obtain(title.take(120), 0, title.take(120).length, tp, w - 120)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.08f).setMaxLines(7).build()
            c.withTranslation(60f, 170f) { layout.draw(this) }
            if (author.isNotBlank()) {
                val ap = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = paper; alpha = 220; textSize = 32f; typeface = Typeface.SANS_SERIF }
                val al = StaticLayout.Builder.obtain(author, 0, author.length, ap, w - 120).setMaxLines(2).build()
                c.withTranslation(60f, h - 120f) { al.draw(this) }
            }
            return bmp
        }

        fun decodeCover(f: File): Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.path) else null

    }
}
