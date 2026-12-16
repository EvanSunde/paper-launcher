package app.atmos

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.Contrast
import app.atmos.core.color.surfaceColors
import app.atmos.data.SurfaceTone
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceColorsTest {
    @Test fun textAndControlsKeepContrastOverOppositeWallpaperPatches() {
        val colors = listOf(Color.White, Color.Black, Color.Red, Color.Cyan, Color.Green, Color(0xFF7536D8))
        for (accent in colors) for (lightWallpaper in listOf(true, false))
            for (tone in SurfaceTone.entries) for (density in listOf(0f, 0.5f, 1f)) {
                val wallpaper = AtmosPalette.build(accent, accent, accent, lightWallpaper)
                val material = surfaceColors(wallpaper, tone, density)
                val p = material.palette
                for (wall in colors) {
                    val bg = Contrast.over(material.veil, wall)
                    val active = lerp(bg, p.accent, 0.12f)
                    for (ink in listOf(p.onGlass, p.onGlassMuted, p.accent, p.accentAlt, material.danger)) {
                        assertTrue("glass text over ${tone.name}, density=$density, accent=$accent/wall=$wall",
                            Contrast.ratio(ink, bg) >= 4.5)
                    }
                    assertTrue(Contrast.ratio(p.onGlass, active) >= 4.5)
                }
            }
    }
}
