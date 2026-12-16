package app.atmos

import app.atmos.data.ClockLayer
import app.atmos.data.ClockMode
import app.atmos.data.ClockTweak
import app.atmos.ui.clock.ClockFace
import app.atmos.ui.home.ClockLayout
import app.atmos.ui.home.ClockPlacement
import app.atmos.ui.home.PartAt
import app.atmos.ui.home.SplitPlan
import app.atmos.wallpaper.SceneProfile
import app.atmos.wallpaper.depthPlaneAlpha
import app.atmos.wallpaper.manualOcclusionOpacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockPlaneTest {
    @Test fun perspectiveIsNotForcedOntoTheBottomAndStillHonorsManualPosition() {
        val automatic = ClockLayout.place(null, ClockMode.Balanced, ClockTweak(), false, ClockFace.Lane)
        assertTrue(automatic.y < 0.25f)
        val manual = ClockLayout.place(null, ClockMode.Balanced, ClockTweak(y = 0.52f, x = 0.77f), false, ClockFace.Lane)
        assertEquals(0.52f, manual.y, 0.001f)
        assertEquals(0.77f, manual.x, 0.001f)
    }

    @Test fun theSameDepthPixelProgressivelyCoversADeeperClock() {
        val sample = 0.63f
        assertEquals(0f, depthPlaneAlpha(sample, ClockLayer.Near.threshold!!), 0.001f)
        assertTrue(depthPlaneAlpha(sample, ClockLayer.Middle.threshold!!) > 0.9f)
        assertEquals(1f, depthPlaneAlpha(sample, ClockLayer.Far.threshold!!), 0.001f)
    }

    @Test fun aSingleCrowdedDigitRegionReducesOpacityWithoutTurningChosenLayerOff() {
        val cols = SceneProfile.FINE_COLS
        val rows = SceneProfile.FINE_ROWS
        val open = FloatArray(cols * rows)
        val crowded = FloatArray(cols * rows) {
            val x = it % cols; val y = it / cols
            if (x in 4..7 && y in 7..15) 1f else 0f
        }
        assertEquals(1f, manualOcclusionOpacity(open, 0.16f, 0.15f, 0.68f, 0.49f), 0.001f)
        val guarded = manualOcclusionOpacity(crowded, 0.16f, 0.15f, 0.68f, 0.49f)
        assertTrue(guarded in 0.26f..0.68f)
    }

    @Test fun layerSelectionPreservesBothPositionsAndScale() {
        val parts = SplitPlan(PartAt(0.2f, 0.31f, 0.9f), PartAt(0.58f, 0.48f, 1.1f))
        val original = ClockPlacement(0.31f, 0.2f, false, 0.85f, null, parts)
        val chosen = original.withLayer(ClockLayer.Near, foregroundAvailable = true)
        assertTrue(chosen.hasOcclusion)
        assertEquals(parts.hours.x, chosen.split!!.hours.x, 0.001f)
        assertEquals(parts.minutes.scale, chosen.split!!.minutes.scale, 0.001f)
        assertEquals(original.y, chosen.y, 0.001f)
        assertFalse(original.withLayer(ClockLayer.Far, foregroundAvailable = false).hasOcclusion)
        assertFalse(chosen.withLayer(ClockLayer.Front, foregroundAvailable = true).hasOcclusion)
    }
}
