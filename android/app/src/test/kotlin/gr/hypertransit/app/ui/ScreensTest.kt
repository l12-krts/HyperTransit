package gr.hypertransit.app.ui

import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import gr.hypertransit.app.AppModel
import gr.hypertransit.app.Detent
import gr.hypertransit.app.LaunchArgs
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.LocationService
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Place
import gr.hypertransit.app.core.PositionKind
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.ui.theme.HyperTransitTheme
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the screens on the JVM against [FakeBackend], the map as a flat color, at the size of the iOS
 * reference pictures. Smoke tests: they fail when a screen crashes or never shows its content. The
 * pictures land in app/build/screens for a look; nothing is compared.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "en-rGR-w402dp-h874dp-480dpi")
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val backend = FakeBackend()
    private lateinit var model: AppModel

    @Before fun startBackend() = backend.start()

    @After fun stopBackend() = backend.close()

    private fun launch(screen: String? = null) {
        val app = compose.activity.application
        model = AppModel(app, LaunchArgs(backend.url, "demo", screen))
        val dark = app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val land = if (dark) Color(0xFF22262E) else Color(0xFFE4E8DC)
        val maps = MapViews({ Box(it.background(land)) }, { _, _, modifier -> Box(modifier.background(land)) })
        place(model.location, LatLon(37.9752, 23.7350))
        model.bootstrap()
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            CompositionLocalProvider(LocalModel provides model, LocalMapViews provides maps) { HyperTransitTheme { RootView() } }
        }
        if (screen != "signin") waitFor { model.user != null && model.catalog.isLoaded && model.alerts.isNotEmpty() }
    }

    /** The service has no way to be handed a position, and the JVM has no GPS. */
    private fun place(location: LocationService, at: LatLon) {
        LocationService::class.java.getDeclaredMethod("setCoordinate", LatLon::class.java).apply { isAccessible = true }.invoke(location, at)
    }

    private fun open(route: Route) = compose.runOnUiThread { model.open(route) }

    /** The model's coroutines run on the main looper, which Robolectric only moves when asked. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun await(text: String) = waitFor {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shoot(name: String) {
        compose.waitForIdle()
        compose.runOnUiThread {
            val px = compose.activity.resources.displayMetrics.density
            val bars = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (54 * px).toInt(), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (24 * px).toInt()))
                .build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.window.decorView, bars)
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/screens/$name.png")
    }

    @Test fun `home and panel`() {
        launch()
        shoot("home")
        compose.runOnUiThread { model.moveSheet(Detent.MEDIUM) }
        await("Nearby")
        await("min")
        shoot("panel-medium")
        compose.runOnUiThread { model.moveSheet(Detent.LARGE) }
        shoot("panel-large")
    }

    @Test fun lines() {
        launch()
        compose.onNodeWithContentDescription("All lines").performClick()
        await("Anthoupoli")
        shoot("lines-metro")
        compose.onNodeWithContentDescription("Bus").performClick()
        await("Pallini")
        shoot("lines-bus")
        compose.onNodeWithContentDescription("Municipal").performClick()
        await("No municipal")
        shoot("lines-municipal")
    }

    @Test fun line() {
        launch("line:oasa:314~1")
        await("Limani")
        shoot("line-medium")
        compose.runOnUiThread { model.moveSheet(Detent.LARGE) }
        shoot("line-large")
        compose.runOnUiThread { model.moveSheet(Detent.COLLAPSED) }
        shoot("line-collapsed")
        assertEquals(listOf(Route.Line("oasa:314")), model.path)
    }

    @Test fun station() {
        launch("station:${FakeBackend.SYNTAGMA}")
        await("Airport")
        await("Facilities")
        shoot("station")
        open(Route.Indoor(FakeBackend.SYNTAGMA))
        await("Tickets")
        shoot("indoor")
    }

    @Test fun stop() {
        launch("stop:${FakeBackend.BUS_STOP}")
        await("Piraeus")
        shoot("stop")
    }

    @Test fun search() {
        launch("search:synt")
        await("Hotel")
        await("Stations")
        shoot("search")
        compose.runOnUiThread { model.searchText.setTextAndPlaceCursorAtEnd("zzz") }
        backend.overrides["search/places"] = """{"places":[]}"""
        await("No results")
        shoot("search-empty")
    }

    @Test fun `place and pin`() {
        launch()
        open(Route.PlacePage(Place("osm:N:1", "Syntagma Square", "Syntagma", "Athens", 37.9755, 23.7348, osmType = "N", osmId = 1)))
        await("parliament")
        shoot("place-medium")
        compose.runOnUiThread { model.moveSheet(Detent.LARGE) }
        shoot("place-large")
        compose.runOnUiThread { model.dropPin(LatLon(37.9871, 23.7318)) }
        await("Tositsa 1 · Athens")
        shoot("pin")
    }

    @Test fun plan() {
        launch()
        open(Route.Plan(PlanEndpoint("Syntagma Square", 37.9755, 23.7348)))
        await("23 min")
        compose.runOnUiThread { model.moveSheet(Detent.LARGE) }
        shoot("plan")
        compose.onNodeWithText("Schedule").performClick()
        await("Arrive by")
        shoot("plan-schedule")
        compose.onNodeWithText("Leave now").performClick()
        await("23 min")
        compose.onNodeWithText("23 min").performClick()
        await("Start")
        shoot("trip-medium")
        compose.runOnUiThread { model.moveSheet(Detent.LARGE) }
        compose.onNodeWithText("Walk to Omonia").performClick()
        shoot("trip-large")
    }

    @Test fun `account pages`() {
        launch("profile")
        await("Sign out")
        shoot("profile")
        open(Route.Whitelist)
        await("two@example.com")
        shoot("whitelist")
        open(Route.About)
        await("MOTIS")
        shoot("about")
        open(Route.Alerts)
        await("Temporary")
        shoot("alerts")
    }

    @Test fun menu() {
        launch()
        compose.onNodeWithContentDescription("More").performClick()
        await("Map layers")
        shoot("menu")
    }

    @Test fun `sign in`() {
        launch("signin")
        await("Continue with Google")
        shoot("signin")
    }

    @Test fun `vehicle card and tips`() {
        launch()
        val bus = Vehicle("v", "oasa:040", Mode.BUS, headsign = "Piraeus - Syntagma by the long way round", lat = 37.97, lon = 23.73, at = 0.0, kind = PositionKind.GPS, delaySec = 190.0)
        compose.runOnUiThread { model.selectedVehicle = bus }
        await("Live GPS")
        shoot("vehicle-gps")
        compose.runOnUiThread {
            model.selectedVehicle = bus.copy(line = "stasy:M3", headsign = "Airport", kind = PositionKind.TIMETABLE, delaySec = null)
            model.moveSheet(Detent.MEDIUM)
        }
        await("Scheduled estimate")
        compose.onNodeWithContentDescription("More info").performClick()
        await("No live GPS")
        shoot("vehicle-metro-tip")
    }

    @Test fun pickers() {
        launch("plan")
        compose.onNodeWithText("Choose destination").performClick()
        await("Cancel")
        compose.onNode(isDialog()).captureRoboImage("build/screens/endpoint-picker.png")
        compose.onAllNodes(hasText("Gym")).onLast().performClick()
        await("23 min")
        compose.onNodeWithText("Schedule").performClick()
        await("Arrive by")
        compose.onNodeWithText("2026", substring = true).performClick()
        await("OK")
        compose.onNode(isDialog()).captureRoboImage("build/screens/date-dialog.png")
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test fun `load errors`() {
        backend.overrides["lines/oasa:314"] = null
        backend.overrides["indoor/${FakeBackend.SYNTAGMA}"] = null
        launch("line:oasa:314")
        await("load line")
        shoot("line-error")
        open(Route.Indoor(FakeBackend.SYNTAGMA))
        await("No indoor map")
        shoot("indoor-error")
    }

    @Test fun `dragging the sheet`() {
        launch("line:oasa:314")
        await("Limani")
        val list = compose.onAllNodes(hasText("Pallini - Rafina")).onFirst()
        // Up on the content: the sheet grows before anything scrolls.
        list.performTouchInput { swipeUp(startY = centerY, endY = centerY - 900, durationMillis = 300) }
        waitFor { model.detent == Detent.LARGE }
        compose.waitForIdle()
        list.assertIsDisplayed()
        // Down at the top of the content: the sheet follows, held between two heights for the picture.
        list.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 60f)) }
        }
        shoot("sheet-between")
        list.performTouchInput { up() }
        assertEquals(Detent.LARGE, model.detent)
        // One flick per height.
        for (detent in listOf(Detent.MEDIUM, Detent.COLLAPSED)) {
            list.performTouchInput { swipeDown(startY = centerY, endY = centerY + 400, durationMillis = 100) }
            waitFor { model.detent == detent }
            compose.waitForIdle()
        }
        assertEquals(listOf(Route.Line("oasa:314")), model.path)
        // From the title bar, which is all of the pill.
        compose.onAllNodes(hasText("314")).onFirst().performTouchInput { swipeUp(startY = centerY, endY = centerY - 700, durationMillis = 300) }
        waitFor { model.detent != Detent.COLLAPSED }
    }

    @Test fun `dragging the pill by its search field`() {
        launch()
        val hint = compose.onNodeWithText("Search stations", substring = true)
        hint.performTouchInput { swipeUp(startY = centerY, endY = centerY - 900, durationMillis = 250) }
        waitFor { model.detent != Detent.COLLAPSED }
        compose.waitForIdle()
        assertEquals(Detent.MEDIUM, model.detent)
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        // A slow phone may see the finger rest before it sees it move.
        hint.performTouchInput {
            down(center)
            advanceEventTime(600)
            repeat(10) { moveBy(Offset(0f, -60f)) }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        // A flick with no move in between.
        hint.performTouchInput {
            down(center)
            updatePointerTo(0, center + Offset(0f, 400f))
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        hint.performClick()
        waitFor { model.detent == Detent.LARGE }
        await("Cancel")
    }

    @Test fun `system back`() {
        launch()
        open(Route.Line("oasa:314"))
        compose.runOnUiThread { model.linesOpen = true }
        compose.waitForIdle()
        fun back() {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        back()
        waitFor { !model.linesOpen }
        assertEquals(1, model.path.size)
        back()
        waitFor { model.path.isEmpty() }
        assertEquals(Detent.MEDIUM, model.detent)
        back()
        waitFor { model.detent == Detent.COLLAPSED }
        assertFalse(compose.activity.isFinishing)
        back()
        assertTrue(compose.activity.isFinishing)
    }

    @Test fun `launch extras`() {
        val screens = mapOf(
            "alerts" to Route.Alerts, "about" to Route.About, "whitelist" to Route.Whitelist, "plan" to Route.Plan(null),
            "stop:${FakeBackend.BUS_STOP}" to Route.Stop(FakeBackend.BUS_STOP), "indoor:${FakeBackend.SYNTAGMA}" to Route.Indoor(FakeBackend.SYNTAGMA),
            "pin:37.9871,23.7318" to null, "line:oasa:314@collapsed" to Route.Line("oasa:314"),
        )
        for ((screen, route) in screens) {
            val model = AppModel(compose.activity.application, LaunchArgs(backend.url, "demo", screen))
            model.bootstrap()
            val looper = shadowOf(Looper.getMainLooper())
            compose.waitUntil(10_000) {
                looper.idleFor(500, TimeUnit.MILLISECONDS)
                when {
                    screen.endsWith("@collapsed") -> model.path == listOf(route) && model.detent == Detent.COLLAPSED
                    screen.startsWith("pin") -> model.path.singleOrNull() is Route.Pin
                    else -> model.path == listOf(route)
                }
            }
        }
    }

    /** The main screens once more: dark, in Greek, with large text. */
    private fun tour(suffix: String, home: String, plan: String) {
        launch("panel")
        await(home)
        await("040")
        shoot("panel-$suffix")
        compose.runOnUiThread { model.moveSheet(Detent.COLLAPSED) }
        shoot("home-$suffix")
        for ((name, route) in listOf(
            "line" to Route.Line("oasa:314"),
            "station" to Route.Station(FakeBackend.SYNTAGMA),
            "pin" to Route.Pin(PlanEndpoint("Pin", 37.9760, 23.7340)),
            "plan" to Route.Plan(PlanEndpoint("Σύνταγμα", 37.9755, 23.7348)),
            "profile" to Route.Profile,
        )) {
            compose.runOnUiThread {
                model.popToRoot()
                model.open(route, if (name == "pin") Detent.MEDIUM else Detent.LARGE)
            }
            when (name) {
                "line" -> await("Limani")
                "station" -> await("Elliniko")
                "pin" -> await("Tositsa 1")
                "plan" -> await(plan)
                else -> await("Gym")
            }
            shoot("$name-$suffix")
        }
        compose.runOnUiThread { model.linesOpen = true }
        await("M2")
        shoot("lines-$suffix")
    }

    @Test
    @Config(qualifiers = "+night")
    fun dark() = tour("dark", "Nearby", "23 min")

    @Test
    @Config(qualifiers = "el-rGR-w402dp-h874dp-480dpi")
    fun greek() = tour("greek", "Κοντά", "23′")

    @Test
    @Config(qualifiers = "el-rGR-w360dp-h760dp-480dpi", fontScale = 1.3f)
    fun `greek large text on a small phone`() = tour("bigtext", "Κοντά", "23′")
}
