package dev.mainstein.openshelf

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun libraryStarts() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.window.decorView.captureRoboImage("build/outputs/roborazzi/library.png")
    }
}
