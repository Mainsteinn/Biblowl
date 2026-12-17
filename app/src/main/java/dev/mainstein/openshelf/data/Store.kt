package dev.mainstein.openshelf.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * The app's local state: small JSON documents under files/state, book files under files/books
 * and covers under files/covers. Every edit is written at once (atomically) and flags the
 * state as dirty so the next sync uploads it.
 */
class Store(root: File) {

    val booksDir = File(root, "books").apply { mkdirs() }
    val originalsDir = File(root, "originals").apply { mkdirs() }
    val coversDir = File(root, "covers").apply { mkdirs() }
    private val stateDir = File(root, "state").apply { mkdirs() }
    private val bookStateDir = File(stateDir, "books").apply { mkdirs() }

    val device: String = File(stateDir, "device").let { f ->
        f.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
            ?: UUID.randomUUID().toString().take(8).also { f.writeText(it) }
    }

    private val _library = MutableStateFlow(read("library.json", Library.serializer()) ?: Library())
    val library: StateFlow<Library> = _library.asStateFlow()

    private val _settings = MutableStateFlow(read("settings.json", ReaderSettings.serializer()) ?: ReaderSettings())
    val settings: StateFlow<ReaderSettings> = _settings.asStateFlow()

    private val _stats = MutableStateFlow(read("stats.json", Stats.serializer()) ?: Stats())
    val stats: StateFlow<Stats> = _stats.asStateFlow()

    private val _sync = MutableStateFlow(read("sync.json", SyncInfo.serializer()) ?: SyncInfo())
    val sync: StateFlow<SyncInfo> = _sync.asStateFlow()

    private val states = HashMap<String, MutableStateFlow<BookState>>()

    /** Called after any local change that should be synced. */
    var onChange: (() -> Unit)? = null

    // ---- Library -------------------------------------------------------------------------------

    val books: List<Book> get() = _library.value.books.filter { !it.deleted }

    fun book(id: String): Book? = _library.value.books.firstOrNull { it.id == id && !it.deleted }

    fun updateLibrary(local: Boolean = true, f: (Library) -> Library) {
        synchronized(this) {
            val next = f(_library.value)
            if (next == _library.value) return
            _library.value = next
            write("library.json", Library.serializer(), next)
        }
        if (local) changed()
    }

    fun putBook(book: Book) = updateLibrary { lib ->
        lib.copy(books = lib.books.filter { it.id != book.id } + book)
    }

    fun updateBook(id: String, f: (Book) -> Book) = updateLibrary { lib ->
        lib.copy(books = lib.books.map { if (it.id == id) f(it).copy(updatedAt = now()) else it })
    }

    fun deleteBook(id: String) {
        updateBook(id) { it.copy(deleted = true) }
        bookFile(id)?.delete()
        originalFile(id)?.delete()
        coverFile(id).delete()
    }

    fun putCollection(c: ShelfCollection) = updateLibrary { lib ->
        lib.copy(collections = lib.collections.filter { it.id != c.id } + c)
    }

    // ---- Per-book state ------------------------------------------------------------------------

    fun state(id: String): StateFlow<BookState> = stateFlow(id).asStateFlow()

    private fun stateFlow(id: String): MutableStateFlow<BookState> = synchronized(states) {
        require(validId(id)) { "Bad book id" }
        states.getOrPut(id) {
            MutableStateFlow(read("books/$id.json", BookState.serializer()) ?: BookState(id))
        }
    }

    fun updateState(id: String, local: Boolean = true, f: (BookState) -> BookState) {
        val flow = stateFlow(id)
        synchronized(flow) {
            val next = f(flow.value)
            if (next == flow.value) return
            flow.value = next
            write("books/$id.json", BookState.serializer(), next)
        }
        if (local) {
            markStateDirty(id)
            changed()
        }
    }

    fun upsertAnnotation(id: String, a: Annotation) = updateState(id) { s ->
        s.copy(annotations = (s.annotations.filter { it.id != a.id } + a).sortedBy { it.progress })
    }

    fun removeAnnotation(id: String, annotationId: String) = updateState(id) { s ->
        s.copy(annotations = s.annotations.map {
            if (it.id == annotationId) it.copy(deleted = true, updatedAt = now()) else it
        })
    }

    /** Ids of book states changed locally since the last sync. */
    private val dirty: MutableSet<String> by lazy {
        File(stateDir, "dirty").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.toMutableSet() ?: mutableSetOf()
    }

    fun dirtyStates(): Set<String> = synchronized(states) { dirty.toSet() }

    fun clearDirtyStates(ids: Set<String>) = synchronized(states) {
        if (dirty.removeAll(ids)) saveDirty()
    }

    private fun markStateDirty(id: String) = synchronized(states) {
        if (dirty.add(id)) saveDirty()
    }

    private fun saveDirty() {
        val text = dirty.joinToString("\n")
        synchronized(pending) { pending.put("dirty") { text } }
        writer.execute { flush("dirty") }
    }

    // ---- Settings, stats, sync -----------------------------------------------------------------

    fun updateSettings(local: Boolean = true, f: (ReaderSettings) -> ReaderSettings) {
        synchronized(this) {
            val next = f(_settings.value).let { if (local) it.copy(updatedAt = now()) else it }
            if (next == _settings.value) return
            _settings.value = next
            write("settings.json", ReaderSettings.serializer(), next)
        }
        if (local) changed()
    }

    fun updateStats(local: Boolean = true, f: (Stats) -> Stats) {
        synchronized(this) {
            _stats.value = f(_stats.value)
            write("stats.json", Stats.serializer(), _stats.value)
        }
        if (local) changed(soon = false)
    }

    fun updateSync(f: (SyncInfo) -> SyncInfo) = synchronized(this) {
        _sync.value = f(_sync.value)
        write("sync.json", SyncInfo.serializer(), _sync.value)
    }

    private fun changed(soon: Boolean = true) {
        if (!_sync.value.dirty) updateSync { it.copy(dirty = true) }
        if (soon) onChange?.invoke()
    }

    // ---- Files ---------------------------------------------------------------------------------

    fun bookFile(id: String): File? = booksDir.listFiles()?.firstOrNull { it.name.substringBefore('.') == id }

    fun originalFile(id: String): File? = originalsDir.listFiles()?.firstOrNull { it.name.substringBefore('.') == id }

    fun coverFile(id: String) = File(coversDir, "$id.jpg")

    /** Ids of books whose readable file is on this device. */
    fun localIds(): Set<String> = booksDir.list()?.map { it.substringBefore('.') }?.toSet() ?: emptySet()

    // ---- JSON ----------------------------------------------------------------------------------

    private fun <T> read(name: String, s: KSerializer<T>): T? = try {
        File(stateDir, name).takeIf { it.exists() }?.readText()?.let { json.decodeFromString(s, it) }
    } catch (_: Exception) {
        null
    }

    private val pending = LinkedHashMap<String, () -> String>()
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "store").apply { isDaemon = true } }

    /** Saves off the calling thread; bursts of changes to one file collapse into a single write. */
    private fun <T> write(name: String, s: KSerializer<T>, value: T) {
        val first = synchronized(pending) { pending.put(name) { json.encodeToString(s, value) } == null }
        if (first) writer.execute { flush(name) }
    }

    private fun flush(name: String) {
        val text = synchronized(pending) { pending.remove(name) } ?: return
        val f = File(stateDir, name)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text())
        tmp.renameTo(f)
    }

    /** Waits until every queued save has reached the disk. */
    fun awaitWrites() {
        writer.submit {}.get()
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
        fun now() = System.currentTimeMillis()

        /** Book ids are SHA-256 prefixes; anything else (for example from a damaged sync file) is rejected. */
        fun validId(id: String) = id.length == 32 && id.all { it in '0'..'9' || it in 'a'..'f' }

        /** Format the reader opens for a given original format. */
        fun readableExt(format: String) = when (format) {
            "pdf" -> "pdf"
            "cbz", "cbr", "cb7", "zip" -> "cbz"
            "djvu", "djv" -> "djvu"
            else -> "epub"
        }
    }
}
