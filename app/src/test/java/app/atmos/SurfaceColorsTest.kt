package app.atmos

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.Contrast
import app.atmos.core.color.surfaceColors
import app.atmos.core.color.stationSurfaceColors
import app.atmos.data.SurfaceTone
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceColorsTest {
    @Test fun stationCardsKeepMoreWallpaperAndStillContrastAtDefault() {
        for (tone in SurfaceTone.entries) {
            for (seed in listOf(Color.Red, Color.Cyan, Color.Yellow, Color.Magenta, Color.Gray)) {
                val p = AtmosPalette.build(seed, seed, seed, tone == SurfaceTone.Light)
                val station = stationSurfaceColors(p, tone, 0.36f)
                assertTrue(station.veil.alpha + 0.10f < surfaceColors(p, tone, 0.36f).veil.alpha)
                for (photo in listOf(Color.Black, Color.White, Color.Cyan, Color.Yellow, Color.Blue)) {
                    val background = Contrast.over(station.veil, photo)
                    val withSheen = Contrast.over(Color.White.copy(alpha = if (station.palette.isLight) 0.15f else 0.085f), background)
                    for (ink in listOf(station.palette.onGlass, station.palette.onGlassMuted)) {
                        assertTrue("Station $tone ink=$ink over $photo", Contrast.ratio(ink, withSheen) >= 4.5)
                        assertTrue(if (station.palette.isLight) Contrast.luminance(ink) < 0.18 else Contrast.luminance(ink) > 0.50)
                    }
                }
            }
        }
    }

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
