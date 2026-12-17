package dev.mainstein.openshelf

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
        assertEquals("Pzt", DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
        Lang.apply("en")
        assertEquals("Mon", DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
    }
}
