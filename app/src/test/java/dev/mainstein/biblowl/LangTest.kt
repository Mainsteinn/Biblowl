package dev.mainstein.biblowl

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

class LangTest {
    @After fun reset() { Lang.apply("system") }

    @Test fun dayNamesFollowChosenLanguage() {
        Lang.apply("tr")
        assertEquals("Pzt", DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, Lang.locale))
        Lang.apply("en")
        assertEquals("Mon", DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, Lang.locale))
    }

    @Test fun everyHighlightColourHasAName() {
        for (l in listOf("en", "tr")) {
            Lang.apply(l)
            assertEquals(l, dev.mainstein.biblowl.reader.Marks.colors.size, S.colorNames.size)
        }
    }
}
