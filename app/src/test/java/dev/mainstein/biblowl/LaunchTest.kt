package dev.mainstein.biblowl

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The app must start on the oldest and newest Android it supports, empty or with books, and show crash reports. */
@RunWith(AndroidJUnit4::class)
class LaunchTest {
    @Config(sdk = [26])
    @Test fun launchesOnOreo() = launch()

    @Config(sdk = [28], qualifiers = "tr-night")
    @Test fun launchesOnPieInTurkishAtNight() = launch()

    @Config(sdk = [36])
    @Test fun launchesOnRecentWithBooks() {
        ScreenshotTest.seed()
        launch()
    }

    private fun launch() {
        @Suppress("UNCHECKED_CAST")
        val startup = Class.forName("androidx.startup.InitializationProvider") as Class<android.content.ContentProvider>
        Robolectric.buildContentProvider(startup).create("dev.mainstein.biblowl.androidx-startup")
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        repeat(5) { ShadowLooper.idleMainLooper(); Thread.sleep(100) }
        c.pause().stop().destroy()
    }

    @Config(sdk = [26])
    @Test fun crashScreenShowsReport() {
        val app = ApplicationProvider.getApplicationContext<App>()
        File(app.filesDir, "last_crash.txt").writeText("java.lang.IllegalStateException: test")
        val a = Robolectric.buildActivity(CrashActivity::class.java).setup().get()
        assertFalse(a.isFinishing)
    }

    @Test fun crashReportKeepsBookNamesOut() {
        val app = ApplicationProvider.getApplicationContext<App>()
        val path = File(app.filesDir, "books/My Secret Diary.epub").path
        val report = CrashLog.format(app, Thread.currentThread(), java.io.FileNotFoundException("$path (No such file)"))
        assertFalse(report, report.contains("Secret"))
        assertTrue(report, report.contains("<file.epub>"))
        val shared = CrashLog.scrub("open failed: content://com.android.providers/document/primary%3ABooks%2FPrivate.pdf: EACCES", app)
        assertFalse(shared, shared.contains("Private"))
    }
}
