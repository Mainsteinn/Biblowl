package dev.mainstein.biblowl.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.BookState
import dev.mainstein.biblowl.data.Library
import dev.mainstein.biblowl.data.Merge
import dev.mainstein.biblowl.data.ReaderSettings
import dev.mainstein.biblowl.data.RemoteFile
import dev.mainstein.biblowl.data.Stats
import dev.mainstein.biblowl.data.Store
import dev.mainstein.biblowl.data.SyncInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Two-way sync with Google Drive. Sync documents (library, settings, statistics and one file
 * per book with its position and annotations) live in the hidden app-data folder; book files
 * live in a visible "Biblowl" folder and covers in app-data, so other devices show the
 * shelf with covers before any book is downloaded.
 */
class Sync(private val context: Context, private val store: Store) {

    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    val enabled get() = store.sync.value.account.isNotEmpty()

    suspend fun run(): Result<Unit> = mutex.withLock {
        if (!enabled) return Result.success(Unit)
        _running.value = true
        // Clear the flag before syncing, so that edits made while the sync runs mark it dirty again.
        val wasDirty = store.sync.value.dirty
        store.updateSync { it.copy(dirty = false) }
        try {
            withContext(Dispatchers.IO) { syncOnce(Drive(DriveAuth.token(context)), wasDirty) }
            store.updateSync { it.copy(lastSync = Store.now(), lastError = "") }
            Result.success(Unit)
        } catch (e: Exception) {
            store.updateSync { it.copy(lastError = e.message ?: e.javaClass.simpleName, dirty = it.dirty || wasDirty) }
            Result.failure(e)
        } finally {
            _running.value = false
        }
    }

    private fun <T> Drive.fetch(f: DriveFile, s: KSerializer<T>): T? =
        runCatching { Store.json.decodeFromString(s, download(f.id).decodeToString()) }.getOrNull()

    private suspend fun syncOnce(drive: Drive, dirty: Boolean) {
        val info = store.sync.value
        val folder = info.folderId.ifEmpty { drive.folder(FOLDER, LEGACY_FOLDER).also { id -> store.updateSync { it.copy(folderId = id) } } }
        val remote = drive.list("trashed = false", appData = true).associateBy { it.name }
        val seen = HashMap(info.remote)
        fun changed(f: DriveFile) = seen[f.name]?.modified != f.modified

        suspend fun <T> doc(name: String, s: KSerializer<T>, local: () -> T, merge: (T, T) -> T, save: (T) -> Unit, force: Boolean) {
            val r = remote[name]
            var merged = local()
            var remoteValue: T? = null
            if (r != null && changed(r)) {
                remoteValue = drive.fetch(r, s)
                if (remoteValue != null) { merged = merge(merged, remoteValue); save(merged) }
            }
            val needsUpload = r == null || force || (remoteValue != null && remoteValue != merged)
            if (needsUpload) {
                val bytes = Store.json.encodeToString(s, merged).toByteArray()
                val f = if (r == null) drive.createAppData(name, bytes) else drive.updateBytes(r.id, bytes)
                seen[name] = RemoteFile(f.id, f.modified)
            } else if (r != null) seen[name] = RemoteFile(r.id, r.modified)
        }

        // Settings and statistics.
        doc("settings.json", ReaderSettings.serializer(), { store.settings.value }, Merge::settings,
            { v -> store.updateSettings(local = false) { v } }, force = dirty && store.settings.value.updatedAt > info.lastSync)
        doc("stats.json", Stats.serializer(), { store.stats.value }, Merge::stats,
            { v -> store.updateStats(local = false) { v } }, force = dirty)

        // Per-book states: download what changed elsewhere, upload what changed here.
        val dirtyStates = store.dirtyStates()
        // Cleared up front so that edits made during the sync are kept for the next one.
        store.clearDirtyStates(dirtyStates)
        val stateNames = remote.keys.filter { it.startsWith("book-") && it.endsWith(".json") }.toSet() +
            dirtyStates.map { "book-$it.json" }
        for (name in stateNames) {
            val id = name.removePrefix("book-").removeSuffix(".json")
            if (!Store.validId(id)) continue
            try {
                doc(name, BookState.serializer(), { store.state(id).value }, Merge::state,
                    { v -> store.updateState(id, local = false) { v } }, force = id in dirtyStates)
            } catch (e: Exception) {
                dirtyStates.forEach(store::markStateDirty)
                throw e
            }
        }

        // Library first pass: learn about books added on other devices.
        doc("library.json", Library.serializer(), { store.library.value }, Merge::library,
            { v -> store.updateLibrary(local = false) { v } }, force = dirty)

        // Book files and covers.
        var libraryChanged = false
        var failed: Exception? = null
        for (book in store.library.value.books) {
            if (book.deleted) {
                if (book.driveFile != null) {
                    // Already gone on Drive is fine; anything else is retried on the next sync.
                    runCatching { drive.trash(book.driveFile) }
                    book.driveCover?.let { runCatching { drive.trash(it) } }
                    store.updateLibrary(local = false) { lib -> lib.copy(books = lib.books.map { if (it.id == book.id) it.copy(driveFile = null, driveCover = null) else it }) }
                    libraryChanged = true
                }
                continue
            }
            var b = book
            // One book that fails to upload must not hold back the rest of the shelf.
            try {
            if (b.driveFile == null) {
                val original = store.originalFile(b.id)
                if (original != null) {
                    val name = fileName(b)
                    val f = drive.create(name, mime(b.format), folder, mapOf("shelfId" to b.id), original.length()) { original.inputStream() }
                    b = b.copy(driveFile = f.id)
                    original.delete()
                }
            }
            val cover = store.coverFile(b.id)
            if (b.driveCover == null && cover.exists()) {
                val f = drive.create("cover-${b.id}.jpg", "image/jpeg", "appDataFolder", emptyMap(), cover.length()) { cover.inputStream() }
                b = b.copy(driveCover = f.id)
            } else if (b.driveCover != null && !cover.exists()) {
                runCatching { drive.downloadTo(b.driveCover!!, cover) }.onFailure { cover.delete() }
            }
            } catch (e: DriveAuth.NeedsSignIn) {
                throw e
            } catch (e: Exception) {
                failed = e
            }
            if (b != book) {
                // Drive ids are bookkeeping, not an edit: keep the book's updatedAt.
                store.updateLibrary(local = false) { lib -> lib.copy(books = lib.books.map { if (it.id == b.id) b else it }) }
                libraryChanged = true
            }
        }
        if (libraryChanged) {
            val r = remote["library.json"] ?: seen["library.json"]?.let { DriveFile(it.id, "library.json", it.modified, 0, emptyMap()) }
            val bytes = Store.json.encodeToString(Library.serializer(), store.library.value).toByteArray()
            val f = if (r == null) drive.createAppData("library.json", bytes) else drive.updateBytes(r.id, bytes)
            seen["library.json"] = RemoteFile(f.id, f.modified)
        }
        store.updateSync { it.copy(remote = seen) }
        failed?.let { throw it }
    }

    /** Downloads a synced book that is not on this device yet. */
    suspend fun download(book: Book, onProgress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        val id = book.driveFile ?: error("This book is not on Drive yet.")
        val drive = Drive(DriveAuth.token(context))
        val tmp = File(context.cacheDir, "dl-${book.id}.${book.format}")
        try {
            onProgress(book.title)
            drive.downloadTo(id, tmp)
            App.get(context).importer.restore(book, tmp)
        } finally {
            tmp.delete()
        }
    }

    suspend fun connect(): String = withContext(Dispatchers.IO) {
        val email = Drive(DriveAuth.token(context)).user()
        store.updateSync { SyncInfo(account = email.ifEmpty { "Google" }, dirty = true) }
        email
    }

    fun disconnect() = store.updateSync { SyncInfo() }

    companion object {
        const val FOLDER = "Biblowl"

        /** The folder name before the app was renamed; an existing one is reused. */
        const val LEGACY_FOLDER = "Open Shelf"

        fun fileName(b: Book): String {
            val base = listOf(b.title, b.author).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { b.fileName.substringBeforeLast('.') }
            return base.replace(Regex("[\\\\/:*?\"<>|]"), " ").take(120).trim() + "." + b.format
        }

        fun mime(format: String) = when (format) {
            "epub" -> "application/epub+zip"
            "pdf" -> "application/pdf"
            "djvu" -> "image/vnd.djvu"
            "txt" -> "text/plain"
            "html", "htm", "xhtml" -> "text/html"
            "rtf" -> "application/rtf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "fb2" -> "application/x-fictionbook+xml"
            "mobi", "azw", "azw3", "prc" -> "application/x-mobipocket-ebook"
            "cbz" -> "application/vnd.comicbook+zip"
            "cbr" -> "application/vnd.comicbook-rar"
            else -> "application/octet-stream"
        }

        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Soon after a local change, debounced so that a reading session does not upload on every page. */
        fun schedule(context: Context, delaySeconds: Long = 30) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "sync", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).setInitialDelay(delaySeconds, TimeUnit.SECONDS).build(),
            )
        }

        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "sync-periodic", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(network).build(),
            )
        }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val r = App.get(applicationContext).sync.run()
        val e = r.exceptionOrNull()
        return when {
            e == null -> Result.success()
            e is DriveAuth.NeedsSignIn -> Result.failure()
            runAttemptCount < 3 -> Result.retry()
            else -> Result.failure()
        }
    }
}
