package app.atmos.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockFitTest {
    @Test fun exactOneRemainsManualAndShortDisplayClamps() {
        assertEquals(listOf(1f), ClockFit.rungs(1.4f, 1.5f, 1f))
        assertEquals(listOf(.8f), ClockFit.rungs(.8f, 1.5f, 1f))
    }

    @Test fun candidatesStayInsideSafeFitAndReachSmallerClearings() {
        val sizes = ClockFit.rungs(.9f, 1.5f)
        assertEquals(.9f, sizes.first(), .001f)
        assertTrue(sizes.last() < .5f)
    }

    @Test fun preferSizeOnlyWhenLegibilityIsComparable() {
        val pairs = listOf(1.35f to .85f, 1.1f to .19f, .9f to .11f)
        assertEquals(pairs[1], ClockFit.choose(pairs, { it.first }, { it.second }))
    }
}
