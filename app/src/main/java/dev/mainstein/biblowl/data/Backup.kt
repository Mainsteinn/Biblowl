package dev.mainstein.biblowl.data

import android.content.Context
import dev.mainstein.biblowl.convert.Limits
import dev.mainstein.biblowl.ui.Catalogs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Backup to one zip file the person picks, and restore from it. Android's own backup is off for this app, so this is
 * how a library moves to a new phone without Google Drive.
 *
 * A backup coming back is untrusted input: only known entry names are read (never used as paths), every entry and
 * the whole file are capped, ids, times and values are checked, and book files only count when their SHA-256 is the
 * book's id or, for a converted book, when they open as an EPUB. Restoring merges like sync does, so nothing on the
 * phone is deleted and the newer side of every item wins.
 */
object Backup {
    const val FORMAT = "biblowl-backup"
    const val VERSION = 1
    private const val MANIFEST = "biblowl-backup.json"
    private val STATE = Regex("^states/([0-9a-f]{32})\\.json$")
    private val FILE = Regex("^files/([0-9a-f]{32})\\.([a-z0-9]{1,5})$")
    private const val MAX_ENTRIES = 250_000
    private const val MAX_JSON = 64L * 1024 * 1024
    private const val MAX_STATE = 16L * 1024 * 1024
    private const val MAX_BOOKS = 100_000
    /** All of a backup's notes, progress and settings together; far above any real library, far below the heap. */
    private const val MAX_TOTAL = 128L * 1024 * 1024
    /** Free space kept on the phone while book files are restored. */
    private const val SPARE = 64L * 1024 * 1024
    /** Readable copies that stand in for an original that was converted. */
    private val READABLE = setOf("epub", "cbz")
    private val json get() = Store.json

    @Serializable
    data class Manifest(
        val format: String = "",
        val version: Int = 0,
        val app: String = "",
        val created: Long = 0,
        val books: Int = 0,
        val notes: Int = 0,
        val files: Int = 0,
    )

    @Serializable
    data class CatalogEntry(val name: String, val url: String)

    @Serializable
    data class CatalogList(val custom: List<CatalogEntry> = emptyList(), val hidden: List<String> = emptyList())

    class NotABackup : IOException("Not a Biblowl backup")

    /** The phone ran out of room while book files were restored. */
    class NoSpace : IOException("Not enough free space")

    class Contents(
        val manifest: Manifest,
        val library: Library,
        val settings: ReaderSettings?,
        val stats: Stats,
        val states: Map<String, BookState>,
        val catalogs: CatalogList,
    ) {
        val books get() = library.books.count { !it.deleted }
        val notes get() = states.values.sumOf { s -> s.annotations.count { !it.deleted } }
        /** As the backup states it, so never more than its books. */
        val files get() = manifest.files.coerceIn(0, books)
    }

    class Result(val books: Int, val notes: Int, val files: Int, val skipped: Int)

    /** The file that stands for a book in a backup: its original when this phone kept it, otherwise the readable copy. */
    private fun fileFor(store: Store, b: Book): File? = store.originalFile(b.id) ?: store.bookFile(b.id)

    /** How much the book files of a full backup add up to. */
    fun fileBytes(store: Store): Long = store.books.sumOf { fileFor(store, it)?.length() ?: 0L }

    fun write(
        context: Context,
        store: Store,
        out: OutputStream,
        withFiles: Boolean,
        app: String = "",
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): Manifest {
        store.awaitWrites()
        val library = store.library.value
        val states = library.books.filter { !it.deleted }.mapNotNull { b ->
            store.state(b.id).value.takeIf { it.position != null || it.annotations.isNotEmpty() }
        }
        val files = if (withFiles) store.books.mapNotNull { b -> fileFor(store, b)?.let { b to it } } else emptyList()
        val manifest = Manifest(
            format = FORMAT, version = VERSION, app = app, created = Store.now(),
            books = library.books.count { !it.deleted },
            notes = states.sumOf { s -> s.annotations.count { !it.deleted } },
            files = files.size,
        )
        ZipOutputStream(BufferedOutputStream(out, 1 shl 16)).use { zip ->
            fun <T> put(name: String, s: KSerializer<T>, value: T) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(json.encodeToString(s, value).toByteArray())
                zip.closeEntry()
            }
            put(MANIFEST, Manifest.serializer(), manifest)
            put("library.json", Library.serializer(), library)
            put("settings.json", ReaderSettings.serializer(), store.settings.value)
            put("stats.json", Stats.serializer(), store.stats.value)
            put("catalogs.json", CatalogList.serializer(), CatalogList(
                Catalogs.custom(context).map { CatalogEntry(it.name, it.url) }, Catalogs.hiddenUrls(context).toList(),
            ))
            for (s in states) put("states/${s.id}.json", BookState.serializer(), s)
            // Book files come last, so a restore can read everything else first. Most are compressed already.
            zip.setLevel(Deflater.BEST_SPEED)
            files.forEachIndexed { i, (b, f) ->
                progress(i, files.size)
                zip.putNextEntry(ZipEntry("files/${b.id}.${f.extension.lowercase()}"))
                f.inputStream().use { it.copyTo(zip, 1 shl 16) }
                zip.closeEntry()
            }
            progress(files.size, files.size)
        }
        return manifest
    }

    /** Everything in a backup but the book files, checked and bounded. Reading stops at the first book file. */
    fun read(input: InputStream, now: Long = Store.now()): Contents {
        var manifest: Manifest? = null
        var library = Library()
        var settings: ReaderSettings? = null
        var stats = Stats()
        var catalogs = CatalogList()
        val states = LinkedHashMap<String, BookState>()
        var total = 0L
        ZipInputStream(BufferedInputStream(input, 1 shl 16)).use { zip ->
            var n = 0
            entries@ while (true) {
                val e = next(zip) ?: break
                if (++n > MAX_ENTRIES) throw IOException("Too many entries")
                val name = e.name
                if (FILE.matches(name)) break
                val state = STATE.matchEntire(name)
                val max = when {
                    name == MANIFEST -> 64L * 1024
                    name == "library.json" || name == "stats.json" -> MAX_JSON
                    name == "settings.json" || name == "catalogs.json" -> 1024L * 1024
                    state != null -> MAX_STATE
                    else -> continue@entries
                }
                val bytes = Limits.read(zip, max)
                total += bytes.size
                if (total > MAX_TOTAL) throw IOException("Backup is too large")
                val text = bytes.toString(Charsets.UTF_8)
                when {
                    name == MANIFEST -> manifest = decode(Manifest.serializer(), text) ?: throw NotABackup()
                    name == "library.json" -> library = decode(Library.serializer(), text) ?: throw IOException("Damaged library")
                    name == "settings.json" -> settings = decode(ReaderSettings.serializer(), text)
                    name == "stats.json" -> stats = decode(Stats.serializer(), text) ?: Stats()
                    name == "catalogs.json" -> catalogs = decode(CatalogList.serializer(), text) ?: CatalogList()
                    state != null -> decode(BookState.serializer(), text)
                        ?.takeIf { it.id == state.groupValues[1] && states.size < MAX_BOOKS }
                        ?.let { states[it.id] = clean(it, now) }
                }
            }
        }
        val m = manifest?.takeIf { it.format == FORMAT }?.let { it.copy(created = time(it.created, now), app = it.app.clip(40)) } ?: throw NotABackup()
        return Contents(m, clean(library, now), settings?.let { clean(it, now) }, clean(stats), states, clean(catalogs))
    }

    /** A name that is not valid UTF-8 makes the zip reader throw something other than an IOException. */
    private fun next(zip: ZipInputStream): ZipEntry? = try {
        zip.nextEntry
    } catch (e: IllegalArgumentException) {
        throw java.util.zip.ZipException("Damaged backup").apply { initCause(e) }
    }

    private fun <T> decode(s: KSerializer<T>, text: String): T? = try {
        json.decodeFromString(s, text)
    } catch (_: Exception) {
        null
    }

    suspend fun restore(
        context: Context,
        store: Store,
        importer: Importer,
        open: () -> InputStream,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val c = open().use { read(it) }
        merge(context, store, c)
        // Book files: only for books in the library whose file is not on this phone yet.
        val wanted = store.books.filter { store.bookFile(it.id) == null }.associateBy { it.id }
        var files = 0
        var skipped = 0
        if (c.manifest.files > 0 && wanted.isNotEmpty()) {
            val total = minOf(c.manifest.files, wanted.size).coerceAtLeast(1)
            open().use { input ->
                ZipInputStream(BufferedInputStream(input, 1 shl 16)).use { zip ->
                    var n = 0
                    while (n++ < MAX_ENTRIES) {
                        val e = next(zip) ?: break
                        val m = FILE.matchEntire(e.name) ?: continue
                        val b = wanted[m.groupValues[1]] ?: continue
                        if (store.bookFile(b.id) != null) continue
                        progress(files + skipped, total)
                        if (restoreFile(context, store, importer, b, m.groupValues[2], zip)) files++ else skipped++
                    }
                }
            }
        }
        store.awaitWrites()
        Result(c.books, c.notes, files, skipped)
    }

    /** Merges a backup into the phone's library the way sync merges two devices. */
    fun merge(context: Context, store: Store, c: Contents) {
        store.updateLibrary { Merge.library(it, c.library) }
        val ids = store.books.map { it.id }.toSet()
        for ((id, s) in c.states) if (id in ids) store.updateState(id) { Merge.state(it, s) }
        c.settings?.let { s -> store.updateSettings(local = false) { Merge.settings(it, s) } }
        // Not a change of its own, but it has the next sync carry the restored settings and stats too.
        store.updateStats { Merge.stats(it, c.stats) }
        val known = Catalogs.custom(context).map { it.url }.toSet()
        for (e in c.catalogs.custom) if (e.url !in known) Catalogs.addCustom(context, e.name, e.url)
        Catalogs.hide(context, c.catalogs.hidden)
    }

    // Free space is checked conservatively: cached data the system could clear does not count, so a nearly full
    // phone stops early with a clear message instead of failing halfway through a file.
    @android.annotation.SuppressLint("UsableSpace")
    private suspend fun restoreFile(context: Context, store: Store, importer: Importer, b: Book, ext: String, zip: InputStream): Boolean {
        val room = minOf(context.cacheDir.usableSpace, store.booksDir.usableSpace) - SPARE
        if (room <= 0) throw NoSpace()
        val tmp = File(context.cacheDir, "restore-" + System.nanoTime())
        return try {
            // Never more than the phone has room for, so a file that unpacks to far more than it seemed stops here.
            val limit = minOf(Limits.FILE, room)
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var n = 0L
                while (true) {
                    val r = zip.read(buf)
                    if (r < 0) break
                    n += r
                    if (n > limit) throw if (limit < Limits.FILE) NoSpace() else IOException("File is too large")
                    out.write(buf, 0, r)
                }
            }
            // Importing keeps two more copies for a moment: the original and the readable file.
            if (store.booksDir.usableSpace - 2 * tmp.length() < SPARE) throw NoSpace()
            when {
                Importer.sha256(tmp) == b.id -> { importer.importFile(tmp, "${b.id}.${b.format}"); true }
                // A converted book whose original that phone did not keep: its readable copy is opened and checked
                // like any book of that kind on the way in.
                ext in READABLE && ext != b.format && Store.readableExt(b.format) == ext -> { importer.restoreReadable(b, tmp, ext); true }
                else -> false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoSpace) {
            throw e
        } catch (e: Exception) {
            tmp.delete()
            if (context.cacheDir.usableSpace < SPARE) throw NoSpace()
            false
        } finally {
            tmp.delete()
        }
    }

    // ---- Checks ------------------------------------------------------------------------------------

    private fun String.clip(max: Int) = if (length > max) take(max) else this
    private fun unit(v: Double) = if (v.isFinite()) v.coerceIn(0.0, 1.0) else 0.0
    /** A time from the backup, never later than now: a time in the future would win every later merge. */
    private fun time(v: Long, now: Long) = v.coerceIn(0L, now)
    private fun range(v: Double, min: Double, max: Double, default: Double) = if (v.isFinite()) v.coerceIn(min, max) else default
    private fun range(v: Float, min: Float, max: Float, default: Float) = if (v.isFinite()) v.coerceIn(min, max) else default
    private val WORD = Regex("^[a-z0-9-]{1,32}$")
    /** Settings values are short keywords; anything else (say, CSS) falls back to the default. */
    private fun word(v: String, default: String) = if (WORD.matches(v)) v else default
    private val STATUSES = setOf(Book.STATUS_NEW, Book.STATUS_READING, Book.STATUS_FINISHED, Book.STATUS_LATER)
    private val KINDS = setOf(Annotation.HIGHLIGHT, Annotation.UNDERLINE, Annotation.STRIKE, Annotation.BOOKMARK)
    private const val LOCATOR = 64 * 1024
    private val DAY = Regex("^\\d{4}-\\d{2}-\\d{2}\\|[A-Za-z0-9-]{1,40}$")

    fun clean(l: Library, now: Long) = Library(
        books = l.books.take(MAX_BOOKS).mapNotNull(Merge::sane).map { b ->
            b.copy(
                title = b.title.clip(1000), author = b.author.clip(1000), series = b.series.clip(500),
                seriesIndex = b.seriesIndex?.takeIf { it.isFinite() }, language = b.language.clip(35),
                fileName = b.fileName.clip(255), size = b.size.coerceAtLeast(0),
                status = b.status.takeIf { it in STATUSES } ?: Book.STATUS_NEW,
                collections = b.collections.take(200).map { it.clip(64) }, progress = unit(b.progress),
                lastReadAt = time(b.lastReadAt, now), finishedAt = time(b.finishedAt, now),
                addedAt = time(b.addedAt, now), updatedAt = time(b.updatedAt, now), source = b.source.clip(2048),
            )
        },
        collections = l.collections.take(10_000).map { it.copy(id = it.id.clip(64), name = it.name.clip(200), updatedAt = time(it.updatedAt, now)) },
    )

    fun clean(s: BookState, now: Long) = BookState(
        id = s.id,
        position = s.position?.takeIf { it.locator.length <= LOCATOR }?.let {
            it.copy(progress = unit(it.progress), chapter = it.chapter.clip(500), updatedAt = time(it.updatedAt, now), device = it.device.clip(40))
        },
        annotations = s.annotations.take(50_000).filter { it.locator.length <= LOCATOR && it.kind in KINDS }.map {
            it.copy(
                id = it.id.clip(64), text = it.text.clip(100_000), note = it.note.clip(100_000), chapter = it.chapter.clip(500),
                progress = unit(it.progress), createdAt = time(it.createdAt, now), updatedAt = time(it.updatedAt, now),
            )
        },
    )

    fun clean(s: ReaderSettings, now: Long): ReaderSettings {
        val d = ReaderSettings()
        return s.copy(
            font = word(s.font, d.font), fontSize = range(s.fontSize, 0.5, 3.0, d.fontSize),
            lineHeight = range(s.lineHeight, 1.0, 2.5, d.lineHeight), margins = range(s.margins, 0.0, 4.0, d.margins),
            align = word(s.align, d.align), theme = word(s.theme, d.theme), twoPages = word(s.twoPages, d.twoPages),
            tapZones = word(s.tapZones, d.tapZones),
            brightness = if (s.brightness < 0f) -1f else range(s.brightness, 0.01f, 1f, d.brightness),
            warmth = range(s.warmth, 0f, 1f, d.warmth), autoScrollSpeed = s.autoScrollSpeed.coerceIn(1, 10),
            ttsRate = range(s.ttsRate, 0.25, 4.0, d.ttsRate), ttsPitch = range(s.ttsPitch, 0.25, 4.0, d.ttsPitch),
            appTheme = word(s.appTheme, d.appTheme), language = word(s.language, d.language),
            shelfView = word(s.shelfView, d.shelfView), shelfSort = word(s.shelfSort, d.shelfSort),
            yearlyGoal = s.yearlyGoal.coerceIn(1, 10_000), dailyGoalMinutes = s.dailyGoalMinutes.coerceIn(1, 1440),
            updatedAt = time(s.updatedAt, now),
        )
    }

    fun clean(s: Stats) = Stats(
        seconds = s.seconds.entries.asSequence().filter { DAY.matches(it.key) }.take(200_000).associate { it.key to it.value.coerceIn(0, 86_400) },
        pages = s.pages.entries.asSequence().filter { DAY.matches(it.key) }.take(200_000).associate { it.key to it.value.coerceIn(0, 1_000_000) },
    )

    fun clean(c: CatalogList) = CatalogList(
        custom = c.custom.asSequence().filter { e ->
            e.url.length <= 2048 && e.url.startsWith("https://") && e.url.none { it.isISOControl() || it.isWhitespace() } &&
                Catalogs.defaults.none { it.url == e.url } &&
                runCatching { java.net.URI(e.url).host }.getOrNull().isNullOrEmpty().not()
        }.take(200).map { e ->
            val name = e.name.filterNot { it.isISOControl() }.trim().clip(200)
            CatalogEntry(name.ifEmpty { java.net.URI(e.url).host }, e.url)
        }.toList(),
        hidden = c.hidden.filter { u -> Catalogs.defaults.any { it.url == u } }.take(50),
    )
}
