package dev.mainstein.biblowl

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.mainstein.biblowl.data.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What's new, the welcome on a new install and the licences page. */
@RunWith(AndroidJUnit4::class)
class NoticesTest {
    private val app get() = ApplicationProvider.getApplicationContext<App>()

    @Test fun everyVersionHasNotes() {
        val first = WhatsNew.releases.first()
        assertEquals("Add notes to WhatsNew.releases for this version", BuildConfig.VERSION_CODE, first.code)
        assertEquals(BuildConfig.VERSION_NAME, first.name)
        WhatsNew.releases.zipWithNext { a, b -> assertTrue("newest first", a.code > b.code) }
        for (r in WhatsNew.releases) {
            for (other in listOf(r.tr, r.de, r.fr)) assertEquals("${r.name}: every language says the same number of things", r.en.size, other.size)
            assertTrue(listOf(r.en, r.tr, r.de, r.fr).flatten().all { it.length in 10..240 })
        }
    }

    @Test fun storeTextsForThisVersion() {
        val root = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "fastlane").isDirectory }
        for (lang in listOf("en-US", "tr-TR", "de-DE", "fr-FR")) {
            val f = java.io.File(root, "fastlane/metadata/android/$lang/changelogs/${BuildConfig.VERSION_CODE}.txt")
            assertTrue("missing $f", f.isFile)
            assertTrue("$f is longer than 500 characters", f.readText().trim().length <= 500)
            val short = java.io.File(root, "fastlane/metadata/android/$lang/short_description.txt").readText().trim()
            assertTrue("$lang short description is longer than 80 characters", short.length <= 80)
        }
        assertTrue("docs/release-notes.md is for another version",
            java.io.File(root, "docs/release-notes.md").readLines().first().trim() == "Biblowl ${BuildConfig.VERSION_NAME}")
    }

    @Test fun newInstallGetsWelcomeOnly() {
        assertTrue(WhatsNew.firstStart(app))
        assertFalse(WhatsNew.firstStart(app))
        assertNull(WhatsNew.pending(app, BuildConfig.VERSION_CODE, hasBooks = false))
        assertNull(WhatsNew.pending(app, BuildConfig.VERSION_CODE, hasBooks = true))
    }

    @Test fun updateShowsNotesOnce() {
        val r = WhatsNew.pending(app, BuildConfig.VERSION_CODE, hasBooks = true)
        assertNotNull(r)
        assertEquals(BuildConfig.VERSION_CODE, r!!.code)
        WhatsNew.markSeen(app, BuildConfig.VERSION_CODE)
        assertNull(WhatsNew.pending(app, BuildConfig.VERSION_CODE, hasBooks = true))
    }

    @Test fun licencesShipWithTheApp() {
        val text = app.assets.open("third_party_notices.txt").bufferedReader().use { it.readText() }
        for (part in listOf("Readium", "BSD 3-Clause", "PDFium", "DjVuLibre", "jsoup", "UnRAR", "Literata", "Fraunces",
            "SIL OPEN FONT LICENSE", "GNU GENERAL PUBLIC LICENSE", "Version 3, 29 June 2007")) {
            assertTrue("missing $part", text.contains(part, ignoreCase = part.first().isLowerCase()))
        }
    }
}

/** A new install opens on the welcome note; Settings › About opens the licences. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.Config(qualifiers = "w411dp-h891dp-xxhdpi")
class NoticesScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun welcomeThenLicences() {
        rule.onNodeWithText(S.welcomeTitle).assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/welcome.png")
        rule.onNodeWithText(S.notNow).performClick()
        rule.onNodeWithText(S.welcomeTitle).assertDoesNotExist()
        rule.onNodeWithContentDescription(S.settings).performClick()
        rule.onNodeWithText(S.licenses).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Biblowl is built on these parts", substring = true).assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/licences.png")
        rule.onNodeWithText(S.close).performClick()
        rule.onNodeWithText(S.whatsNew).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText(S.whatsNewIn(BuildConfig.VERSION_NAME)).assertExists()
    }
}
