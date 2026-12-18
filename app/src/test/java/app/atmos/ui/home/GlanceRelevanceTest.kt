package app.atmos.ui.home

import org.junit.Assert.*
import org.junit.Test

class GlanceRelevanceTest {
    private val minute = 60_000L
    private val begin = 100 * minute
    private val end = 145 * minute

    @Test fun joinAndDirectionsHaveUsefulTimeWindows() {
        assertFalse(GlanceRelevance.canJoin(begin - 11 * minute, begin, end))
        assertTrue(GlanceRelevance.canJoin(begin - 10 * minute, begin, end))
        assertTrue(GlanceRelevance.canJoin(begin + 4 * minute, begin, end))
        assertFalse(GlanceRelevance.canJoin(end, begin, end))
        assertTrue(GlanceRelevance.directionsUseful(begin - 70 * minute, begin, end))
        assertFalse(GlanceRelevance.directionsUseful(begin - 91 * minute, begin, end))
    }

    @Test fun freshOngoingMeetingCanBeatPassiveCardButDoesNotLingerAtFullUrgency() {
        val first = GlanceRelevance.eventInProgress(begin, begin, end, true)
        val late = GlanceRelevance.eventInProgress(end - minute, begin, end, true)
        assertTrue(first > .7f)
        assertTrue(late < .25f)
        assertTrue(GlanceRelevance.eventInProgress(begin, begin, end, false) < .3f)
    }

    @Test fun expiredAndFutureCodesAreNotKeptOnHome() {
        assertTrue(GlanceRelevance.codeIsFresh(begin + 9 * minute, begin))
        assertFalse(GlanceRelevance.codeIsFresh(begin + 10 * minute, begin))
        assertFalse(GlanceRelevance.codeIsFresh(begin - 1, begin))
    }
}
