package dev.mainstein.biblowl

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.reader.ReaderActivity
import dev.mainstein.biblowl.widget.ContinueWidget
import dev.mainstein.biblowl.widget.HomeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/** The Continue reading widget and the recent-book shortcuts follow the library, and never open a book that is not there. */
@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private val now = System.currentTimeMillis()

    @Before fun english() { Lang.apply("en") }

    private fun book(n: Int, title: String, read: Long, status: String = Book.STATUS_READING, progress: Double = 0.42) = Book(
        id = "%032x".format(n), title = title, author = "Author $n", format = "epub", fileName = "b$n.epub", status = status,
        progress = progress, lastReadAt = read, addedAt = now - 86_400_000L, updatedAt = now,
    )

    /**
     * The provider fills the widget in the background, as on a phone. Wait for the expected title rather than
     * updating it again from here: the test widget manager is not safe to touch from two threads at once.
     */
    private fun widget(expected: String, description: String? = null): View {
        val shadow = shadowOf(AppWidgetManager.getInstance(app))
        val id = shadow.createWidget(ContinueWidget::class.java, R.layout.widget_continue)
        fun done(v: View) = v.findViewById<TextView>(R.id.widget_title).text?.toString() == expected &&
            (description == null || v.findViewById<View>(R.id.widget_root).contentDescription == description)
        val until = System.currentTimeMillis() + 10_000
        while (!done(shadow.getViewFor(id)) && System.currentTimeMillis() < until) Thread.sleep(20)
        // A later update from the library watcher may still be applying; let it finish.
        Thread.sleep(1_500)
        return shadow.getViewFor(id)
    }

    @Test fun widgetShowsTheBookBeingRead() {
        app.store.putBook(book(1, "Older", now - 5_000))
        app.store.putBook(book(2, "Dracula", now - 1_000, progress = 0.63))
        app.store.putBook(book(3, "Finished", now, status = Book.STATUS_FINISHED, progress = 1.0))
        val v = widget("Dracula", "${S.continueReading}: Dracula, 63%")
        assertEquals("Dracula", v.findViewById<TextView>(R.id.widget_title).text.toString())
        assertEquals("Author 2", v.findViewById<TextView>(R.id.widget_author).text.toString())
        assertEquals(63, v.findViewById<ProgressBar>(R.id.widget_progress).progress)
        assertEquals("63%", v.findViewById<TextView>(R.id.widget_percent).text.toString())
        assertEquals("${S.continueReading}: Dracula, 63%", v.findViewById<View>(R.id.widget_root).contentDescription)
    }

    @Test fun widgetWithNothingInProgressOpensTheLibrary() {
        val v = widget(S.widgetEmpty)
        assertEquals(S.widgetEmpty, v.findViewById<TextView>(R.id.widget_title).text.toString())
        assertEquals(View.GONE, v.findViewById<View>(R.id.widget_progress_row).visibility)
    }

    @Test fun shortcutsListRecentBooksUnlessTurnedOff() {
        for (i in 1..6) app.store.putBook(book(i, "Book $i", now - i * 1_000L))
        app.store.putBook(book(7, "Never opened", 0, status = Book.STATUS_NEW))
        HomeScreen.updateShortcuts(app, app.store.books)
        val list = ShortcutManagerCompat.getDynamicShortcuts(app).sortedBy { it.rank }
        assertEquals((1..4).map { "book-%032x".format(it) }, list.map { it.id })
        assertEquals("Book 1", list.first().shortLabel.toString())
        // Back from the book leads to the library.
        val intents = list.first().intents
        assertEquals(MainActivity::class.java.name, intents.first().component?.className)
        assertEquals(ReaderActivity::class.java.name, intents.last().component?.className)
        assertEquals("%032x".format(1), intents.last().getStringExtra(ReaderActivity.EXTRA_BOOK))

        HomeScreen.setShortcutsOn(app, false)
        HomeScreen.updateShortcuts(app, app.store.books)
        assertTrue(ShortcutManagerCompat.getDynamicShortcuts(app).isEmpty())
    }

    @Test fun readerExplainsAMissingFile() {
        app.store.putBook(book(8, "Left behind", now))
        val intent = Intent(app, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK, "%032x".format(8))
        // Opening starts in onCreate; idling further would run the reader's animations forever.
        val a = Robolectric.buildActivity(ReaderActivity::class.java, intent).create().get()
        assertEquals(S.fileMissing, ShadowToast.getTextOfLatestToast())
        assertTrue(a.isFinishing)
    }
}
