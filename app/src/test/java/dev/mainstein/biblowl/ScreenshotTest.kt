package dev.mainstein.biblowl

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Importer
import dev.mainstein.biblowl.data.Stats
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the main screens with a sample shelf, for review and for the README. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    init {
        seed()
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun library() = shot("library")

    @Test @Config(qualifiers = "+night")
    fun libraryDark() = shot("library-dark")

    @Test fun addMenu() {
        rule.onNodeWithContentDescription(S.addBooks).performClick()
        rule.mainClock.advanceTimeBy(1000)
        shot("add-menu")
    }

    @Test fun selection() {
        rule.onNodeWithText("Moby-Dick").performTouchInput { longClick() }
        rule.onNodeWithText("Frankenstein").performClick()
        rule.mainClock.advanceTimeBy(600)
        shot("selection")
    }

    @Test fun stats() {
        rule.onNodeWithContentDescription(S.stats).performClick()
        shot("stats")
    }

    @Test fun settings() {
        rule.onNodeWithContentDescription(S.settings).performClick()
        shot("settings")
    }

    @Test fun backup() {
        rule.onNodeWithContentDescription(S.settings).performClick()
        rule.onNodeWithText(S.backUp).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/backup.png")
    }

    @Test fun restore() {
        dev.mainstein.biblowl.ui.Backups.pending.value =
            dev.mainstein.biblowl.ui.Backups.Pending(android.net.Uri.EMPTY, System.currentTimeMillis() - 3 * 86_400_000L, 48, 112, 46)
        rule.waitForIdle()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/restore.png")
        dev.mainstein.biblowl.ui.Backups.pending.value = null
    }

    @Test fun widget() = widgetShot("widget", 110)

    @Test @Config(qualifiers = "+night")
    fun widgetDark() = widgetShot("widget-dark", 170)

    /** The home screen widget at a 4x1 or 4x2 size, on a plain wallpaper. */
    private fun widgetShot(name: String, heightDp: Int) {
        val app = ApplicationProvider.getApplicationContext<App>()
        val d = app.resources.displayMetrics.density
        val widget = dev.mainstein.biblowl.widget.HomeScreen.views(app).apply(app, android.widget.FrameLayout(app))
        val wall = android.widget.FrameLayout(app).apply {
            setBackgroundColor(0xFF6F8399.toInt())
            val pad = (16 * d).toInt()
            setPadding(pad, pad, pad, pad)
            addView(widget, android.widget.FrameLayout.LayoutParams((340 * d).toInt(), (heightDp * d).toInt()))
        }
        val w = ((340 + 32) * d).toInt(); val h = ((heightDp + 32) * d).toInt()
        wall.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        wall.layout(0, 0, w, h)
        // Drawn straight to a bitmap: a widget lives outside any activity.
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        wall.draw(android.graphics.Canvas(bmp))
        java.io.File("build/outputs/roborazzi").mkdirs()
        java.io.File("build/outputs/roborazzi/$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun about() {
        rule.onNodeWithContentDescription(S.settings).performClick()
        rule.onNodeWithText(S.licenses).performScrollTo()
        shot("about")
    }

    @Test fun whatsNew() {
        rule.onNodeWithContentDescription(S.settings).performClick()
        rule.onNodeWithText(S.whatsNew).performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        com.github.takahirom.roborazzi.captureScreenRoboImage("build/outputs/roborazzi/whats-new.png")
    }

    @Test fun catalogs() {
        rule.onNodeWithContentDescription(S.catalog).performClick()
        shot("catalogs")
    }

    companion object {
        private val sample = listOf(
            Triple("Pride and Prejudice", "Jane Austen", 0.42),
            Triple("Moby-Dick", "Herman Melville", 0.0),
            Triple("Frankenstein", "Mary Shelley", 1.0),
            Triple("The Odyssey", "Homer", 0.18),
            Triple("Crime and Punishment", "Fyodor Dostoevsky", 0.0),
            Triple("Middlemarch", "George Eliot", 0.0),
            Triple("Dracula", "Bram Stoker", 1.0),
            Triple("War and Peace", "Leo Tolstoy", 0.07),
            Triple("Jane Eyre", "Charlotte Brontë", 0.0),
        )

        fun seed() {
            val app = ApplicationProvider.getApplicationContext<App>()
            Lang.apply("en")
            val store = app.store
            // The welcome and what's-new notes are covered by NoticesTest; here they would sit on every screen.
            dev.mainstein.biblowl.data.WhatsNew.firstStart(app)
            dev.mainstein.biblowl.data.WhatsNew.markSeen(app, Int.MAX_VALUE)
            if (store.library.value.books.isNotEmpty()) return
            val now = System.currentTimeMillis()
            sample.forEachIndexed { i, (title, author, p) ->
                val id = "%032x".format(i + 1)
                val status = when {
                    p >= 1.0 -> Book.STATUS_FINISHED
                    p > 0 -> Book.STATUS_READING
                    i % 2 == 0 -> Book.STATUS_LATER
                    else -> Book.STATUS_NEW
                }
                store.putBook(
                    Book(
                        id = id, title = title, author = author, format = "epub", fileName = "$id.epub", status = status,
                        progress = p, lastReadAt = if (p > 0) now - i * 3_600_000L else 0, finishedAt = if (p >= 1.0) now - i * 86_400_000L else 0,
                        addedAt = now - i * 60_000L, updatedAt = now,
                    ),
                )
                app.importer.saveCover(id, Importer.generatedCover(title, author, id))
                // On the phone, as most books are; no screen here opens one.
                java.io.File(store.booksDir, "$id.epub").writeText("x")
            }
            val today = LocalDate.now()
            val mins = listOf(34, 52, 0, 21, 45, 63, 28)
            store.updateStats {
                Stats(
                    seconds = mins.mapIndexed { i, m -> today.minusDays((6 - i).toLong()).toString() + "|" + store.device to m * 60L }.toMap(),
                    pages = mapOf(today.toString() + "|" + store.device to 412L),
                )
            }
        }
    }
}
