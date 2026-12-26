package dev.mainstein.biblowl

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/** Every interface language says everything the English one does, in its own words. */
class LocalesTest {
    private val languages = mapOf("tr" to Turkish, "de" to German, "fr" to French)

    @After fun reset() { Lang.apply("system") }

    private val texts = Strings::class.java.declaredMethods.filter {
        Modifier.isPublic(it.modifiers) && !Modifier.isFinal(it.modifiers) && !it.isSynthetic
    }

    @Test fun everyLanguageOverridesEveryText() {
        assertTrue(texts.size > 200)
        for ((code, l) in languages) {
            val missing = texts.filter { m ->
                runCatching { l.javaClass.getDeclaredMethod(m.name, *m.parameterTypes) }.isFailure
            }.map { it.name }
            assertEquals("$code is missing", emptyList<String>(), missing)
        }
    }

    @Test fun textsAreFilledInAndPluralsWork() {
        val english = Strings()
        for ((code, l) in languages) {
            for (m in texts.filter { it.parameterCount == 0 && it.returnType == String::class.java }) {
                val v = m.invoke(l) as String
                assertTrue("$code ${m.name} is empty", v.isNotBlank())
                assertTrue("$code ${m.name} has stray markup", '$' !in v && "\\n" !in v)
            }
            assertEquals(code, english.colorNames.size, l.colorNames.size)
            assertEquals(code, english.welcomeLines.size, l.welcomeLines.size)
            if (code != "tr") assertNotEquals("$code singular", l.imported(1), l.imported(2).replace('2', '1')) // Turkish has no plural after numbers
            assertTrue(code, l.restoreSummary("1.1.2026", 3, 1, 2).contains("3"))
        }
    }

    @Test fun languageSettingPicksStringsAndDates() {
        for ((code, l) in languages) {
            Lang.apply(code)
            assertTrue(code, S === l)
            assertEquals(code, Lang.locale.language)
        }
        Lang.apply("en")
        assertTrue(S !is Turkish && S !is German && S !is French)
    }
}
