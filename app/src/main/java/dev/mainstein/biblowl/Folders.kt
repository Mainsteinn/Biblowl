package dev.mainstein.biblowl

import androidx.core.content.edit
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.mainstein.biblowl.data.Importer

/** Folders on the device that the user asked to watch; new books there are imported automatically. */
object Folders {
    private fun prefs(c: Context) = c.getSharedPreferences("folders", Context.MODE_PRIVATE)

    fun list(c: Context): List<Uri> = prefs(c).getStringSet("trees", emptySet()).orEmpty().map(Uri::parse)

    fun add(c: Context, uri: Uri) = prefs(c).edit { putStringSet("trees", list(c).map { it.toString() }.toSet() + uri.toString()) }

    fun remove(c: Context, uri: Uri) {
        prefs(c).edit { putStringSet("trees", list(c).map { it.toString() }.toSet() - uri.toString()) }
        runCatching { c.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** Imports supported files not seen before; returns how many books were added. */
    suspend fun scan(c: Context, progress: (String) -> Unit): Int {
        val app = App.get(c)
        val seen = prefs(c).getStringSet("seen", emptySet()).orEmpty().toMutableSet()
        var added = 0
        for (tree in list(c)) {
            val files = mutableListOf<Pair<Uri, String>>()
            runCatching { walk(c, tree, DocumentsContract.getTreeDocumentId(tree), files, 0) }
            for ((uri, name) in files) {
                val key = uri.toString()
                if (key in seen) continue
                val ext = name.lowercase().substringAfterLast('.')
                if (ext !in Importer.SUPPORTED && !name.lowercase().endsWith(".fb2.zip")) continue
                progress(name)
                runCatching { app.importer.import(uri, source = "folder") }.onSuccess { added++ }
                seen += key
            }
        }
        prefs(c).edit { putStringSet("seen", seen) }
        return added
    }

    private fun walk(c: Context, tree: Uri, docId: String, out: MutableList<Pair<Uri, String>>, depth: Int) {
        if (depth > 8) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        c.contentResolver.query(children, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
        ), null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getString(0); val name = cur.getString(1) ?: continue; val mime = cur.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) walk(c, tree, id, out, depth + 1)
                else out += DocumentsContract.buildDocumentUriUsingTree(tree, id) to name
            }
        }
    }
}
