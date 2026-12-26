package dev.mainstein.biblowl.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.drawable.IconCompat
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.MainActivity
import dev.mainstein.biblowl.R
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Importer
import dev.mainstein.biblowl.data.Store
import dev.mainstein.biblowl.reader.ReaderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** What Biblowl puts on the home screen: the Continue reading widget and recent books on the app icon. */
object HomeScreen {
    private const val SHORTCUTS = 4
    private const val PREFIX = "book-"

    private fun prefs(c: Context) = c.getSharedPreferences("device", Context.MODE_PRIVATE)

    /** Recent books on the app icon; off keeps book titles out of the launcher and its search. */
    fun shortcutsOn(c: Context) = prefs(c).getBoolean("shortcuts", true)

    fun setShortcutsOn(c: Context, on: Boolean) {
        prefs(c).edit { putBoolean("shortcuts", on) }
        val app = App.get(c)
        app.scope.launch(Dispatchers.IO) { updateShortcuts(app, app.store.books) }
    }

    /** The book the widget shows: the one read most recently, as on the shelf. */
    fun current(books: List<Book>) = books.filter { it.status == Book.STATUS_READING }.maxByOrNull { it.lastReadAt }

    fun recent(books: List<Book>) = books.filter { it.lastReadAt > 0 }.sortedByDescending { it.lastReadAt }.take(SHORTCUTS)

    private data class WidgetKey(val id: String?, val title: String, val author: String, val percent: Int, val cover: Long, val lang: String)
    private data class ShortcutKey(val books: List<Pair<String, String>>, val all: Set<String>, val on: Boolean, val lang: String)

    /** Keeps the widget and the shortcuts in step with the library while the app runs. */
    fun watch(app: App) {
        val store = app.store
        var widget: WidgetKey? = null
        var shortcuts: ShortcutKey? = null
        app.scope.launch(Dispatchers.IO) {
            combine(store.library, store.settings) { lib, s -> lib.books.filter { !it.deleted } to s.language }
                .debounce(1000)
                .collect { (books, lang) ->
                    val b = current(books)
                    val wk = WidgetKey(b?.id, b?.title.orEmpty(), b?.author.orEmpty(), percent(b), b?.let { store.coverFile(it.id).lastModified() } ?: 0, lang)
                    if (wk != widget) runCatching { updateWidgets(app) }.onSuccess { widget = wk }
                    val sk = ShortcutKey(recent(books).map { it.id to it.title }, books.map { it.id }.toSet(), shortcutsOn(app), lang)
                    if (sk != shortcuts) runCatching { updateShortcuts(app, books) }.onSuccess { shortcuts = sk }
                }
        }
    }

    private fun percent(b: Book?) = ((b?.progress ?: 0.0) * 100).toInt().coerceIn(0, 100)

    // ---- Widget ------------------------------------------------------------------------------------

    fun updateWidgets(c: Context) {
        val mgr = AppWidgetManager.getInstance(c) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(c, ContinueWidget::class.java))
        if (ids.isNotEmpty()) mgr.updateAppWidget(ids, views(c))
    }

    fun views(c: Context): RemoteViews {
        val store = App.get(c).store
        val b = current(store.books)
        val v = RemoteViews(c.packageName, R.layout.widget_continue)
        if (b == null) {
            v.setTextViewText(R.id.widget_label, c.getString(R.string.app_name))
            v.setTextViewText(R.id.widget_title, S.widgetEmpty)
            v.setTextViewText(R.id.widget_author, S.widgetEmptySub)
            v.setViewVisibility(R.id.widget_author, View.VISIBLE)
            v.setViewVisibility(R.id.widget_progress_row, View.GONE)
            v.setImageViewResource(R.id.widget_cover, R.mipmap.ic_launcher)
            v.setContentDescription(R.id.widget_root, S.widgetEmpty + ". " + S.widgetEmptySub)
            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
                c, 0, home(c), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ))
        } else {
            val p = percent(b)
            v.setTextViewText(R.id.widget_label, S.continueReading)
            v.setTextViewText(R.id.widget_title, b.title)
            v.setTextViewText(R.id.widget_author, b.author)
            v.setViewVisibility(R.id.widget_author, if (b.author.isBlank()) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.widget_progress_row, View.VISIBLE)
            v.setProgressBar(R.id.widget_progress, 100, p, false)
            v.setTextViewText(R.id.widget_percent, S.percent(p))
            v.setImageViewBitmap(R.id.widget_cover, cover(c, store, b, 320))
            v.setContentDescription(R.id.widget_root, "${S.continueReading}: ${b.title}, ${S.percent(p)}")
            v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivities(
                c, 1, arrayOf(home(c), reader(c, b.id)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ))
        }
        return v
    }

    /** The library under the reader, so Back leads there; a fresh task, as a launcher shortcut starts one. */
    private fun home(c: Context) = Intent(c, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    private fun reader(c: Context, id: String) = Intent(c, ReaderActivity::class.java).setAction(Intent.ACTION_VIEW)
        .putExtra(ReaderActivity.EXTRA_BOOK, id)

    // ---- Shortcuts ---------------------------------------------------------------------------------

    fun updateShortcuts(c: Context, books: List<Book>) {
        val store = App.get(c).store
        val live = books.map { PREFIX + it.id }.toSet()
        val pinned = ShortcutManagerCompat.getShortcuts(c, ShortcutManagerCompat.FLAG_MATCH_PINNED).filter { it.id.startsWith(PREFIX) }
        // A pinned shortcut stays on the home screen; it is greyed out while its book is gone.
        val gone = pinned.map { it.id }.filter { it !in live }
        if (gone.isNotEmpty()) ShortcutManagerCompat.disableShortcuts(c, gone, S.bookGone)
        val back = pinned.filter { !it.isEnabled && it.id in live }
        if (back.isNotEmpty()) {
            val byId = books.associateBy { PREFIX + it.id }
            ShortcutManagerCompat.enableShortcuts(c, back.mapNotNull { s -> byId[s.id]?.let { shortcut(c, store, it, 0) } })
        }
        if (!shortcutsOn(c)) {
            ShortcutManagerCompat.removeAllDynamicShortcuts(c)
            return
        }
        val max = minOf(SHORTCUTS, ShortcutManagerCompat.getMaxShortcutCountPerActivity(c).coerceAtLeast(1))
        ShortcutManagerCompat.setDynamicShortcuts(c, recent(books).take(max).mapIndexed { i, b -> shortcut(c, store, b, i) })
    }

    private fun shortcut(c: Context, store: Store, b: Book, rank: Int): ShortcutInfoCompat {
        val label = b.title.ifBlank { b.fileName }.ifBlank { c.getString(R.string.app_name) }
        return ShortcutInfoCompat.Builder(c, PREFIX + b.id)
            .setShortLabel(label.take(24))
            .setLongLabel(label.take(48))
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon(c, store, b)))
            .setIntents(arrayOf(home(c), reader(c, b.id)))
            .setRank(rank)
            .build()
    }

    fun reportOpened(c: Context, id: String) {
        if (shortcutsOn(c)) runCatching { ShortcutManagerCompat.reportShortcutUsed(c, PREFIX + id) }
    }

    // ---- Pictures ----------------------------------------------------------------------------------

    /** The book's cover, small enough for the launcher, with rounded corners. */
    private fun cover(c: Context, store: Store, b: Book, height: Int): Bitmap {
        val src = decode(store.coverFile(b.id).path, height) ?: Importer.generatedCover(b.title, b.author, b.id)
        val w = (src.width * height / src.height.toFloat()).toInt().coerceIn(1, height)
        val scaled = src.scale(w, height)
        val out = createBitmap(w, height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        val r = 6 * c.resources.displayMetrics.density * height / 320f
        Canvas(out).drawRoundRect(RectF(0f, 0f, w.toFloat(), height.toFloat()), r, r, paint)
        return out
    }

    /** An adaptive icon: the cover on a paper square, inside the area every launcher mask keeps. */
    private fun icon(c: Context, store: Store, b: Book): Bitmap {
        val size = 216
        val book = cover(c, store, b, 108)
        val out = createBitmap(size, size)
        val canvas = Canvas(out)
        canvas.drawColor(c.getColor(R.color.widget_track))
        canvas.drawBitmap(book, (size - book.width) / 2f, (size - book.height) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun decode(path: String, height: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= height) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** The Continue reading widget; its content comes from [HomeScreen]. */
class ContinueWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        App.get(context).scope.launch(Dispatchers.IO) {
            try {
                runCatching { manager.updateAppWidget(ids, HomeScreen.views(context)) }
            } finally {
                pending?.finish()
            }
        }
    }
}
