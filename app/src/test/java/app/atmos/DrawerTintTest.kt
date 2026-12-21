package app.atmos

import androidx.compose.ui.graphics.Color
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.Contrast
import app.atmos.core.color.OkLch
import app.atmos.data.DrawerTintMode
import app.atmos.ui.drawer.drawerAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerTintTest {
    @Test fun strengthAndModeControlTintWithoutRequiringWallpaperPixels() {
        val wallpaper = AtmosPalette.Default
        val neutral = drawerAppearance(wallpaper, DrawerTintMode.Neutral, 1f, "#a500ff")
        val zero = drawerAppearance(wallpaper, DrawerTintMode.Custom, 0f, "#a500ff")
        val violet = drawerAppearance(wallpaper, DrawerTintMode.Custom, 1f, "#a500ff")
        val red = drawerAppearance(wallpaper, DrawerTintMode.Custom, 1f, "#ff2600")
        assertEquals(neutral.top, zero.top)
        assertTrue(OkLch.from(neutral.top).c < 0.005)
        assertTrue(OkLch.from(violet.top).c > 0.05)
        assertTrue(violet.top != red.top)
        assertEquals(
            drawerAppearance(wallpaper, DrawerTintMode.Wallpaper, 1f, "").top,
            drawerAppearance(wallpaper, DrawerTintMode.Custom, 1f, "invalid").top,
        )
    }

    @Test fun saturatedTintsKeepTextReadableAgainstWorstCaseWallpaper() {
        for (light in listOf(false, true)) {
            val wallpaper = AtmosPalette.Default.copy(isLight = light)
            for (hex in listOf("#000000", "#FFFFFF", "#FF0000", "#0000FF", "#AAFF00")) {
                val drawer = drawerAppearance(wallpaper, DrawerTintMode.Custom, 1f, hex)
                for (band in listOf(drawer.top, drawer.middle, drawer.bottom)) {
                    val base = Contrast.over(band, if (light) Color.Black else Color.White)
                    val background = if (light) base else Contrast.over(Color.White.copy(alpha = 0.11f), base)
                    assertTrue("Primary text contrast for $hex", Contrast.ratio(drawer.palette.onGlass, background) >= 4.5)
                    assertTrue("Muted label contrast for $hex", Contrast.ratio(drawer.palette.onGlassMuted, background) >= 4.5)
                }
            }
        }
    }

    @Test fun localLightChangesTintWithinATheme() {
        val bands = (0..10).map {
            val y = it / 10f
            val patch = app.atmos.wallpaper.WallpaperMap.Region(y, 0.2f, 0.1f, 260f, 0f, null, y, y)
            drawerAppearance(AtmosPalette.Default, DrawerTintMode.Wallpaper, 0.8f, "", patch)
        }
        assertTrue(bands.map { it.middle }.distinct().size > 7)
        assertTrue(bands.all { Contrast.ratio(it.palette.onGlass, it.middle.copy(alpha = 1f)) >= 4.5 })
    }
}
