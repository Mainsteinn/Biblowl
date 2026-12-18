package dev.mainstein.openshelf.data

/** Pure merge rules for synced documents; see [Book] for the idea. */
object Merge {

    fun library(a: Library, b: Library) = Library(
        books = byId(a.books.mapNotNull(::sane), b.books.mapNotNull(::sane), { it.id }, { it.updatedAt }),
        collections = byId(a.collections, b.collections, { it.id }, { it.updatedAt }),
    )

    /**
     * Drops or repairs entries that could not have come from this app: a bad id or format would end up
     * in file names, and a bad Drive id in request URLs.
     */
    fun sane(b: Book): Book? {
        if (!Store.validId(b.id)) return null
        if (b.format !in dev.mainstein.openshelf.data.Importer.SUPPORTED && b.format != "djvu") return null
        return b.copy(
            driveFile = b.driveFile?.takeIf { dev.mainstein.openshelf.sync.Drive.validId(it) },
            driveCover = b.driveCover?.takeIf { dev.mainstein.openshelf.sync.Drive.validId(it) },
        )
    }

    fun state(a: BookState, b: BookState) = BookState(
        id = a.id,
        position = listOfNotNull(a.position, b.position).maxByOrNull { it.updatedAt },
        annotations = byId(a.annotations, b.annotations, { it.id }, { it.updatedAt })
            .sortedBy { it.progress },
    )

    fun settings(a: ReaderSettings, b: ReaderSettings) = if (b.updatedAt > a.updatedAt) b else a

    fun stats(a: Stats, b: Stats) = Stats(
        seconds = maxPerKey(a.seconds, b.seconds),
        pages = maxPerKey(a.pages, b.pages),
    )

    private fun maxPerKey(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> {
        val out = HashMap(a)
        for ((k, v) in b) out[k] = maxOf(out[k] ?: 0L, v)
        return out
    }

    /** Union by id; when both sides have an item, the newer one wins (ties keep [a]). */
    fun <T> byId(a: List<T>, b: List<T>, id: (T) -> String, time: (T) -> Long): List<T> {
        val out = LinkedHashMap<String, T>()
        for (x in a) out[id(x)] = x
        for (x in b) {
            val cur = out[id(x)]
            if (cur == null || time(x) > time(cur)) out[id(x)] = x
        }
        return out.values.toList()
    }
}
