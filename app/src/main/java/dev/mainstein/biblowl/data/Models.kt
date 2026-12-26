package dev.mainstein.biblowl.data

import kotlinx.serialization.Serializable

/**
 * Everything that is synced lives in these documents. Every mergeable item carries its own
 * [updatedAt] (and a [deleted] tombstone where it can be removed), so two devices that changed
 * different things offline both keep their changes: per item, the newest edit wins.
 */

@Serializable
data class Book(
    /** SHA-256 of the original file, so the same file is the same book on every device. */
    val id: String,
    val title: String,
    val author: String = "",
    val series: String = "",
    val seriesIndex: Double? = null,
    val language: String = "",
    /** Original format, as a lower-case extension: epub, pdf, mobi, azw3, fb2, djvu, cbr… */
    val format: String,
    val fileName: String,
    val size: Long = 0,
    val status: String = STATUS_NEW,
    val collections: List<String> = emptyList(),
    val favorite: Boolean = false,
    val progress: Double = 0.0,
    val lastReadAt: Long = 0,
    val finishedAt: Long = 0,
    val addedAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    /** Drive file ids of the uploaded original and cover, once uploaded. */
    val driveFile: String? = null,
    val driveCover: String? = null,
    /** Catalog the book came from (OPDS), if any. */
    val source: String = "",
) {
    companion object {
        const val STATUS_NEW = "new"
        const val STATUS_READING = "reading"
        const val STATUS_FINISHED = "finished"
        const val STATUS_LATER = "later"
    }
}

@Serializable
data class ShelfCollection(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

@Serializable
data class Library(
    val books: List<Book> = emptyList(),
    val collections: List<ShelfCollection> = emptyList(),
)

@Serializable
data class Position(
    /** Readium Locator JSON, or {"page":n} for DjVu. */
    val locator: String,
    val progress: Double,
    val chapter: String = "",
    val updatedAt: Long,
    val device: String = "",
)

@Serializable
data class Annotation(
    val id: String,
    /** highlight, underline, strike, bookmark */
    val kind: String,
    val locator: String,
    val color: Int = 0,
    /** The marked text, or the first words of the page for a bookmark. */
    val text: String = "",
    val note: String = "",
    val chapter: String = "",
    val progress: Double = 0.0,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
) {
    companion object {
        const val HIGHLIGHT = "highlight"
        const val UNDERLINE = "underline"
        const val STRIKE = "strike"
        const val BOOKMARK = "bookmark"
    }
}

@Serializable
data class BookState(
    val id: String,
    val position: Position? = null,
    val annotations: List<Annotation> = emptyList(),
)

@Serializable
data class ReaderSettings(
    val font: String = "default",
    val fontSize: Double = 1.0,
    val lineHeight: Double = 1.5,
    val margins: Double = 1.0,
    val align: String = "start",
    val hyphens: Boolean = true,
    val publisherStyles: Boolean = false,
    val theme: String = "light",
    val scroll: Boolean = false,
    val twoPages: String = "auto",
    val volumeKeys: Boolean = true,
    val tapZones: String = "edges",
    val keepScreenOn: Boolean = true,
    /** Hides every editing tool in the reader: highlights, notes, bookmarks and deleting. */
    val readOnly: Boolean = false,
    val brightness: Float = -1f,
    val warmth: Float = 0f,
    val autoScrollSpeed: Int = 3,
    val ttsRate: Double = 1.0,
    val ttsPitch: Double = 1.0,
    val appTheme: String = "system",
    /** Material You: take the interface colours from the wallpaper (Android 12+). */
    val dynamicColor: Boolean = false,
    /** "system", "en", "tr", "de" or "fr". */
    val language: String = "system",
    val shelfView: String = "grid",
    val shelfSort: String = "recent",
    val yearlyGoal: Int = 12,
    val dailyGoalMinutes: Int = 20,
    val updatedAt: Long = 0,
)

@Serializable
data class Stats(
    /** "yyyy-MM-dd|device" → seconds read that day on that device. */
    val seconds: Map<String, Long> = emptyMap(),
    /** "yyyy-MM-dd|device" → pages turned that day on that device. */
    val pages: Map<String, Long> = emptyMap(),
)

/** Local bookkeeping for Drive; never uploaded. */
@Serializable
data class SyncInfo(
    val account: String = "",
    val folderId: String = "",
    val remote: Map<String, RemoteFile> = emptyMap(),
    val lastSync: Long = 0,
    val lastError: String = "",
    val dirty: Boolean = false,
)

@Serializable
data class RemoteFile(val id: String, val modified: String)
