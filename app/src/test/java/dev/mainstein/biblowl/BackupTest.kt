package dev.mainstein.biblowl

import androidx.test.core.app.ApplicationProvider
import dev.mainstein.biblowl.convert.EpubBook
import dev.mainstein.biblowl.data.Annotation
import dev.mainstein.biblowl.data.Backup
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Importer
import dev.mainstein.biblowl.data.Position
import dev.mainstein.biblowl.data.ShelfCollection
import dev.mainstein.biblowl.data.Stats
import dev.mainstein.biblowl.data.Store
import dev.mainstein.biblowl.reader.Publications
import dev.mainstein.biblowl.ui.Catalogs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Backups must bring everything back, merge like sync does, and treat a backup file as hostile input. */
@RunWith(RobolectricTestRunner::class)
class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private val dayAgo = System.currentTimeMillis() - 86_400_000L

    private fun store() = Store(tmp.newFolder())
    private fun importer(s: Store) = Importer(app, s, Publications(app))
    private fun id(n: Int) = "%032x".format(n)

    private fun epub(title: String): File = tmp.newFile("$title.epub").also { f ->
        EpubBook(title = title, author = "Author").apply { chapters += EpubBook.Chapter("One", "<p>Hello from $title.</p>") }.write(f)
    }

    private fun backup(s: Store, files: Boolean): ByteArray =
        ByteArrayOutputStream().also { Backup.write(app, s, it, files, "test") }.toByteArray()

    private fun restore(s: Store, bytes: ByteArray) = runBlocking { Backup.restore(app, s, importer(s), { bytes.inputStream() }) }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((name, data) in entries) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() } }
    }.toByteArray()

    private fun manifest(books: Int = 1, files: Int = 0) =
        "biblowl-backup.json" to """{"format":"biblowl-backup","version":1,"created":$dayAgo,"books":$books,"files":$files}""".toByteArray()

    private fun library(vararg books: Book) =
        "library.json" to Store.json.encodeToString(dev.mainstein.biblowl.data.Library.serializer(), dev.mainstein.biblowl.data.Library(books.toList())).toByteArray()

    private fun book(n: Int, title: String = "Book $n", format: String = "epub", at: Long = dayAgo, deleted: Boolean = false) =
        Book(id = id(n), title = title, format = format, fileName = "b$n.$format", addedAt = at, updatedAt = at, deleted = deleted)

    @Test fun fullBackupBringsEverythingBack() {
        val a = store()
        val imp = importer(a)
        val plain = runBlocking { imp.importFile(epub("Plain"), "Plain.epub") }
        val converted = runBlocking { imp.importFile(tmp.newFile("c.fb2").apply { writeBytes(BookSamples.fb2) }, "Converted.fb2") }
        // A book that lives on Drive: the phone keeps only its converted copy, which is what the backup carries.
        val drive = runBlocking { imp.importFile(tmp.newFile("d.txt").apply { writeBytes(BookSamples.txt) }, "Drive.txt", driveFile = "drive-file-1") }
        assertNull(a.originalFile(drive.id))
        a.updateBook(plain.id) { it.copy(status = Book.STATUS_READING, collections = listOf("c1"), favorite = true) }
        a.putCollection(ShelfCollection("c1", "Classics", dayAgo))
        a.updateState(plain.id) {
            it.copy(
                position = Position("""{"href":"c0.xhtml"}""", 0.4, "One", dayAgo),
                annotations = listOf(Annotation("n1", Annotation.HIGHLIGHT, "{}", text = "Hello", note = "Mine", createdAt = dayAgo, updatedAt = dayAgo)),
            )
        }
        a.updateSettings { it.copy(fontSize = 1.4, theme = "sepia") }
        a.updateStats { Stats(seconds = mapOf("2026-12-01|${a.device}" to 600L)) }
        Catalogs.addCustom(app, "My shelf", "https://books.example.org/opds")

        val bytes = backup(a, files = true)
        app.getSharedPreferences("catalogs", 0).edit().clear().commit()

        val b = store()
        val r = restore(b, bytes)
        assertEquals(3, r.books)
        assertEquals(1, r.notes)
        assertEquals(3, r.files)
        assertEquals(0, r.skipped)
        val back = b.book(plain.id)!!
        assertEquals(Book.STATUS_READING, back.status)
        assertEquals(listOf("c1"), back.collections)
        assertTrue(back.favorite)
        assertEquals("Classics", b.library.value.collections.single().name)
        assertEquals(0.4, b.state(plain.id).value.position!!.progress, 0.0)
        assertEquals("Mine", b.state(plain.id).value.annotations.single().note)
        assertEquals(1.4, b.settings.value.fontSize, 0.0)
        assertEquals("sepia", b.settings.value.theme)
        assertEquals(600L, b.stats.value.seconds["2026-12-01|${a.device}"])
        assertEquals(listOf("https://books.example.org/opds"), Catalogs.custom(app).map { it.url })
        // The same files: originals by their checksum, the Drive book by its checked readable copy.
        assertEquals(plain.id, Importer.sha256(b.bookFile(plain.id)!!))
        assertEquals(converted.id, Importer.sha256(b.originalFile(converted.id)!!))
        assertNotNull(b.bookFile(converted.id))
        assertNotNull(b.bookFile(drive.id))
        assertEquals("drive-file-1", b.book(drive.id)!!.driveFile)
        assertTrue(b.coverFile(plain.id).exists())
    }

    @Test fun smallBackupLeavesFilesOut() {
        val a = store()
        val plain = runBlocking { importer(a).importFile(epub("Small"), "Small.epub") }
        val bytes = backup(a, files = false)
        assertTrue(Backup.fileBytes(a) > 0)
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
            while (true) { val e = z.nextEntry ?: break; assertFalse(e.name, e.name.startsWith("files/")) }
        }
        val b = store()
        val r = restore(b, bytes)
        assertEquals(1, r.books)
        assertEquals(0, r.files)
        assertNotNull(b.book(plain.id))
        assertNull(b.bookFile(plain.id))
    }

    @Test fun restoreKeepsWhatIsNewerOnThePhone() {
        val a = store()
        a.putBook(book(1, "Old title", at = dayAgo + 1000))
        a.putBook(book(2, "Deleted here later", at = dayAgo + 1000))
        a.putBook(book(3, "Newer in backup", at = dayAgo + 9000))
        a.putBook(book(4, "Only in backup", at = dayAgo + 1000))
        a.updateState(id(1)) {
            it.copy(
                position = Position("{}", 0.3, updatedAt = dayAgo + 1000),
                annotations = listOf(
                    Annotation("a1", Annotation.HIGHLIGHT, "{}", text = "old", createdAt = dayAgo, updatedAt = dayAgo + 1000),
                    Annotation("a2", Annotation.BOOKMARK, "{}", createdAt = dayAgo, updatedAt = dayAgo + 1000),
                ),
            )
        }
        a.updateSettings(local = false) { it.copy(fontSize = 1.4, updatedAt = dayAgo + 1000) }
        val bytes = backup(a, files = false)

        val b = store()
        b.putBook(book(1, "New title", at = dayAgo + 5000))
        b.putBook(book(2, "Deleted here later", at = dayAgo + 3000, deleted = true))
        b.putBook(book(3, "Stale", at = dayAgo + 2000))
        b.updateState(id(1)) {
            it.copy(
                position = Position("{}", 0.8, updatedAt = dayAgo + 5000),
                annotations = listOf(Annotation("a1", Annotation.HIGHLIGHT, "{}", text = "edited", createdAt = dayAgo, updatedAt = dayAgo + 4000)),
            )
        }
        b.updateSettings(local = false) { it.copy(fontSize = 1.1, updatedAt = dayAgo + 2000) }
        restore(b, bytes)

        assertEquals("New title", b.book(id(1))!!.title)
        assertNull(b.book(id(2)))
        assertEquals("Newer in backup", b.book(id(3))!!.title)
        assertEquals("Only in backup", b.book(id(4))!!.title)
        val s = b.state(id(1)).value
        assertEquals(0.8, s.position!!.progress, 0.0)
        assertEquals("edited", s.annotations.first { it.id == "a1" }.text)
        assertTrue(s.annotations.any { it.id == "a2" })
        assertEquals(1.1, b.settings.value.fontSize, 0.0)
        // The restore goes out with the next sync.
        assertTrue(b.sync.value.dirty)
        assertTrue(id(1) in b.dirtyStates())
    }

    @Test fun timesFromTheFutureCannotWinLaterMerges() {
        val future = System.currentTimeMillis() + 10L * 365 * 86_400_000
        val state = """{"id":"${id(1)}","position":{"locator":"{}","progress":7.0,"updatedAt":$future},"annotations":[]}"""
        val bytes = zip(
            manifest(), library(book(1, at = future)), "states/${id(1)}.json" to state.toByteArray(),
            "settings.json" to """{"theme":"dark","updatedAt":$future}""".toByteArray(),
        )
        val b = store()
        restore(b, bytes)
        val now = System.currentTimeMillis()
        assertTrue(b.book(id(1))!!.updatedAt <= now)
        assertTrue(b.book(id(1))!!.addedAt <= now)
        assertTrue(b.state(id(1)).value.position!!.updatedAt <= now)
        assertEquals(1.0, b.state(id(1)).value.position!!.progress, 0.0)
        assertTrue(b.settings.value.updatedAt <= now)
        assertEquals("dark", b.settings.value.theme)
    }

    @Test fun hostileNamesAndFilesAreIgnored() {
        val wrongState = """{"id":"${id(9)}","position":{"locator":"{}","progress":0.5,"updatedAt":$dayAgo}}"""
        val bytes = zip(
            manifest(books = 4, files = 4),
            library(
                book(1), book(2, format = "fb2"), book(3, format = "exe"),
                book(4).copy(driveFile = "../../upload?x=1", driveCover = "ok_id-1"),
            ),
            "../evil.txt" to "x".toByteArray(),
            "states/../../evil.json" to wrongState.toByteArray(),
            "/abs/evil.json" to "x".toByteArray(),
            // A state under another book's name, and one for a book that is not in the backup.
            "states/${id(1)}.json" to wrongState.toByteArray(),
            "states/${id(9)}.json" to wrongState.toByteArray(),
            "files/../../evil.epub" to "x".toByteArray(),
            // Not the file the library names: its checksum differs and it is not a readable copy.
            "files/${id(1)}.epub" to "not the book".toByteArray(),
            // A readable copy that does not open as a book.
            "files/${id(2)}.epub" to "not an epub".toByteArray(),
            "files/${id(4)}.pdf" to "%PDF-1.7 fake".toByteArray(),
        )
        val b = store()
        val r = restore(b, bytes)
        assertEquals(0, r.files)
        assertEquals(3, r.skipped)
        assertNull(b.book(id(3)))
        assertNull(b.book(id(4))!!.driveFile)
        assertEquals("ok_id-1", b.book(id(4))!!.driveCover)
        assertNull(b.state(id(1)).value.position)
        assertFalse(id(9) in b.library.value.books.map { it.id })
        for (i in listOf(1, 2, 4)) assertNull(b.bookFile(id(i)))
        val root = tmp.root
        assertTrue(root.walkTopDown().none { it.name.startsWith("evil") })
        assertTrue(File(root.parentFile, "evil.txt").exists().not())
    }

    @Test fun oversizedEntriesAreRefused() {
        val big = ByteArray(17 * 1024 * 1024) { ' '.code.toByte() }
        val bytes = zip(manifest(), library(book(1)), "states/${id(1)}.json" to big)
        assertThrows(IOException::class.java) { Backup.read(bytes.inputStream()) }
        val bigManifest = zip("biblowl-backup.json" to ByteArray(100 * 1024) { ' '.code.toByte() })
        assertThrows(IOException::class.java) { Backup.read(bigManifest.inputStream()) }
    }

    @Test fun otherFilesAreNotBackups() {
        val epubBytes = epub("Some book").readBytes()
        for (bytes in listOf(ByteArray(0), "%PDF-1.7\n".toByteArray(), epubBytes,
            zip("biblowl-backup.json" to """{"format":"something-else","version":1}""".toByteArray()),
            zip("biblowl-backup.json" to "{not json".toByteArray()))) {
            assertThrows(Backup.NotABackup::class.java) { Backup.read(bytes.inputStream()) }
        }
        // An entry name that is not UTF-8 makes the zip reader throw IllegalArgumentException; it must read as damage.
        val named = zip(manifest(), "AAAA" to "x".toByteArray())
        val at = String(named, Charsets.ISO_8859_1).indexOf("AAAA")
        for (k in 0 until 4) named[at + k] = (0xFF - k).toByte()
        assertThrows(java.util.zip.ZipException::class.java) { Backup.read(named.inputStream()) }
        // A damaged library is a damaged backup, not an empty one that would merge as nothing.
        assertThrows(IOException::class.java) { Backup.read(zip(manifest(), "library.json" to "[".toByteArray()).inputStream()) }
    }

    @Test fun settingsStatsAndCatalogsAreChecked() {
        val settings = """{"font":"x;}</style><script>alert(1)</script>","fontSize":99.0,"theme":"dark","brightness":7.5,
            |"align":"justify","appTheme":"url(x)","language":"tr","autoScrollSpeed":1000,"ttsRate":0.0,"updatedAt":$dayAgo}""".trimMargin()
        val catalogs = """{"custom":[
            |{"name":"Good","url":"https://example.org/opds"},
            |{"name":"Plain","url":"http://example.org/opds"},
            |{"name":"Script","url":"javascript:alert(1)"},
            |{"name":"Space","url":"https://exa mple.org/"},
            |{"name":"No host","url":"https:///opds"},
            |{"name":"Built in","url":"https://www.gutenberg.org/ebooks.opds/"},
            |{"name":"Ctrl\u0001x","url":"https://ctrl.example/opds"}],
            |"hidden":["https://www.gutenberg.org/ebooks.opds/","https://evil.example/"]}""".trimMargin()
        val stats = """{"seconds":{"2026-12-01|dev-1":600,"bad key":5,"2026-12-02|dev-1":999999999,"2026-12-03|dev-1":-5}}"""
        val c = Backup.read(zip(manifest(), library(book(1)), "settings.json" to settings.toByteArray(),
            "catalogs.json" to catalogs.toByteArray(), "stats.json" to stats.toByteArray()).inputStream())
        val s = c.settings!!
        assertEquals("default", s.font)
        assertEquals(3.0, s.fontSize, 0.0)
        assertEquals("dark", s.theme)
        assertEquals(1f, s.brightness, 0f)
        assertEquals("justify", s.align)
        assertEquals("system", s.appTheme)
        assertEquals("tr", s.language)
        assertEquals(10, s.autoScrollSpeed)
        assertEquals(0.25, s.ttsRate, 0.0)
        assertEquals(mapOf("2026-12-01|dev-1" to 600L, "2026-12-02|dev-1" to 86_400L, "2026-12-03|dev-1" to 0L), c.stats.seconds)
        assertEquals(listOf("https://example.org/opds", "https://ctrl.example/opds"), c.catalogs.custom.map { it.url })
        assertEquals("Ctrlx", c.catalogs.custom[1].name)
        assertEquals(listOf("https://www.gutenberg.org/ebooks.opds/"), c.catalogs.hidden)

        val b = store()
        Backup.merge(app, b, c)
        assertEquals(setOf("https://example.org/opds", "https://ctrl.example/opds"), Catalogs.custom(app).map { it.url }.toSet())
        assertEquals(setOf("https://www.gutenberg.org/ebooks.opds/"), Catalogs.hiddenUrls(app))
    }

    /** Random damage to a real backup: reading and restoring may refuse it, but only with an I/O error. */
    @Test fun damagedBackupsFailCleanly() {
        val a = store()
        val plain = runBlocking { importer(a).importFile(epub("Fuzz"), "Fuzz.epub") }
        a.updateState(plain.id) { it.copy(position = Position("{}", 0.2, updatedAt = dayAgo)) }
        val good = backup(a, files = true)
        val rnd = Random(20261226)
        repeat(400) { i ->
            val bad = good.copyOf()
            when (i % 4) {
                0 -> repeat(1 + rnd.nextInt(8)) { bad[rnd.nextInt(bad.size)] = rnd.nextInt(256).toByte() }
                1 -> repeat(1 + rnd.nextInt(3)) { val p = rnd.nextInt(bad.size); bad[p] = (bad[p].toInt() xor (1 shl rnd.nextInt(8))).toByte() }
                2 -> return@repeat check(good.copyOf(rnd.nextInt(good.size)), restore = i % 40 == 2)
                else -> {
                    val from = rnd.nextInt(bad.size); val to = rnd.nextInt(bad.size); val n = rnd.nextInt(64)
                    for (k in 0 until n) if (from + k < bad.size && to + k < bad.size) bad[to + k] = good[from + k]
                }
            }
            check(bad, restore = i % 20 == 0)
        }
    }

    private fun check(bytes: ByteArray, restore: Boolean) {
        try {
            Backup.read(bytes.inputStream())
            if (restore) restore(store(), bytes)
        } catch (_: IOException) {
        } catch (e: Exception) {
            fail("Damaged backup threw ${e::class.java.name}: ${e.message}")
        }
    }

    @Test fun bookWithoutItsFileAsksForIt() {
        app.store.putBook(book(5, "Left behind"))
        app.store.putBook(book(6, "On Drive").copy(driveFile = "drive-6"))
        @Suppress("UNCHECKED_CAST")
        val startup = Class.forName("androidx.startup.InitializationProvider") as Class<android.content.ContentProvider>
        Robolectric.buildContentProvider(startup).create("dev.mainstein.biblowl.androidx-startup")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        while (shadowOf(activity).nextStartedActivity != null) Unit
        activity.open(id(5))
        assertNull(shadowOf(activity).nextStartedActivity)
        // A book on Drive still opens: the reader downloads it.
        activity.open(id(6))
        assertEquals(dev.mainstein.biblowl.reader.ReaderActivity::class.java.name, shadowOf(activity).nextStartedActivity?.component?.className)
    }
}
