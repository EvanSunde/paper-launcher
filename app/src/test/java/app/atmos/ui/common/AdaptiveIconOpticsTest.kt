package app.atmos.ui.common

import org.junit.Assert.*
import org.junit.Test

class AdaptiveIconOpticsTest {
    @Test fun darkAndBrightChooseOppositeInk() {
        assertTrue(adaptiveIconOptics(.04f, .1f, true).lightInk)
        assertFalse(adaptiveIconOptics(.8f, .1f, true).lightInk)
    }
    @Test fun busyWallpaperFavorsNeutralInk() {
        val calm = adaptiveIconOptics(.72f, .05f, true)
        val busy = adaptiveIconOptics(.72f, .9f, true)
        assertTrue(calm.useBrand)
        assertFalse(busy.useBrand)
        assertTrue(busy.tintWeight < calm.tintWeight)
    }
    @Test fun missingBrandAndSceneRemainUsable() {
        assertFalse(adaptiveIconOptics(null, Float.NaN, false).useBrand)
    }
}
