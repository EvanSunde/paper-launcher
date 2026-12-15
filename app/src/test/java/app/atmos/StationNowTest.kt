package app.atmos

import app.atmos.station.Module
import app.atmos.station.StationCandidate
import app.atmos.station.chooseStationNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StationNowTest {
    private val meeting = StationCandidate("meet", Module.Today, 2, 0.1f)
    private val resume = StationCandidate("resume", Module.Media, 1, 0.7f)
    private val reminder = StationCandidate("due", Module.Reminders, 1, 0.9f)

    @Test fun emptyOrHiddenDoesNotBecomeFiller() {
        assertNull(chooseStationNow(emptyList(), emptySet()) { 3f })
        assertNull(chooseStationNow(listOf(resume), setOf(Module.Media)) { 3f })
    }

    @Test fun habitsCanPromoteAnActionWithinOneUrgencyTier() {
        assertEquals(reminder, chooseStationNow(listOf(resume, reminder), emptySet()) { 0f })
        assertEquals(resume, chooseStationNow(listOf(resume, reminder), emptySet()) { if (it == Module.Media) 2f else 0f })
    }

    @Test fun evenStrongHabitsCannotBuryAnImminentMeeting() {
        assertEquals(meeting, chooseStationNow(listOf(meeting, resume, reminder), emptySet()) { if (it == Module.Media) 3f else 0f })
    }
}
