package dev.mainstein.openshelf.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Date

/** Notes and highlights as Markdown or plain text, and sharing of generated files. */
object Export {

    fun markdown(book: Book, state: BookState, s: dev.mainstein.openshelf.Strings): String = buildString {
        append("# ").append(book.title).append('\n')
        if (book.author.isNotBlank()) append("*").append(book.author).append("*\n")
        append('\n')
        var chapter = ""
        for (a in state.annotations.filter { !it.deleted }) {
            if (a.chapter.isNotBlank() && a.chapter != chapter) { chapter = a.chapter; append("\n## ").append(chapter).append("\n\n") }
            when (a.kind) {
                Annotation.BOOKMARK -> append("- ").append(s.bookmark).append(" · ").append(percent(a.progress))
                    .append(if (a.text.isNotBlank()) " — ${a.text.take(120)}" else "").append('\n')
                else -> {
                    append("> ").append(a.text.trim().replace("\n", "\n> ")).append('\n')
                    if (a.note.isNotBlank()) append('\n').append(a.note.trim()).append('\n')
                    append("\n<sub>").append(percent(a.progress)).append(" · ").append(date(a.createdAt)).append("</sub>\n\n")
                }
            }
        }
    }

    fun plain(book: Book, state: BookState, s: dev.mainstein.openshelf.Strings): String = buildString {
        append(book.title).append('\n')
        if (book.author.isNotBlank()) append(book.author).append('\n')
        append("\n")
        for (a in state.annotations.filter { !it.deleted }) {
            when (a.kind) {
                Annotation.BOOKMARK -> append("[").append(s.bookmark).append(" ").append(percent(a.progress)).append("] ").append(a.text.take(120)).append("\n\n")
                else -> {
                    append("“").append(a.text.trim()).append("”\n")
                    if (a.note.isNotBlank()) append(s.note).append(": ").append(a.note.trim()).append('\n')
                    append("(").append(a.chapter.ifBlank { percent(a.progress) }).append(")\n\n")
                }
            }
        }
    }

    private fun percent(p: Double) = "%${(p * 100).toInt()}"
    private fun date(t: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM, dev.mainstein.openshelf.Lang.locale).format(Date(t))

    fun shareFile(context: Context, name: String, mime: String, write: (File) -> Unit) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        // File names are limited to 255 bytes; keep the extension when shortening long titles.
        val ext = name.substringAfterLast('.', "")
        val base = name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").take(80).trim()
        val f = File(dir, if (ext.isEmpty()) base else "$base.$ext")
        write(f)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
