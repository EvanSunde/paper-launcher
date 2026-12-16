package app.atmos

import androidx.compose.ui.graphics.Color
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.Contrast
import app.atmos.core.color.popupColors
import app.atmos.core.color.popupBackdropColor
import org.junit.Assert.assertEquals
import app.atmos.data.SurfaceTone
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupColorsTest {
    @Test fun matchingPhotoKeepsTheOriginalGlassAndTinyBacking() {
        val source = AtmosPalette.Default
        val colors = popupColors(source, SurfaceTone.Wallpaper, listOf(Color(0xFF282431), Color(0xFF34344E)), 0.54f)
        assertTrue(colors.labelBacking.alpha < 0.10f)
        assertTrue(colors.palette.glassTint == source.glassTint)
    }

    @Test fun brightAndDarkPatchesHaveReadableLabelsInEitherForcedTone() {
        val photo = listOf(Color.White, Color.Black, Color.Green, Color(0xFFEFC9F0))
        for (tone in SurfaceTone.entries) {
            val colors = popupColors(AtmosPalette.Default, tone, photo, 0f)
            val coat = colors.palette.glassTint.let { it.copy(alpha = it.alpha * 1.7f * 0.62f) }
            for (pixel in photo) {
                val background = Contrast.over(colors.labelBacking, Contrast.over(coat, popupBackdropColor(pixel)))
                assertTrue(Contrast.ratio(colors.palette.onGlass, background) >= 4.5)
            }
        }
    }
    @Test fun localColorsCannotFlipTheGlassOrInkAwayFromTheWallpaperPalette() {
        val source = AtmosPalette.Default
        val acrossBrightWallpaper = popupColors(source, SurfaceTone.Wallpaper, listOf(Color.White, Color.Green), 0.54f)
        val acrossDarkWallpaper = popupColors(source, SurfaceTone.Wallpaper, listOf(Color.Black, Color.Blue), 0.54f)
        assertEquals(acrossDarkWallpaper.palette, acrossBrightWallpaper.palette)
        assertEquals(source.glassTint, acrossBrightWallpaper.palette.glassTint)
        val softened = popupBackdropColor(Color.Red)
        assertTrue(softened.red - softened.green < 0.35f)
    }

}
