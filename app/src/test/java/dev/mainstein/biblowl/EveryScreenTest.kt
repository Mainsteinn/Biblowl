package dev.mainstein.biblowl

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every screen as a screen reader and a large system font find it: whatever can be touched has a name and a
 * finger-sized target, a choice says whether it is chosen, and no interface text is cut off.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h5000dp-mdpi")
class EveryScreenTest : ScreenRules("tr", 1.5f)

/** German has the longest words; a small phone is where they would be cut. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h5000dp-mdpi")
class EveryScreenGermanTest : ScreenRules("de", 1.3f)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h5000dp-mdpi")
class EveryScreenFrenchTest : ScreenRules("fr", 1.3f)

abstract class ScreenRules(language: String, fontScale: Float) {
    private val locale = java.util.Locale.getDefault()

    init {
        ScreenshotTest.seed()
        // The language by the app's own setting: a device locale would stay with Lang for the later tests.
        androidx.test.core.app.ApplicationProvider.getApplicationContext<App>().store.updateSettings { it.copy(language = language) }
        Lang.apply(language)
        RuntimeEnvironment.setFontScale(fontScale)
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** The chosen locale must not leak into the tests that run after this one in the same sandbox. */
    @org.junit.After fun restore() {
        java.util.Locale.setDefault(locale)
        RuntimeEnvironment.setFontScale(1f)
        Lang.apply("en")
    }

    /** Book titles and authors may be shortened on the shelf; the interface itself may not. */
    private val bookTexts = ScreenshotTest.sample.flatMap { (t, a, _) -> listOf(t, a) }.toSet()

    @Test fun everyScreen() {
        val found = mutableListOf<String>()
        fun look(where: String) {
            rule.waitForIdle()
            found += problems(where)
        }
        look("library")
        rule.onNodeWithContentDescription(S.addBooks).performClick()
        rule.mainClock.advanceTimeBy(1000)
        look("add menu")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        for (tab in listOf(S.catalog, S.stats, S.settings)) {
            rule.onNodeWithContentDescription(tab).performClick()
            look(tab)
        }
        rule.onNodeWithText(S.backUp).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        look("backup")
        assertEquals("", found.distinct().joinToString("\n"))
    }

    private fun problems(where: String): List<String> {
        val d = rule.density.density
        val stops = rule.onAllNodes(SemanticsMatcher("stop") { n ->
            SemanticsActions.OnClick in n.config || SemanticsProperties.ToggleableState in n.config || SemanticsActions.SetText in n.config
        }).fetchSemanticsNodes()
        val named = stops.mapNotNull { n ->
            val c = n.config
            val name = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString("") +
                c.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("")
            val role = c.getOrNull(SemanticsProperties.Role)
            val t = n.touchBoundsInRoot
            when {
                name.isBlank() -> "$where: nothing to read at ${n.boundsInRoot}"
                (role == Role.RadioButton || role == Role.Tab) && SemanticsProperties.Selected !in c -> "$where: chosen or not? $name"
                SemanticsProperties.ToggleableState in c && role == null -> "$where: what kind of switch? $name"
                t.width < 47.5f * d || t.height < 47.5f * d -> "$where: too small to touch (${(t.width / d).toInt()}x${(t.height / d).toInt()}dp) $name"
                else -> null
            }
        }
        val cut = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes().mapNotNull { n -> cutText(n)?.takeIf { it !in bookTexts }?.let { "$where: cut off: $it" } }
        return named + cut
    }

    private fun cutText(n: SemanticsNode): String? {
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty()
        val lines = mutableListOf<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }
        return text.takeIf { lines.any { l -> l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1) || l.didOverflowHeight || brokenWord(l) } || pushedOut(n) }
    }

    /** Text laid out wider than the room it is shown in, so its end is hidden, unless it sits in a row meant to scroll sideways. */
    private fun pushedOut(n: SemanticsNode): Boolean {
        val shown = n.boundsInRoot
        if (shown.height <= 0f || n.size.width - shown.width <= 1f) return false
        return generateSequence(n.parent) { it.parent }.none { SemanticsProperties.HorizontalScrollAxisRange in it.config }
    }

    /** A line that ends in the middle of a word: the box is too narrow for the word itself. */
    private fun brokenWord(l: TextLayoutResult): Boolean {
        val t = l.layoutInput.text.text
        return (0 until l.lineCount - 1).any { i ->
            val end = l.getLineEnd(i)
            end in 1 until t.length && t[end - 1].isLetterOrDigit() && t[end].isLetterOrDigit()
        }
    }
}
