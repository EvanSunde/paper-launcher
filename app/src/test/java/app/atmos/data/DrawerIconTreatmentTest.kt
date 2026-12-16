package app.atmos.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerIconTreatmentTest {
    @Test fun explicitInksAreIndependentOfAnyBase() {
        for (base in IconBaseStyle.entries) {
            assertEquals(IconInkStyle.Wallpaper, IconInkStyle.Wallpaper.resolved(base))
            assertEquals(IconInkStyle.Black, IconInkStyle.Black.resolved(base))
            assertEquals(IconInkStyle.White, IconInkStyle.White.resolved(base))
        }
        assertTrue(IconInkStyle.Black.isFixed)
        assertTrue(IconInkStyle.White.isFixed)
        assertFalse(IconInkStyle.Wallpaper.isFixed)
    }

    @Test fun onlyAutoBareSymbolsDefaultToWallpaper() {
        assertEquals(IconInkStyle.Wallpaper, IconInkStyle.Auto.resolved(IconBaseStyle.None))
        assertEquals(IconInkStyle.Auto, IconInkStyle.Auto.resolved(IconBaseStyle.Lens))
        assertEquals(IconInkStyle.Auto, IconInkStyle.Auto.resolved(IconBaseStyle.Frosted))
    }

    @Test fun onlyLensHasAnOptionalDarkBacking() {
        assertTrue(clearDrawerLens(IconBaseStyle.Lens, contrastBacking = false))
        assertFalse(clearDrawerLens(IconBaseStyle.Lens, contrastBacking = true))
        assertFalse(clearDrawerLens(IconBaseStyle.Frosted, contrastBacking = false))
    }
}
