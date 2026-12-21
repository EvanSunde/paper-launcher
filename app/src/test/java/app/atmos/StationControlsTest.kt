package app.atmos

import app.atmos.station.QuickControl
import app.atmos.station.replaceFavorite
import app.atmos.station.restoreControls
import app.atmos.ui.station.checklistText
import app.atmos.ui.stationTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class StationControlsTest {
    @Test fun olderAndPartialLayoutsKeepEveryControlExactlyOnce() {
        assertEquals(QuickControl.entries, restoreControls(emptyList()))
        val order = restoreControls(listOf("Camera", "Display", "Camera", "retired"))
        assertEquals(QuickControl.Camera, order.first())
        assertEquals(QuickControl.Display, order[1])
        assertEquals(QuickControl.entries.size, order.size)
        assertEquals(QuickControl.entries.toSet(), order.toSet())
    }

    @Test fun swappingFavoritesIsStableAndReversible() {
        val original = QuickControl.entries
        val swapped = original.replaceFavorite(1, QuickControl.Storage)
        assertEquals(QuickControl.Storage, swapped[1])
        assertEquals(QuickControl.Timer, swapped[original.indexOf(QuickControl.Storage)])
        assertEquals(original, swapped.replaceFavorite(1, QuickControl.Timer))
        assertEquals(original, original.replaceFavorite(-1, QuickControl.Display))
        assertEquals(original, original.replaceFavorite(4, QuickControl.Display))
    }

    @Test fun checklistsSkipBlankLinesAndKeepExistingTicks() {
        assertEquals("[ ] Tea\n[x] Bread\n[ ] Rice", checklistText(" Tea \n\n[x] Bread\n[ ] Rice "))
    }

    @Test fun stationSettlesByDistanceAndReleaseDirection() {
        assertEquals(0f, stationTarget(0.36f, 0f), 0f)
        assertEquals(1f, stationTarget(0.66f, 0f), 0f)
        assertEquals(1f, stationTarget(0.18f, 2f), 0f)
        assertEquals(0f, stationTarget(0.82f, -2f), 0f)
    }
}
