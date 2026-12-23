package gr.hypertransit.app.system

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every sample card into build/screens for a look. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rGR-w402dp-h874dp-480dpi")
class LiveCardArtTest {
    private fun draw(prefix: String) {
        val context = RuntimeEnvironment.getApplication()
        val art = LiveCardArt(context, LiveText(context))
        File("build/screens").mkdirs()
        for (name in listOf("walk", "walk-late", "walk-timetable", "wait", "wait-timetable", "ride", "ride-timetable", "ride-long", "ride-late", "track", "track-south", "arrived")) {
            val card = LiveSamples.card(name, 1_798_000_000.0)!!
            File("build/screens/$prefix-$name.png").outputStream().use { art.large(card).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun english() = draw("live")

    @Test @Config(qualifiers = "el-rGR-w402dp-h874dp-480dpi") fun greek() = draw("live-el")
}
