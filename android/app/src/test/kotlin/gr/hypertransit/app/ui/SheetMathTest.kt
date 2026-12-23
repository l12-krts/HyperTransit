package gr.hypertransit.app.ui

import gr.hypertransit.app.Detent
import gr.hypertransit.app.ui.sheet.SheetMetrics
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetMathTest {
    /** 402x874 dp at 2x, 54 dp status bar, gesture navigation. */
    private val m = SheetMetrics(804, 1748, 2f, 108f, 0f)

    @Test fun `heights of the three detents`() {
        assertEquals((22 + 72) * 2f, m.collapsed)
        assertEquals(1748 * 0.45f, m.medium)
        assertEquals(1748 - 108f, m.large)
    }

    @Test fun `on-screen buttons lift the pill clear`() {
        assertEquals((48 + 8 + 72) * 2f, m.copy(buttons = 96f).collapsed)
    }

    @Test fun `short windows keep the detents in order`() {
        val landscape = SheetMetrics(1748, 500, 2f, 48f, 0f)
        assertTrue(landscape.collapsed <= landscape.medium && landscape.medium <= landscape.large)
    }

    @Test fun `a slow release goes to the nearest height`() {
        assertEquals(Detent.COLLAPSED, m.target(m.collapsed + 100, 0f))
        assertEquals(Detent.MEDIUM, m.target(m.medium - 100, 0f))
        assertEquals(Detent.MEDIUM, m.target(m.medium + 100, 100f))
        assertEquals(Detent.LARGE, m.target(m.large - 100, -100f))
    }

    @Test fun `a flick leaves for the next height in its direction`() {
        assertEquals(Detent.MEDIUM, m.target(m.collapsed + 10, 1000f))
        assertEquals(Detent.LARGE, m.target(m.medium + 10, 1000f))
        assertEquals(Detent.MEDIUM, m.target(m.large - 10, -1000f))
        assertEquals(Detent.COLLAPSED, m.target(m.medium - 10, -1000f))
    }

    @Test fun `a hard flick skips medium`() {
        assertEquals(Detent.LARGE, m.target(m.collapsed + 50, 12_000f))
        assertEquals(Detent.COLLAPSED, m.target(m.large - 50, -14_000f))
    }

    @Test fun `flicks past the ends stay at the ends`() {
        assertEquals(Detent.LARGE, m.target(m.large + 20, 5000f))
        assertEquals(Detent.COLLAPSED, m.target(m.collapsed - 20, -5000f))
    }

    @Test fun `the rubber band gives less and less, and never more than its limit`() {
        val steps = listOf(0f, 20f, 100f, 1000f, 100_000f).map { m.banded(m.large + it) - m.large }
        assertEquals(steps.sorted(), steps)
        assertEquals(0f, steps[0])
        assertTrue(steps[1] in 5f..20f)
        assertTrue(steps.last() <= 80f)
        assertEquals(m.medium, m.banded(m.medium))
    }

    @Test fun `a sheet caught past an end does not jump`() {
        for (raw in listOf(m.large + 150, m.large, m.medium, m.collapsed - 90)) assertEquals(raw, m.unbanded(m.banded(raw)), 0.5f)
    }

    @Test fun `looks at the detents`() {
        val pill = m.look(m.collapsed)
        assertEquals(44f, pill.x, 0.1f)
        assertEquals(1f, pill.scale, 0.001f)
        assertEquals(72f, pill.topRadius, 0.1f)
        assertEquals(144f, pill.contentHeight, 0.1f)
        assertEquals(0f, pill.bodyAlpha)
        val medium = m.look(m.medium)
        assertEquals(12f, medium.x, 0.1f)
        assertEquals(80f, medium.topRadius * medium.scale, 0.1f)
        assertEquals(12f, m.medium - medium.contentHeight * medium.scale, 0.1f)
        assertEquals(1f, medium.bodyAlpha)
        val large = m.look(m.large)
        assertEquals(0f, large.x)
        assertEquals(108f, large.y)
        assertEquals(0f, large.bottomRadius)
        assertEquals(m.large, large.contentHeight, 0.1f)
    }

    @Test fun `the look never jumps on the way`() {
        val looks = generateSequence(m.collapsed - 60) { it + 1 }.takeWhile { it < m.large + 40 }.map(m::look).toList()
        for ((a, b) in looks.zipWithNext()) {
            assertEquals(a.x, b.x, 1f)
            assertEquals(a.topRadius, b.topRadius, 1f)
            assertEquals(a.bottomRadius, b.bottomRadius, 1f)
            assertEquals(a.contentHeight, b.contentHeight, 2f)
            assertTrue(abs(a.bodyAlpha - b.bodyAlpha) < 0.02f)
        }
    }
}
