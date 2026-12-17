package dev.mainstein.openshelf

import dev.mainstein.openshelf.data.Annotation
import dev.mainstein.openshelf.data.Book
import dev.mainstein.openshelf.data.BookState
import dev.mainstein.openshelf.data.Library
import dev.mainstein.openshelf.data.Merge
import dev.mainstein.openshelf.data.Position
import dev.mainstein.openshelf.data.ReaderSettings
import dev.mainstein.openshelf.data.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeTest {
    private fun hex(id: String) = id.padStart(32, '0')

    private fun book(id: String, t: Long, title: String = id, deleted: Boolean = false) =
        Book(id = if (id.length == 1) hex(id.replace('b', 'e').replace('c', 'f').replace('a', 'd')) else id, title = title, format = "epub", fileName = "$id.epub", addedAt = 1, updatedAt = t, deleted = deleted)

    private fun note(id: String, t: Long, text: String = "", deleted: Boolean = false) =
        Annotation(id = id, kind = Annotation.HIGHLIGHT, locator = "{}", text = text, createdAt = 1, updatedAt = t, deleted = deleted)

    @Test fun libraryKeepsNewestPerBookAndUnionsTheRest() {
        val local = Library(listOf(book("a", 10, "old"), book("b", 5)))
        val remote = Library(listOf(book("a", 20, "new"), book("c", 7)))
        val m = Merge.library(local, remote)
        assertEquals(3, m.books.size)
        assertEquals("new", m.books.first { it.id == hex("d") }.title)
    }

    @Test fun deletionWinsOnlyWhenNewer() {
        val m1 = Merge.library(Library(listOf(book("a", 10))), Library(listOf(book("a", 20, deleted = true))))
        assertTrue(m1.books.first().deleted)
        val m2 = Merge.library(Library(listOf(book("a", 30))), Library(listOf(book("a", 20, deleted = true))))
        assertTrue(!m2.books.first().deleted)
    }

    @Test fun malformedIdsAreDropped() {
        val m = Merge.library(Library(), Library(listOf(book("../../etc", 1), book("a", 1))))
        assertEquals(listOf(hex("d")), m.books.map { it.id })
    }

    @Test fun statePositionAndAnnotationsMergeIndependently() {
        val a = BookState("x", Position("{}", 0.2, updatedAt = 100), listOf(note("n1", 5, "local"), note("n2", 5)))
        val b = BookState("x", Position("{}", 0.6, updatedAt = 50), listOf(note("n1", 9, "remote"), note("n3", 1)))
        val m = Merge.state(a, b)
        assertEquals(0.2, m.position!!.progress, 0.0)
        assertEquals(setOf("n1", "n2", "n3"), m.annotations.map { it.id }.toSet())
        assertEquals("remote", m.annotations.first { it.id == "n1" }.text)
    }

    @Test fun settingsNewestWins() {
        val m = Merge.settings(ReaderSettings(fontSize = 1.2, updatedAt = 5), ReaderSettings(fontSize = 1.6, updatedAt = 9))
        assertEquals(1.6, m.fontSize, 0.0)
    }

    @Test fun statsKeepLargestValuePerDayAndDevice() {
        val a = Stats(seconds = mapOf("2026-12-01|p" to 300L, "2026-12-02|p" to 60L))
        val b = Stats(seconds = mapOf("2026-12-01|p" to 120L, "2026-12-01|t" to 90L))
        val m = Merge.stats(a, b)
        assertEquals(300L, m.seconds["2026-12-01|p"])
        assertEquals(90L, m.seconds["2026-12-01|t"])
        assertEquals(3, m.seconds.size)
    }
}
